(() => {
  "use strict";

  function create(data, saved) {
    const stages = new Map(data.stages.map(stage => [stage.code, stage]));
    const clips = new Map(data.clips.map(clip => [clip.id, clip]));
    const initial = data.arrival.stage;
    const validSave = saved?.schema === data.schema && stages.has(saved.stage);
    let stage = validSave ? saved.stage : initial;
    if (validSave && Array.isArray(saved.pending)) {
      for (const id of ["artem_wakes", "grisha_balcony"]) {
        const clip = clips.get(id);
        if (clip?.legacyStage === stage && saved.pending.includes(id)) stage = clip.stage;
      }
    }
    let arrivalSeen = validSave && saved.arrivalSeen === true;
    let director = validSave && saved.director === true;
    let pending = validSave && Array.isArray(saved.pending)
      ? saved.pending.filter(id => {
        const clip = clips.get(id);
        return clip && (clip.stage == null || clip.stage === stage || clip.legacyStage === stage);
      })
      : [];
    const activeScene = () => clips.get(pending[0]) ?? null;
    const resumed = validSave && activeScene() && saved.scene?.id === pending[0] ? saved.scene : null;
    let seconds = Number.isFinite(resumed?.seconds) ? Math.min(activeScene().duration, Math.max(0, resumed.seconds)) : 0;
    let paused = resumed?.paused === true;
    let dialogue = [];
    let chase;

    function enter(code, actorPosition) {
      stage = code;
      const route = stages.get(code).chase;
      chase = route ? {route, goal: 1, position: actorPosition ?? route[0]} : null;
    }

    enter(stage);

    function updateChase(dt, player, grounded, collision) {
      if (!chase || pending.length || dt <= 0) return;
      const {route, goal, position} = chase;
      const playerDistance = Math.hypot(player.x - position.x, player.z - position.z);
      const {waitRange, slowRange, pace, paceIncrement, latePace, slowFactor, levelTolerance} = data.cast.markChase;
      if (!grounded || goal >= route.length || playerDistance > waitRange ||
          Math.abs(player.y - position.y) > levelTolerance) {
        if (position.speed) chase.position = {...position, speed: 0};
        return;
      }
      const next = route[goal];
      const dx = next.x - position.x, dz = next.z - position.z;
      const distance = Math.hypot(dx, dz);
      const chasePace = goal === route.length - 1 ? latePace :
        pace + (stages.get(stage).id === "mark_chase_last" ? paceIncrement : 0);
      const speed = chasePace * (playerDistance > slowRange ? slowFactor : 1);
      const fraction = distance > 0 ? Math.min(1, speed * dt / distance) : 0;
      const moved = collision.move(position, dx * fraction, dz * fraction);
      const travelled = Math.hypot(moved.x - position.x, moved.z - position.z);
      chase.position = {...moved, speed: travelled / dt, yaw: Math.atan2(dx, -dz)};
      if (Math.hypot(next.x - moved.x, next.z - moved.z) <= .14) chase.goal++;
    }

    function canAct() {
      return !chase || chase.goal >= chase.route.length - 1;
    }

    function start() {
      if (stage === initial && !arrivalSeen) {
        arrivalSeen = true;
        pending.push(...data.arrival.clips);
      }
    }

    function interact() {
      if (pending.length || !canAct()) return false;
      const ending = director ? "director" : "fired";
      const edge = stages.get(stage).edges.find(choice => choice.when === "always" || choice.when === ending);
      if (!edge) return false;
      enter(edge.to, chase?.position);
      pending.push(...edge.clips);
      dialogue = edge.dialogue;
      return true;
    }

    function finish(clip) {
      if (!pending.length || pending[0] !== clip) return false;
      pending.shift();
      seconds = 0;
      paused = false;
      const transition = stages.get(stage).completion;
      if (transition?.clip === clip) enter(transition.to);
      return true;
    }

    function readNote() {
      const note = stages.get(stage).note;
      if (!note || pending.length) return false;
      enter(note.to);
      return true;
    }

    function advanceScene(dt) {
      const scene = activeScene();
      if (!scene) return false;
      if (!paused && Number.isFinite(dt) && dt > 0) seconds = Math.min(scene.duration, seconds + dt);
      return seconds >= scene.duration;
    }

    function toggleScenePause() {
      if (activeScene()) paused = !paused;
      return paused;
    }

    function select(code, selectedDirector = director) {
      const destination = stages.get(code);
      if (!destination) return false;
      enter(code);
      arrivalSeen = true;
      director = selectedDirector;
      dialogue = [];
      pending = [];
      seconds = 0;
      paused = false;
      // A scene checkpoint starts with the selected scene and follows the native completion chain.
      let next = destination;
      while (next.completion) {
        pending.push(next.completion.clip);
        next = stages.get(next.completion.to);
      }
      return true;
    }

    function reset() {
      enter(initial);
      arrivalSeen = false;
      director = false;
      pending = [];
      dialogue = [];
      seconds = 0;
      paused = false;
    }

    function save() {
      const scene = activeScene() ? {id: pending[0], seconds, paused} : null;
      return {schema: data.schema, stage, arrivalSeen, director, pending: [...pending], scene};
    }

    function takeDialogue() {
      const lines = dialogue;
      dialogue = [];
      return lines;
    }

    return {
      start, interact, finish, readNote, select, reset, save, takeDialogue, updateChase, canAct,
      activeScene, advanceScene, toggleScenePause, sceneTime: () => seconds, scenePaused: () => paused,
      current: () => stages.get(stage), clip: () => pending[0] ?? null,
      target: () => chase?.position ?? stages.get(stage).position,
      setDirector: selected => { director = selected; },
    };
  }

  globalThis.PearlStoryRuntime = {create};
})();
