(() => {
  "use strict";

  const clamp = (value, low, high) => Math.max(low, Math.min(high, value));

  function inside(ring, x, z) {
    let result = false;
    for (let i = 1; i < ring.length; i++) {
      const [ax, az] = ring[i - 1], [bx, bz] = ring[i];
      if ((az > z) !== (bz > z) && x < ax + (bx - ax) * (z - az) / (bz - az)) result = !result;
    }
    return result;
  }

  function nearest(ring, x, z, best) {
    for (let i = 1; i < ring.length; i++) {
      const [ax, az] = ring[i - 1], [bx, bz] = ring[i];
      const dx = bx - ax, dz = bz - az, length = dx * dx + dz * dz;
      const t = length ? clamp(((x - ax) * dx + (z - az) * dz) / length, 0, 1) : 0;
      const px = ax + dx * t, pz = az + dz * t;
      const distance = (px - x) ** 2 + (pz - z) ** 2;
      if (distance < best.distance) {
        best.x = px;
        best.z = pz;
        best.distance = distance;
      }
    }
    return best;
  }

  function polygon(rings) {
    let x0 = Infinity, z0 = Infinity, x1 = -Infinity, z1 = -Infinity;
    for (const [x, z] of rings[0]) {
      x0 = Math.min(x, x0); z0 = Math.min(z, z0);
      x1 = Math.max(x, x1); z1 = Math.max(z, z1);
    }
    return {rings, x0, z0, x1, z1};
  }

  function contains(shape, x, z) {
    if (x < shape.x0 || x > shape.x1 || z < shape.z0 || z > shape.z1) return false;
    return inside(shape.rings[0], x, z) && !shape.rings.slice(1).some(ring => inside(ring, x, z));
  }

  function hit(shape, x, z, radius) {
    if (x < shape.x0 - radius || x > shape.x1 + radius
        || z < shape.z0 - radius || z > shape.z1 + radius) return false;
    if (contains(shape, x, z)) return true;
    if (radius <= 0) return false;
    const result = {distance: radius * radius};
    return shape.rings.some(ring => nearest(ring, x, z, result).distance < radius * radius);
  }

  function ramp([start, end, width, low, high]) {
    const dx = end[0] - start[0], dz = end[1] - start[1];
    const length = Math.hypot(dx, dz);
    return {x: start[0], z: start[1], ux: dx / length, uz: dz / length,
      length, half: width / 2, low, high};
  }

  function rampPosition(profile, x, z) {
    const dx = x - profile.x, dz = z - profile.z;
    return {along: dx * profile.ux + dz * profile.uz,
      across: Math.abs(dz * profile.ux - dx * profile.uz)};
  }

  function rampTop(profile, along) {
    return profile.low + (profile.high - profile.low) * clamp(along / profile.length, 0, 1);
  }

  function createCollision(data) {
    const terrain = globalThis.PearlGroundRelief.height;
    const rules = data.rules;
    const radius = rules.radius, step = rules.step, skin = rules.skin;
    const standingHeight = rules.standingHeight ?? 1.85;
    const thickness = rules.deckThickness ?? .21;
    const edgeSkin = rules.edgeSkin ?? .0001;
    const cells = new Map();
    const coordinate = value => Math.floor(value / rules.cell);
    const key = (x, z) => `${x},${z}`;
    const add = solid => {
      for (let z = coordinate(solid.z0 - 1); z <= coordinate(solid.z1 + 1); z++) {
        for (let x = coordinate(solid.x0 - 1); x <= coordinate(solid.x1 + 1); x++) {
          const index = key(x, z);
          if (!cells.has(index)) cells.set(index, []);
          cells.get(index).push(solid);
        }
      }
    };
    for (const rings of data.obstacles) add({...polygon(rings), height: Infinity});
    for (const [rings, height, allowStep = true] of data.raised) {
      const solid = {...polygon(rings), height, allowStep};
      if (!allowStep) {
        solid.rail = [terrain(solid.x0, solid.z0), terrain(solid.x1, solid.z0),
          terrain(solid.x1, solid.z1), terrain(solid.x0, solid.z1)];
      }
      add(solid);
    }
    const empty = [];
    const solids = (x, z) => cells.get(key(coordinate(x), coordinate(z))) || empty;
    const room = data.interior ? polygon(data.interior.region) : null;
    const decks = (data.interior?.decks || []).map(([rings, top]) => ({shape: polygon(rings), top}));
    const walls = (data.interior?.walls || []).map(([rings, low, top]) => ({shape: polygon(rings), low, top}));
    const ramps = (data.interior?.ramps || []).map(ramp);
    const wetAreas = (data.water?.areas || []).map(polygon);

    function top(solid, x, z) {
      if (solid.allowStep) return terrain(x, z) + solid.height;
      const u = clamp((x - solid.x0) / Math.max(.00001, solid.x1 - solid.x0), 0, 1);
      const v = clamp((z - solid.z0) / Math.max(.00001, solid.z1 - solid.z0), 0, 1);
      const [a, b, c, d] = solid.rail;
      return solid.height + (v <= u ? a + u * (b - a) + v * (c - b) : a + u * (c - d) + v * (d - a));
    }

    function floor(x, z, hintY) {
      if (room && contains(room, x, z)) {
        const maxY = Number.isFinite(hintY) ? hintY + step + skin : step;
        let result = -Infinity;
        for (const deck of decks)
          if (deck.top <= maxY && deck.top > result && hit(deck.shape, x, z, edgeSkin)) result = deck.top;
        for (const wall of walls)
          if (wall.top <= maxY && wall.top > result && hit(wall.shape, x, z, radius)) result = wall.top;
        for (const profile of ramps) {
          const {along, across} = rampPosition(profile, x, z);
          const height = rampTop(profile, along);
          if (along >= -edgeSkin && along <= profile.length + edgeSkin
              && across <= profile.half + edgeSkin && height <= maxY && height > result) result = height;
        }
        return result;
      }
      let result = terrain(x, z);
      const maxY = Number.isFinite(hintY) ? hintY + step + skin : Infinity;
      for (const solid of solids(x, z)) {
        if (!Number.isFinite(solid.height) || !contains(solid, x, z)) continue;
        const height = top(solid, x, z);
        if (height <= maxY) result = Math.max(height, result);
      }
      for (const [x0, z0, x1, z1, height] of data.supports)
        if (x > x0 && x < x1 && z > z0 && z < z1 && height <= maxY) result = Math.max(result, height);
      return result;
    }

    function solidAt(x, z, r = radius, y) {
      if (solids(x, z).some(solid => !Number.isFinite(solid.height) && hit(solid, x, z, r))) return true;
      if (!Number.isFinite(y)) return false;
      return walls.some(wall => y > wall.low && y < wall.top && hit(wall.shape, x, z, r))
          || decks.some(deck => y > deck.top - thickness && y < deck.top && hit(deck.shape, x, z, r));
    }

    function boundary(x, z, r) {
      return inside(data.play, x, z)
          && nearest(data.play, x, z, {distance: Infinity}).distance >= r * r;
    }

    function walkable(x, z, r = radius) {
      return boundary(x, z, r) && !solidAt(x, z, r);
    }

    function wet(x, y, z) {
      return y <= (data.water?.level ?? -Infinity) + .20
          && wetAreas.some(area => contains(area, x, z));
    }

    function bodyBlocked(x, y, z, oldY, r) {
      const foot = oldY + skin, head = Math.max(oldY, y) + standingHeight - skin;
      for (const wall of walls)
        if (wall.top > foot && wall.low < head && hit(wall.shape, x, z, r)) return true;
      for (const deck of decks)
        if (deck.top > oldY + step + skin && deck.top - thickness < head && hit(deck.shape, x, z, r)) return true;
      return false;
    }

    function occupy(x, z, referenceY) {
      if (!walkable(x, z)) return null;
      const y = floor(x, z, referenceY);
      if (!Number.isFinite(y) || y > referenceY + step + skin || wet(x, y, z)
          || bodyBlocked(x, y, z, referenceY, radius)) return null;
      for (const solid of solids(x, z)) {
        if (!Number.isFinite(solid.height) || !hit(solid, x, z, radius)) continue;
        if (solid.allowStep) {
          if (top(solid, x, z) > referenceY + step + skin) return null;
        } else {
          const point = {distance: Infinity};
          for (const ring of solid.rings) nearest(ring, x, z, point);
          if (top(solid, point.x, point.z) > referenceY + skin) return null;
        }
      }
      for (const [x0, z0, x1, z1, height] of data.supports) {
        if (height <= referenceY + step + skin) continue;
        if ((x - clamp(x, x0, x1)) ** 2 + (z - clamp(z, z0, z1)) ** 2 < radius ** 2) return null;
      }
      return {x, y, z};
    }

    function move(position, dx, dz) {
      const length = Math.hypot(dx, dz);
      if (!Number.isFinite(length) || length === 0) return {...position};
      const count = Math.ceil(length / .11);
      const mx = dx / count, mz = dz / count;
      let current = position;
      for (let i = 0; i < count; i++) {
        const both = occupy(current.x + mx, current.z + mz, current.y);
        if (both) current = both;
        else {
          current = occupy(current.x + mx, current.z, current.y) || current;
          current = occupy(current.x, current.z + mz, current.y) || current;
        }
      }
      return {...current};
    }

    function approach(target, heading = 0, reach = 1.65) {
      const distances = reach < 1 ? [reach * .69] : [1.35, 1.10, 1.65];
      for (const distance of distances) {
        for (let i = 0; i < 16; i++) {
          const angle = heading + i * Math.PI / 8;
          const x = target.x - Math.sin(angle) * distance;
          const z = target.z + Math.cos(angle) * distance;
          const y = floor(x, z, target.y);
          if (!Number.isFinite(y) || Math.abs(y - target.y) > .30 || !occupy(x, z, y)) continue;
          let blocked = false;
          const count = Math.ceil(distance / .12);
          for (let probe = 1; probe <= count; probe++) {
            const t = probe / count;
            if (solidAt(x + (target.x - x) * t, z + (target.z - z) * t, .08,
                        y + (target.y - y) * t + .8)) { blocked = true; break; }
          }
          if (!blocked) return {x, y, z};
        }
      }
      return null;
    }

    return {terrain, floor, solidAt, walkable, move, approach};
  }

  globalThis.PearlCollision = {create: createCollision};
})();
