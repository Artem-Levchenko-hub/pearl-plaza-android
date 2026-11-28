(() => {
  "use strict";

  function create(data, saved) {
    const stages = new Map(data.stages.map(stage => [stage.code, stage]));
    const clipIds = new Set(data.clips.map(clip => clip.id));
    const initial = data.arrival.stage;
    const validSave = saved?.schema === data.schema && stages.has(saved.stage);
    let stage = validSave ? saved.stage : initial;
    let arrivalSeen = validSave && saved.arrivalSeen === true;
    let director = validSave && saved.director === true;
    let pending = validSave && Array.isArray(saved.pending)
      ? saved.pending.filter(clip => clipIds.has(clip)) : [];
    let dialogue = [];

    function start() {
      if (stage === initial && !arrivalSeen) {
        arrivalSeen = true;
        pending.push(...data.arrival.clips);
      }
    }

    function interact() {
      if (pending.length) return false;
      const ending = director ? "director" : "fired";
      const edge = stages.get(stage).edges.find(choice => choice.when === "always" || choice.when === ending);
      if (!edge) return false;
      stage = edge.to;
      pending.push(...edge.clips);
      dialogue = edge.dialogue;
      return true;
    }

    function finish(clip) {
      if (!pending.length || pending[0] !== clip) return false;
      pending.shift();
      const transition = stages.get(stage).completion;
      if (transition?.clip === clip) stage = transition.to;
      return true;
    }

    function select(code, selectedDirector = director) {
      const destination = stages.get(code);
      if (!destination) return false;
      stage = code;
      arrivalSeen = true;
      director = selectedDirector;
      dialogue = [];
      pending = [];
      // A film checkpoint starts with the selected film and follows the native completion chain.
      let next = destination;
      while (next.completion) {
        pending.push(next.completion.clip);
        next = stages.get(next.completion.to);
      }
      return true;
    }

    function reset() {
      stage = initial;
      arrivalSeen = false;
      director = false;
      pending = [];
      dialogue = [];
    }

    function save() {
      return {schema: data.schema, stage, arrivalSeen, director, pending: [...pending]};
    }

    function takeDialogue() {
      const lines = dialogue;
      dialogue = [];
      return lines;
    }

    return {
      start, interact, finish, select, reset, save, takeDialogue,
      current: () => stages.get(stage), clip: () => pending[0] ?? null,
      setDirector: selected => { director = selected; },
    };
  }

  globalThis.PearlStoryRuntime = {create};
})();
