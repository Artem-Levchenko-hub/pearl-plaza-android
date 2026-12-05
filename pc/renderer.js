/* The Pearl Plaza desktop renderer, using the Android game meshes and shaders. */
(function () {
  'use strict';

  const TAU = 2 * Math.PI;
  const TEXTURES = [
    ['uGround', 'ground.webp'], ['uSign', 'sign.png'], ['uFace', 'human.jpg'],
    ['uCladding', 'cladding.jpg'], ['uDaylight', 'daylight.webp'],
    ['uElevation', 'south-facade.jpg'], ['uGrain', 'surfaces.webp'], ['uFoliage', 'foliage.png'],
  ];
  const SKY_VERTEX = `attribute vec2 aPos;
    varying mediump vec2 pos;
    void main(){pos=aPos;gl_Position=vec4(aPos,1.,1.);}`;
  const ZERO_HANDS = new Float32Array(8);
  const clamp = (n, min, max) => Math.min(max, Math.max(min, n));
  const mix = (a, b, f) => a + (b - a) * f;
  const smooth = (a, b, n) => {
    const u = clamp((n - a) / (b - a), 0, 1);
    return u * u * (3 - 2 * u);
  };
  const cycles = value => value - Math.floor(value);

  function bytes(assets, name) {
    const file = assets.files[name];
    if (!file) throw new Error(`Pearl Plaza asset missing: ${name}`);
    const result = new Uint8Array(file.size);
    let start = 0;
    for (const part of file.parts) {
      const block = atob(part);
      if (start + block.length > result.length) throw new Error(`Asset exceeds recorded size: ${name}`);
      for (let i = 0; i < block.length; i++) result[start + i] = block.charCodeAt(i);
      start += block.length;
    }
    if (start !== result.length) throw new Error(`Truncated asset: ${name}`);
    return result;
  }

  class Program {
    constructor(gl, vertex, fragment, label, attributes = ['aPos', 'aUv', 'aColor']) {
      this.gl = gl;
      this.handle = gl.createProgram();
      this.uniforms = new Map();
      for (const [kind, text] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, fragment]]) {
        const shader = gl.createShader(kind);
        gl.shaderSource(shader, text);
        gl.compileShader(shader);
        if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
          const log = gl.getShaderInfoLog(shader);
          gl.deleteShader(shader);
          throw new Error(`${label} shader: ${log}`);
        }
        gl.attachShader(this.handle, shader);
        gl.deleteShader(shader);
      }
      attributes.forEach((name, i) => gl.bindAttribLocation(this.handle, i, name));
      gl.linkProgram(this.handle);
      if (!gl.getProgramParameter(this.handle, gl.LINK_STATUS)) {
        throw new Error(`${label} link: ${gl.getProgramInfoLog(this.handle)}`);
      }
    }
    use() { this.gl.useProgram(this.handle); }
    uniform(name) {
      if (!this.uniforms.has(name)) this.uniforms.set(name, this.gl.getUniformLocation(this.handle, name));
      return this.uniforms.get(name);
    }
    number(name, n) { this.gl.uniform1f(this.uniform(name), n); }
    int(name, n) { this.gl.uniform1i(this.uniform(name), n); }
    vec2(name, x, y) { this.gl.uniform2f(this.uniform(name), x, y); }
    vec3(name, v) { this.gl.uniform3fv(this.uniform(name), v); }
    vec4(name, v) { this.gl.uniform4fv(this.uniform(name), v); }
    matrix(name, v) { this.gl.uniformMatrix4fv(this.uniform(name), false, v); }
  }

  function makeBuffer(gl, target, data) {
    const buffer = gl.createBuffer();
    gl.bindBuffer(target, buffer);
    gl.bufferData(target, data, gl.STATIC_DRAW);
    return buffer;
  }

  function attributes(gl, offset, npc = false) {
    const stride = npc ? 20 : 24;
    gl.enableVertexAttribArray(0);
    gl.enableVertexAttribArray(1);
    gl.enableVertexAttribArray(2);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, stride, offset);
    gl.vertexAttribPointer(1, npc ? 4 : 2, npc ? gl.BYTE : gl.FLOAT, npc, stride, offset + 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, stride, offset + (npc ? 16 : 20));
  }

  function readBounds(input, start, little) {
    const bounds = new Float32Array(6);
    for (let i = 0; i < 6; i++) bounds[i] = input.getFloat32(start + i * 4, little);
    return bounds;
  }

  function applyVisibility(data, batches) {
    const input = new DataView(data.buffer, data.byteOffset, data.byteLength);
    if (input.getUint32(0) !== 0x50565231 || input.getUint32(4) !== batches.length) {
      throw new Error('PVR1 visibility differs from packed world');
    }
    let offset = 8;
    for (const batch of batches) {
      const total = input.getUint32(offset), sections = input.getUint32(offset + 4);
      offset += 8;
      if (total !== batch.count || sections > total / 3) throw new Error('Invalid visibility batch size');
      if (!sections) continue;
      batch.sections = [];
      let prior = 0;
      for (let i = 0; i < sections; i++) {
        const end = input.getUint32(offset);
        if (end <= prior || end > total || end % 3 !== 0) throw new Error('Invalid visibility range');
        batch.sections.push({first: prior, end, bounds: readBounds(input, offset + 4, false)});
        offset += 28;
        prior = end;
      }
      if (prior !== total) throw new Error('Incomplete visibility ranges');
    }
    if (offset !== input.byteLength) throw new Error('Unexpected data after visibility ranges');
  }

  function visible(bounds, planes) {
    if (!planes) return true;
    for (let i = 0; i < 24; i += 4) {
      const x = planes[i], y = planes[i+1], z = planes[i+2];
      if (x * bounds[x >= 0 ? 3 : 0] + y * bounds[y >= 0 ? 4 : 1] + z * bounds[z >= 0 ? 5 : 2] + planes[i+3] < 0) {
        return false;
      }
    }
    return true;
  }

  class GameMesh {
    constructor(gl, assets, name) {
      this.gl = gl;
      const isPacked = Boolean(assets.files[`${name}.pmesh`]);
      const data = bytes(assets, name + (isPacked ? '.pmesh' : '.bin'));
      const input = new DataView(data.buffer, data.byteOffset, data.byteLength);
      if (isPacked && input.getUint32(0) !== 0x504d4931) throw new Error(`Invalid PMI1: ${name}`);
      const total = input.getUint32(isPacked ? 4 : 0, true);
      if (total > data.length / (isPacked ? 32 : 28)) throw new Error(`Invalid mesh batch count: ${name}`);
      let offset = isPacked ? 8 : 4;
      let vertexBytes = 0, indexBytes = 0;
      this.batches = [];
      for (let i = 0; i < total; i++) {
        const bounds = readBounds(input, offset, true);
        const vertices = input.getUint32(offset + 24, true);
        const count = isPacked ? input.getUint32(offset + 28, true) : vertices;
        offset += isPacked ? 32 : 28;
        const endVertex = offset + vertices * 24;
        const end = endVertex + (isPacked ? count * 2 : 0);
        if (end > data.length || count % 3 !== 0 || (isPacked && vertices > 65536)) throw new Error(`Invalid mesh batch: ${name}`);
        this.batches.push({bounds, vertex: vertexBytes, index: isPacked ? indexBytes : vertexBytes / 24,
          source: offset, endVertex, end, count});
        vertexBytes += vertices * 24;
        if (isPacked) indexBytes += count * 2;
        offset = end;
      }
      if (offset !== data.length) throw new Error(`Unexpected bytes after mesh: ${name}`);
      if (isPacked && name === 'world' && assets.files['world.visibility']) {
        applyVisibility(bytes(assets, 'world.visibility'), this.batches);
      }
      this.vertex = makeBuffer(gl, gl.ARRAY_BUFFER, vertexBytes);
      this.index = isPacked ? makeBuffer(gl, gl.ELEMENT_ARRAY_BUFFER, indexBytes) : null;
      // Copies each source range directly to the GPU without a second concatenated JS mesh.
      for (const batch of this.batches) {
        gl.bufferSubData(gl.ARRAY_BUFFER, batch.vertex, data.subarray(batch.source, batch.endVertex));
        if (this.index) gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, batch.index, data.subarray(batch.endVertex, batch.end));
      }
    }
    draw(stat, planes, eye, distanceSquared = Infinity) {
      const gl = this.gl;
      gl.bindBuffer(gl.ARRAY_BUFFER, this.vertex);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.index);
      for (const batch of this.batches) {
        if (!visible(batch.bounds, planes)) continue;
        if (eye) {
          const b = batch.bounds;
          const dx = Math.max(b[0] - eye[0], eye[0] - b[3], 0);
          const dz = Math.max(b[2] - eye[2], eye[2] - b[5], 0);
          if (dx * dx + dz * dz >= distanceSquared) continue;
        }
        attributes(gl, this.index ? batch.vertex : 0);
        if (!this.index) {
          gl.drawArrays(gl.TRIANGLES, batch.index, batch.count);
          stat.drawCalls++; stat.triangles += batch.count / 3;
        } else if (!batch.sections || !planes) {
          this.elements(stat, batch, 0, batch.count);
        } else {
          let from = -1, end = -1;
          for (const section of batch.sections) {
            if (visible(section.bounds, planes)) {
              if (from < 0) from = section.first;
              end = section.end;
            } else if (from >= 0) {
              this.elements(stat, batch, from, end - from);
              from = -1;
            }
          }
          if (from >= 0) this.elements(stat, batch, from, end - from);
        }
      }
    }
    elements(stat, batch, first, count) {
      const gl = this.gl;
      gl.drawElements(gl.TRIANGLES, count, gl.UNSIGNED_SHORT, batch.index + first * 2);
      stat.drawCalls++; stat.triangles += count / 3;
    }
  }

  function bindTexture(gl, slot, texture) {
    gl.activeTexture(gl.TEXTURE0 + slot);
    gl.bindTexture(gl.TEXTURE_2D, texture);
  }

  async function texture(gl, assets, name, slot, wrap) {
    const type = name.endsWith('.jpg') ? 'image/jpeg' : name.endsWith('.png') ? 'image/png' : 'image/webp';
    const picture = await createImageBitmap(new Blob([bytes(assets, name)], {type}), {
      premultiplyAlpha: 'none', colorSpaceConversion: 'none',
    });
    const handle = gl.createTexture();
    bindTexture(gl, slot, handle);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, picture);
    const power = ((picture.width & (picture.width - 1)) | (picture.height & (picture.height - 1))) === 0;
    if (power) gl.generateMipmap(gl.TEXTURE_2D);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, power ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, wrap && power ? gl.REPEAT : gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    picture.close();
    return handle;
  }

  function zeroTexture(gl) {
    const handle = gl.createTexture();
    bindTexture(gl, 2, handle);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    return handle;
  }

  function thimbleMesh() {
    const points = [];
    const sides = 24;
    const layers = [[0, .079], [.014, .082], [.043, .073], [.070, .063], [.091, .047], [.097, 0]];
    const vertex = (layer, side, shade) => {
      const [y, radius] = layers[layer];
      const angle = side * TAU / sides;
      points.push([Math.cos(angle) * radius, y, Math.sin(angle) * radius, shade]);
    };
    for (let band = 1; band < layers.length; band++) {
      for (let side = 0; side < sides; side++) {
        // A darker checker on the tapered walls reads as recessed dimples.
        const shade = .72 + .20 * Math.cos(side * TAU / sides) -
          (band >= 2 && band <= 3 && (side + band) % 2 === 0 ? .22 : 0);
        vertex(band - 1, side, shade); vertex(band, side, shade); vertex(band - 1, side + 1, shade);
        vertex(band, side, shade); vertex(band, side + 1, shade); vertex(band - 1, side + 1, shade);
      }
    }
    const data = new ArrayBuffer(points.length * 16);
    const view = new DataView(data);
    points.forEach(([x, y, z, shade], i) => {
      const offset = i * 16;
      view.setFloat32(offset, x, true); view.setFloat32(offset + 4, y, true); view.setFloat32(offset + 8, z, true);
      view.setUint8(offset + 12, 241 * shade); view.setUint8(offset + 13, 216 * shade);
      view.setUint8(offset + 14, 164 * shade); view.setUint8(offset + 15, 255);
    });
    return new Uint8Array(data);
  }

  const dot = (a, b) => a[0]*b[0] + a[1]*b[1] + a[2]*b[2];
  const cross = (a, b) => [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]];

  function camera(view, aspect) {
    const delta = view.target.map((a, i) => a - view.eye[i]);
    const amount = Math.hypot(...delta);
    if (amount < 1e-6 || !Number.isFinite(amount)) throw new Error('Camera requires distinct eye and target');
    const forward = delta.map(a => a / amount);
    let right = cross(forward, [0, 1, 0]);
    const span = Math.hypot(...right);
    right = span < 1e-6 ? [1, 0, 0] : right.map(a => a / span);
    const up = cross(right, forward);
    const roll = view.roll ?? 0, cs = Math.cos(roll), sn = Math.sin(roll);
    const rows = [right.map((a, i) => a*cs + up[i]*sn), up.map((a, i) => a*cs - right[i]*sn), forward.map(a => -a)];
    for (const row of rows) row.push(-dot(row, view.eye));
    const lens = Math.tan(clamp(view.fov ?? 56, 5, 150) * Math.PI / 360);
    const near = view.near ?? .075, far = view.far ?? 350;
    if (!(near > 0 && far > near)) throw new Error('Camera requires 0 < near < far');
    const m = new Float32Array(16);
    for (let i = 0; i < 4; i++) {
      m[4*i] = rows[0][i] / (lens * aspect);
      m[4*i+1] = rows[1][i] / lens;
      m[4*i+2] = (far + near) / (near - far) * rows[2][i] + (i === 3 ? 2 * near * far / (near - far) : 0);
      m[4*i+3] = -rows[2][i];
    }
    const planes = new Float32Array(24);
    for (let axis = 0; axis < 3; axis++) for (let i = 0; i < 4; i++) {
      planes[axis*8+i] = m[i*4+3] + m[i*4+axis];
      planes[axis*8+i+4] = m[i*4+3] - m[i*4+axis];
    }
    return {m, planes, aim: [Math.atan2(delta[0], -delta[2]), Math.atan2(-delta[1], Math.hypot(delta[0], delta[2])), aspect],
      lens: [lens*cs, lens*sn]};
  }

  function cycleLighting(hour) {
    const phase = ((Number.isFinite(hour) ? hour : 12) - 6) * TAU / 24;
    const height = Math.sin(phase);
    return [1 - smooth(-.24, .36, height), smooth(-.31, -.04, height) * (1 - smooth(.05, .36, height)), Math.cos(phase), height];
  }

  function inRing(x, z, ring) {
    let inside = false;
    for (let i=0, j=ring.length-1; i<ring.length; j=i++) {
      const a=ring[i], b=ring[j];
      if ((a[1] > z) !== (b[1] > z) && x < (b[0]-a[0])*(z-a[1])/(b[1]-a[1])+a[0]) inside = !inside;
    }
    return inside;
  }

  function indoors(actor, region) {
    return actor.indoors ?? Boolean(region && inRing(actor.x, actor.z, region[0]) &&
      !region.slice(1).some(ring => inRing(actor.x, actor.z, ring)));
  }

  function validateGl(gl, label) {
    const error = gl.getError();
    if (error !== gl.NO_ERROR) throw new Error(`${label} WebGL error 0x${error.toString(16)}`);
  }

  class Hero {
    constructor(gl, assets) {
      this.program = new Program(gl, assets.shaders['world.vert'], '#define ACTOR_PASS\n' + assets.shaders['world.frag'], 'game hero');
      this.mesh = new GameMesh(gl, assets, 'hero');
      this.pocket = assets.files['seryoga-pocket.pmesh'] ? new GameMesh(gl, assets, 'seryoga-pocket') : null;
      const capture = bytes(assets, 'gait.bin');
      if (capture.byteLength !== 2 * 64 * 18 * 4) throw new Error('Unexpected gait capture length');
      this.gait = new Float32Array(capture.buffer);
      this.restLean = 0;
      for (let i = 0; i < 64; i++) this.restLean += this.gait[i*18+12] / 64;
      this.pose = new Float32Array(32);
      this.program.use();
      this.program.int('uFace', 2);
      this.program.int('uDaylight', 4);
      this.program.number('uActorCoverage', 1);
      this.program.vec2('uStoryScale', 1, 1);
    }
    skeleton(actor, time) {
      const speed = Math.abs(actor.speed ?? 0), run = smooth(2.1, 3.5, speed), move = smooth(.06, .95, speed);
      const at = cycles(actor.phase ?? (time * speed / mix(1.38, 1.92, run))) * 64;
      const current = Math.floor(at), next = (current + 1) % 64, f = at - current, g = this.gait;
      const channel = i => mix(mix(g[current*18+i], g[next*18+i], f),
        mix(g[(64+current)*18+i], g[(64+next)*18+i], f), run);
      const p = this.pose;
      p.fill(0);
      p[8]=channel(11)*move; p[9]=channel(10)*move; p[11]=channel(17)*move;
      p[12]=(channel(12)-this.restLean)*move + .009*Math.sin(time*2.1)*(1-move);
      p[13]=channel(13)*move; p[14]=channel(14)*move; p[15]=move; p[28]=-.42*p[14];
      for (const [side, at, ch] of [[1, 0, 0], [-1, 4, 5]]) {
        p[at]=side*.114-p[8]*.22; p[at+1]=mix(.108, channel(ch+1), move); p[at+2]=mix(.005, channel(ch), move);
        p[at+3]=channel(ch+2)*move;
        p[16+at]=channel(ch+3)*move; p[17+at]=mix(.12, channel(ch+4), move); p[18+at]=side*(.025+.07*run);
      }
      p[19]=(actor.lookYaw ?? 0)-.67*p[13]; p[23]=-.64*p[14]; p[29]=(actor.lookPitch ?? 0)-.42*p[12];
      return p;
    }
    draw(actor, m, eye, light, time, region, stat, showPocket) {
      const p = this.program;
      p.use(); p.matrix('uVP', m); p.vec3('uEye', eye); p.vec4('uDayCycle', light); p.number('uTime', time);
      p.vec4('uActor', [actor.x, actor.z, actor.yaw ?? 0, actor.y]);
      p.vec4('uSkeleton[0]', this.skeleton(actor, time));
      p.vec4('uClimbHands[0]', ZERO_HANDS);
      p.vec3('uPose', [0, 0, actor.y]); p.number('uShadow', 0);
      p.number('uInteriorLight', indoors(actor, region) ? 1 : 0);
      p.vec2('uWetness', actor.wetness ?? 0, (actor.wetness ?? 0) * .4);
      this.mesh.draw(stat);
      if (showPocket && this.pocket) this.pocket.draw(stat);
    }
  }

  const NPC_STYLE = {
    vlad: [0x3f728a,0x364354,0xb9856f,0x322c27], mark: [0x667c58,0x494944,0x815d4e,0x302e2c],
    artem: [0x5d7d8a,0x353b47,0xc29c83,0x403238],
    liza: [0x76524a,0x303a42,0xd5a98f,0x694638], seryoga: [0xaa573d,0x333f47,0xd6a78f,0x574239],
    grisha: [0x202124,0x353b46,0xd3a991,0x231e1d], rival: [0x598b59,0x414c48,0xbd896d,0x383d3e],
  };

  function npcLeg(phase, running, motion, drop) {
    phase = cycles(phase);
    const stance = .55 - .075 * running, reach = (.25 + .10 * running) * motion;
    let forward, lift = 0;
    if (phase < stance) forward = reach * (1 - 2 * phase / stance);
    else {
      const fly = (phase - stance) / (1 - stance);
      forward = reach * (-1 + 2 * fly*fly * (3-2*fly));
      lift = (.12 + .09*running) * motion * Math.sin(Math.PI*fly);
    }
    const vertical = .763 - drop - lift;
    const distance = clamp(Math.hypot(forward, vertical), .01, .763);
    const upper = .390, lower = .373;
    const axis = Math.atan2(forward, vertical);
    const knee = Math.acos(clamp((upper*upper+distance*distance-lower*lower)/(2*upper*distance), -1, 1));
    const shin = Math.acos(clamp((lower*lower+distance*distance-upper*upper)/(2*lower*distance), -1, 1));
    return [axis+knee, axis-shin];
  }

  function npcPose(actor, time, defaultWidth) {
    if (actor.pose) return actor.pose;
    const speed = Math.abs(actor.speed ?? 0), run = smooth(2.1, 3.5, speed), moving = smooth(.06, .95, speed);
    const phase = (actor.phase ?? (time * speed / mix(1.3, 1.77, run)));
    const resting = actor.resting === true;
    const wave = Math.cos(phase * TAU);
    const drop = resting ? .875 - .605 / (actor.height ?? 1) : moving * (.061 + .017*Math.cos(2*phase*TAU));
    const arm = (.34 + .24*run)*moving*wave;
    const yaw = actor.yaw ?? 0;
    const lean = (resting ? -.22 : -.018 -.042*moving -.12*run) + .012*Math.sin(time*2.1);
    const scale = actor.scale ?? 1;
    const scales = [actor.width ?? scale * defaultWidth, actor.height ?? scale];
    const angles = resting ? [1.258, 0, 1.258, 0, .34, .72, .29, .70] :
      [...npcLeg(phase, run, moving, drop), ...npcLeg(phase+.5, run, moving, drop),
        -.04-arm, .142-arm, -.04+arm, .142+arm];
    const result = [actor.x, actor.y, actor.z, Math.cos(yaw), Math.sin(yaw), drop, Math.cos(lean), Math.sin(lean)];
    for (const angle of angles) result.push(Math.cos(angle), Math.sin(angle));
    result.push(0, 0, 1, 0, ...scales, Math.cos(actor.lookYaw ?? 0), Math.sin(actor.lookYaw ?? 0));
    return result;
  }

  class Npcs {
    constructor(gl, assets, portrait, artemPortrait) {
      this.gl = gl;
      this.ranges = assets.npc.ranges;
      this.portrait = portrait;
      this.artemPortrait = artemPortrait;
      this.program = new Program(gl, assets.shaders['npc.vert'], assets.shaders['npc.frag'], 'game NPC');
      this.vertex = makeBuffer(gl, gl.ARRAY_BUFFER, bytes(assets, 'npc-vertices.bin'));
      this.index = makeBuffer(gl, gl.ELEMENT_ARRAY_BUFFER, bytes(assets, 'npc-indices.bin'));
      this.program.use();
      this.program.int('uPortrait', 2);
    }
    draw(actors, m, eye, light, time, region, stat) {
      if (!actors.length) return;
      const gl = this.gl, p = this.program, glass = [];
      p.use(); p.matrix('uVP', m); p.vec3('uEye', eye); p.vec3('uSun', [light[2], .92, light[3]]);
      gl.bindBuffer(gl.ARRAY_BUFFER, this.vertex);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.index);
      attributes(gl, 0, true);
      const [n, d] = light;
      let currentTexture = null;
      for (const actor of actors) {
        const dist = (eye[0]-actor.x)**2 + (eye[2]-actor.z)**2;
        if (dist > 64*64 || actor.hidden) continue;
        const id = String(actor.id ?? '').toLowerCase();
        const artem = id === 'artem' || actor.appearance === 7;
        const grisha = id === 'grisha' || actor.appearance === 6;
        const requested = actor.mesh === 'artem' ? 'human' : actor.mesh;
        const mesh = artem ? (this.artemPortrait && this.ranges.artem?.[0] ? 'artem' : 'human') :
          (requested ?? (grisha ? 'grisha' : actor.kind === 'rival' ? 'rival' : 'human'));
        const range = this.ranges[mesh] ?? this.ranges.human;
        const pose = npcPose(actor, time, artem ? 1.19 : 1);
        const colors = actor.palette ?? (NPC_STYLE[artem ? 'artem' : id] ?? NPC_STYLE[mesh] ?? NPC_STYLE.vlad)
          .flatMap(c => [(c>>16&255)/255, (c>>8&255)/255, (c&255)/255]);
        const tint = indoors(actor, region) ? [.99-.03*n, .95-.06*n, .88-.11*n] :
          [(1-.69*n)*(1+.16*d), (1-.62*n)*(1-.08*d), (1-.46*n)*(1-.17*d)];
        const atlas = mesh === 'artem' ? this.artemPortrait : this.portrait;
        if (currentTexture !== atlas) {
          bindTexture(gl, 2, atlas);
          currentTexture = atlas;
        }
        this.actor(p, pose, colors, tint, actor, range, stat);
        if (mesh === 'grisha' && dist <= 100 && this.ranges.glass?.[0]) glass.push({dist, pose, colors, tint, actor});
      }
      if (glass.length) {
        glass.sort((a, b) => b.dist - a.dist);
        gl.enable(gl.BLEND);
        gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
        gl.depthMask(false);
        bindTexture(gl, 2, this.portrait);
        for (const entry of glass) this.actor(p, entry.pose, entry.colors, entry.tint, entry.actor, this.ranges.glass, stat);
        gl.depthMask(true);
        gl.disable(gl.BLEND);
      }
    }
    actor(p, pose, colors, tint, actor, range, stat) {
      p.vec4('uPose[0]', pose); p.vec3('uPalette[0]', colors); p.vec3('uLighting', tint);
      const spread = actor.spread ?? 0, pitch = actor.lookPitch ?? 0, roll = actor.roll ?? 0, scale = actor.scale ?? 1;
      p.vec4('uFilmPose', [spread, pitch, roll, scale]);
      p.vec4('uStoryPose', [spread, pitch, roll, scale - 1]);
      p.number('uStoryHeadLift', actor.headLift ?? 0);
      p.number('uGrishaEarAngle', actor.earAngle ?? 0);
      const gl = this.gl;
      gl.drawElements(gl.TRIANGLES, range[0], gl.UNSIGNED_SHORT, range[1]);
      stat.drawCalls++; stat.triangles += range[0] / 3;
    }
  }

  async function create(canvas, assets) {
    if (!assets || assets.version !== 1) throw new Error('Pearl Plaza asset payload version 1 is required');
    const gl = canvas.getContext('webgl', {alpha: false, antialias: true, depth: true});
    if (!gl) throw new Error('WebGL is unavailable in this browser');
    gl.getExtension('OES_standard_derivatives');
    gl.getExtension('EXT_shader_texture_lod');
    gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.depthFunc(gl.LEQUAL);
    const packedSky = assets.shaders['sky.frag'];
    const skyFragment = packedSky.includes('uniform vec2 uLens;') ? packedSky :
      packedSky.replace('uniform vec3 aim;', 'uniform vec3 aim;\nuniform vec2 uLens;')
        .replace('vec3 ray=normalize(vec3(pos.x*aim.z*.53171,pos.y*.53171,1.));',
        'vec2 p=mat2(uLens.x,uLens.y,-uLens.y,uLens.x)*vec2(pos.x*aim.z,pos.y);\n    vec3 ray=normalize(vec3(p,1.));');
    const sky = new Program(gl, SKY_VERTEX, skyFragment, 'game sky', ['aPos']);
    const skyBuffer = makeBuffer(gl, gl.ARRAY_BUFFER, new Float32Array([-1,-1,3,-1,-1,3]));
    sky.use(); sky.int('clouds', 4);
    const cityProgram = new Program(gl, '#define ENVIRONMENT_PASS\n' + assets.shaders['world.vert'], assets.shaders['world.frag'], 'game world');
    cityProgram.use();
    TEXTURES.forEach(([name], slot) => cityProgram.int(name, slot));
    const atlases = await Promise.all(TEXTURES.map(([, file], slot) => texture(gl, assets, file, slot, slot === 3 || slot === 4)));
    const blank = zeroTexture(gl);
    const city = new GameMesh(gl, assets, 'world'), grass = new GameMesh(gl, assets, 'grass');
    const hero = assets.files['hero.pmesh'] || assets.files['hero.bin'] ? new Hero(gl, assets) : null;
    let npcs = null;
    if (assets.npc) {
      const portrait = await texture(gl, assets, 'grisha-portrait.webp', 2, false);
      const artemPortrait = assets.npc.ranges.artem?.[0] && assets.files['artem-portrait.webp'] ?
        await texture(gl, assets, 'artem-portrait.webp', 2, false) : null;
      npcs = new Npcs(gl, assets, portrait, artemPortrait);
    }
    const benchData = assets.files['clinic-bench.bin'] && bytes(assets, 'clinic-bench.bin');
    const benchBuffer = benchData && makeBuffer(gl, gl.ARRAY_BUFFER, benchData);
    const thimbleData = thimbleMesh();
    const thimbleBuffer = makeBuffer(gl, gl.ARRAY_BUFFER, thimbleData);
    const propProgram = new Program(gl,
      'attribute vec3 aPos;attribute vec4 aColor;uniform mat4 uVP;uniform vec3 uOrigin;uniform float uLight;' +
      'varying mediump vec3 color;void main(){color=aColor.rgb*uLight;gl_Position=uVP*vec4(aPos+uOrigin,1.);}',
      'precision mediump float;varying mediump vec3 color;void main(){gl_FragColor=vec4(color,1.);}',
      'story props', ['aPos', 'aColor']);
    const region = assets.world?.interior?.region;
    validateGl(gl, 'Asset initialization');

    function drawProp(buffer, vertices, origin, matrix, sun, stat) {
      propProgram.use();
      propProgram.matrix('uVP', matrix);
      propProgram.vec3('uOrigin', origin);
      propProgram.number('uLight', Math.max(.36, 1 - .68 * sun[0]));
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      gl.enableVertexAttribArray(0);
      gl.enableVertexAttribArray(1);
      gl.disableVertexAttribArray(2);
      gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 16, 0);
      gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 16, 12);
      gl.drawArrays(gl.TRIANGLES, 0, vertices);
      stat.drawCalls++;
      stat.triangles += vertices / 3;
    }

    function draw(view, frame = {}) {
      const width = canvas.width, height = canvas.height;
      const stat = {drawCalls: 0, triangles: 0, worldTriangles: 0};
      if (width === 0 || height === 0 || gl.isContextLost()) return stat;
      const shot = camera(view, width / height), sun = cycleLighting(frame.hour);
      const time = Number.isFinite(frame.time) ? frame.time : 0;
      const player = frame.player;
      gl.viewport(0, 0, width, height);
      gl.clearColor(.77, .82, .85, 1);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      for (let slot = 0; slot < atlases.length; slot++) bindTexture(gl, slot, slot === 2 ? blank : atlases[slot]);
      gl.disable(gl.DEPTH_TEST);
      gl.disable(gl.BLEND);
      sky.use(); sky.vec3('aim', shot.aim); sky.vec2('uLens', shot.lens[0], shot.lens[1]); sky.vec4('uDayCycle', sun);
      gl.bindBuffer(gl.ARRAY_BUFFER, skyBuffer);
      gl.disableVertexAttribArray(1); gl.disableVertexAttribArray(2);
      gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 8, 0);
      gl.drawArrays(gl.TRIANGLES, 0, 3); stat.drawCalls++; stat.triangles++;

      gl.enable(gl.DEPTH_TEST);
      cityProgram.use(); cityProgram.matrix('uVP', shot.m); cityProgram.vec3('uEye', view.eye);
      cityProgram.vec4('uDayCycle', sun); cityProgram.number('uTime', time % 128);
      const focus = player ?? {x: view.target[0], y: view.target[1], z: view.target[2]};
      cityProgram.vec4('uActor', [focus.x, focus.z, focus.yaw ?? 0, focus.y]);
      city.draw(stat, shot.planes);
      grass.draw(stat, shot.planes, view.eye, 32**2);
      stat.worldTriangles = stat.triangles - 1;
      if (benchBuffer && frame.clinic) drawProp(benchBuffer, benchData.byteLength / 16, frame.clinic, shot.m, sun, stat);
      if (frame.thimble) drawProp(thimbleBuffer, thimbleData.byteLength / 16, frame.thimble, shot.m, sun, stat);
      if (hero && player && !player.hidden) {
        bindTexture(gl, 2, atlases[2]);
        hero.draw(player, shot.m, view.eye, sun, time, region, stat, frame.pocketSeryoga === true);
      }
      if (npcs && frame.actors?.length) npcs.draw(frame.actors, shot.m, view.eye, sun, time, region, stat);
      return stat;
    }

    return {draw};
  }

  window.PearlRenderer = Object.freeze({create});
})();
