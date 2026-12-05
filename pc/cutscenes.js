(() => {
  "use strict";

  const clamp = (n, min, max) => Math.max(min, Math.min(max, n));
  const smooth = value => {
    const t = clamp(value, 0, 1);
    return t * t * (3 - 2 * t);
  };
  const grishaArc = new Set(["grisha_call", "grisha_wait", "grisha_hall", "grisha_balcony"]);
  // Follow the takeoff, touchdown and handoff in balcony_shot.py.
  const takeoff = 8.48, touchdown = 12.20, handoff = 13.10;

  function create(data, collision) {
    const sources = new Map();
    for (const stage of data.stages) {
      for (const edge of stage.edges) {
        for (const id of edge.clips) sources.set(id, stage);
      }
    }
    const clinic = data.stages.find(stage => stage.id === "clinic_bench").position;
    const revealStage = data.stages.find(stage => stage.id === "seryoga");

    function castPoint(anchor, angle, occupied) {
      for (let step = 0; step < 16; step++) {
        const direction = angle + step * Math.PI / 8;
        const x = anchor.x + Math.cos(direction) * 1.38;
        const z = anchor.z + Math.sin(direction) * 1.38;
        const y = collision.floor(x, z, anchor.y);
        if (Math.abs(y - anchor.y) <= .3 && collision.walkable(x, z) && !collision.solidAt(x, z, .31, y + .7) &&
            occupied.every(person => Math.hypot(x - person.x, z - person.z) >= .7)) return {x, y, z};
      }
      return null;
    }

    function markForStage(id, denis, actors, travellingTogether = false) {
      if (!grishaArc.has(id) && !travellingTogether) return null;
      const location = castPoint(denis, denis.yaw + .22, [denis, ...actors]);
      return location && {...location, id: "mark", yaw: denis.yaw, speed: denis.speed};
    }

    function followGrisha(previous, denis, dt) {
      const landing = data.sceneHandoffs.grisha_balcony.actors[0];
      const separation = previous && Math.hypot(previous.x - denis.x, previous.z - denis.z);
      if (!previous || separation > 28 || Math.abs(previous.y - denis.y) > 1.6) {
        if (Math.hypot(landing.x - denis.x, landing.z - denis.z) < 5 && Math.abs(landing.y - denis.y) < .4)
          return landing;
        const point = castPoint(denis, denis.yaw + Math.PI * .5, [denis]);
        return point && {...landing, ...point, yaw: denis.yaw};
      }
      if (dt <= 0) return previous;
      if (separation < 1.65) return previous.speed ? {...previous, speed: 0} : previous;
      const dx = denis.x - Math.sin(denis.yaw) * 1.2 - previous.x;
      const dz = denis.z + Math.cos(denis.yaw) * 1.2 - previous.z;
      const fraction = Math.min(1, Math.max(1.8, (denis.speed ?? 0) + .36) * dt / Math.max(.001, Math.hypot(dx, dz)));
      const moved = collision.move(previous, dx * fraction, dz * fraction);
      const speed = Math.hypot(moved.x - previous.x, moved.z - previous.z) / dt;
      return {...previous, ...moved, speed, yaw: speed > .02 ? Math.atan2(dx, -dz) : previous.yaw};
    }

    function begin(shot, player) {
      const beforeParty = shot.id === "post_credits";
      const clinicScene = shot.id === "clinic_bench" || shot.id === "artem_wakes";
      const source = beforeParty ? revealStage : sources.get(shot.id);
      const anchor = source?.chase?.at(-1) ?? source?.position ?? data.spawn;
      const nearby = Math.hypot(player.x - anchor.x, player.z - anchor.z) <= 4 &&
        Math.abs(player.y - anchor.y) < .5;
      const approach = (source?.chase ? null : source?.approach) ?? collision.approach(anchor) ?? data.spawn;
      const point = nearby ? player : approach;
      const denis = {...point, yaw: shot.id === "arrival" ? data.spawn.yaw :
        Math.atan2(anchor.x - point.x, point.z - anchor.z), speed: 0};
      const ids = new Set(shot.cues.map(cue => cue.speaker));
      ids.delete("none");
      ids.delete("denis");
      if (source?.trigger?.kind === "actor") ids.add(source.id.startsWith("mark") ? "mark" : "vlad");
      if (shot.id === "grisha_call") ids.delete("grisha");
      const pocket = source?.pocketSeryoga && !["epilogue", "credits", "post_credits"].includes(shot.id);
      if (pocket) ids.delete("seryoga");
      if (shot.id === "grisha_balcony") ids.add("grisha");
      if (clinicScene) ids.add("artem");

      const actors = [];
      const mark = markForStage(shot.id, denis, actors);
      if (mark) {
        actors.push(mark);
        ids.delete("mark");
      }
      for (const id of ids) {
        const location = id === "seryoga" && (shot.id === "seryoga_ashtray" || beforeParty) ? anchor :
          id === "grisha" && shot.id === "grisha_balcony" ? data.sceneHandoffs.grisha_balcony.actors[0] :
          id === "artem" && clinicScene ? data.cast.artem.asleep :
          castPoint(anchor, denis.yaw + actors.length * 1.25, [denis, ...actors]);
        if (!location) continue;
        actors.push({...location, id, yaw: location.yaw ?? Math.atan2(denis.x - location.x, location.z - denis.z)});
      }
      return {shot, anchor, denis, actors, pocket, clinic: clinicScene};
    }

    function artemWakePose(actor, seconds) {
      const {hz, poses} = data.cast.artem.wake;
      const at = clamp(seconds * hz, 0, poses.length - 1);
      const frame = Math.floor(at), fraction = at - frame;
      const next = poses[Math.min(poses.length - 1, frame + 1)];
      const [pose, [spread, lookPitch, roll, scale, headLift]] = poses[frame].map((values, block) =>
        values.map((value, i) => value + (next[block][i] - value) * fraction));
      return {...actor, x: pose[0], y: pose[1], z: pose[2], pose, spread, lookPitch, roll, scale, headLift};
    }

    function view(target, yaw, distance, lift, fov) {
      const ray = [target[0] - Math.sin(yaw) * distance, target[1] + lift,
        target[2] + Math.cos(yaw) * distance];
      const delta = ray.map((value, i) => value - target[i]);
      let fraction = 1;
      for (let step = .38; step <= distance; step += .21) {
        const f = step / distance;
        if (collision.solidAt(target[0] + delta[0] * f, target[2] + delta[2] * f, .13, target[1] + delta[1] * f)) {
          fraction = Math.max(.16, (step - .24) / distance);
          break;
        }
      }
      const eye = target.map((value, i) => value + delta[i] * fraction);
      eye[1] = Math.max(eye[1], collision.floor(eye[0], eye[2], target[1]) + .22);
      return {eye, target, yaw, fov};
    }

    function frame(scene, seconds, hour) {
      const {shot, anchor, denis} = scene;
      const progress = clamp(seconds / shot.duration, 0, 1);
      const cue = shot.cues.find(entry => entry.start <= seconds && seconds < entry.end);
      const reveal = shot.id === "seryoga_ashtray";
      const tiny = reveal || shot.id === "post_credits";
      const epilogue = shot.id === "epilogue";
      const balcony = shot.id === "grisha_balcony";
      const emergence = reveal ? smooth((seconds - (shot.cues.find(entry => entry.speaker === "seryoga")?.start ?? 2) + .35) / 1.8) : 1;
      const actors = scene.actors.map(actor => {
        if (actor.id === "artem" && scene.clinic) {
          return shot.id === "artem_wakes" ? artemWakePose(actor, seconds) : actor;
        }
        const talking = actor.id === cue?.speaker && !(actor.id === "mark" && grishaArc.has(shot.id));
        let x = actor.x, y = actor.y, z = actor.z, earAngle = 0;
        let scale = 1, spread = talking ? .16 + .10 * Math.sin(seconds * 5) : 0;
        let hidden = false;
        if (actor.id === "seryoga" && tiny) {
          y += .06 + .13 * emergence;
          scale = .05 + .17 * emergence;
          spread += .43 * emergence;
        }
        if (actor.id === "seryoga" && epilogue) scale = .18 + .82 * smooth((progress - .59) / .19);
        if (actor.id === "grisha" && balcony) {
          const flight = clamp((seconds - takeoff) / (touchdown - takeoff), 0, 1);
          const sweep = Math.sin(Math.PI * flight);
          hidden = seconds < takeoff;
          x += -3.5 * (1 - flight) + 4.3 * sweep;
          z -= .7 * (1 - flight) + .8 * sweep;
          y += 16.4 * (1 - smooth(flight));
          spread += .8 * (1 - smooth((flight - .75) / .25));
          const flap = smooth((seconds - takeoff) / .28) * (1 - smooth((seconds - touchdown + .42) / .42));
          earAngle = .84 * flap * Math.sin((seconds - takeoff + .3) * 2 * Math.PI * 1.83);
        }
        if (actor.id === "vlad" && shot.id.startsWith("vlad_")) spread += .32 + .19 * Math.sin(seconds * 6);
        return {...actor, x, y, z, scale, spread, earAngle,
          hidden: hidden || actor.id === "seryoga" && ((reveal && emergence === 0) || (epilogue && progress < .35)),
          lookPitch: talking ? .07 * Math.sin(seconds * 4) : 0};
      });
      const speaker = actors.find(actor => actor.id === cue?.speaker && !actor.hidden);
      const close = tiny && emergence > 0 ? smooth((progress - .10) / .13) * (1 - smooth((progress - .82) / .16)) : 0;
      const target = [(anchor.x + denis.x) * .5, anchor.y + 1.23, (anchor.z + denis.z) * .5];
      if (speaker && !tiny) {
        target[0] += (speaker.x - target[0]) * .35;
        target[1] += (speaker.y + .95 - target[1]) * .34;
        target[2] += (speaker.z - target[2]) * .35;
      }
      if (close) {
        target[0] += (anchor.x - target[0]) * close;
        target[1] += (anchor.y + .28 - target[1]) * close;
        target[2] += (anchor.z - target[2]) * close;
      }
      const falling = balcony && actors.find(actor => actor.id === "grisha" && !actor.hidden);
      if (falling) {
        const altitude = falling.y - anchor.y;
        const tracking = .62 * smooth(altitude / 2);
        target[0] += (falling.x - target[0]) * tracking;
        target[1] += altitude * .8;
        target[2] += (falling.z - target[2]) * tracking;
      }
      const camera = balcony && seconds >= handoff ? data.sceneHandoffs.grisha_balcony.view :
        view(target, denis.yaw + .57 + .37 * smooth(progress), 4.35 - close * 2.9, .85 - close * .47, 54 - close * 12);
      return {camera, caption: cue?.caption ?? "", player: denis, actors, time: seconds, hour,
        clinic: scene.clinic ? [clinic.x, clinic.y, clinic.z] : null,
        thimble: tiny ? [anchor.x, anchor.y, anchor.z] : null,
        pocketSeryoga: Boolean(scene.pocket || (epilogue && progress < .35))};
    }

    return {begin, frame, markForStage, followGrisha};
  }

  globalThis.PearlCutscenes = {create};
})();
