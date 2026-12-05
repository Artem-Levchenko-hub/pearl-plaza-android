(() => {
  "use strict";

  function create(element) {
    let source;
    let seconds = 0;
    let rate = 1;
    let playing = false;
    let needsInput = false;
    let failed = false;
    let pending;

    function sync(force = false, input = false) {
      if (!source) return;
      if (element.playbackRate !== rate) element.playbackRate = rate;
      const end = Number.isFinite(element.duration) ? element.duration : Infinity;
      const position = Math.min(seconds, end);
      if (element.readyState > 0 && !element.seeking &&
          Math.abs(element.currentTime - position) > (force ? .01 : .18)) {
        element.currentTime = position;
      }
      if (!playing || seconds >= end || failed) {
        if (!element.paused) element.pause();
        return;
      }
      if (!element.paused || pending || (needsInput && !input)) return;
      const attempt = {};
      pending = attempt;
      needsInput = false;
      Promise.resolve(element.play()).then(() => {
        if (pending !== attempt) return;
        pending = null;
        if (!playing) element.pause();
      }, error => {
        if (pending !== attempt) return;
        pending = null;
        if (error.name === "NotAllowedError") needsInput = true;
        else if (error.name !== "AbortError") failed = true;
      });
    }

    function update(time, playbackRate, active, input = false) {
      const force = playing !== active || rate !== playbackRate;
      seconds = Math.max(0, time);
      rate = playbackRate;
      playing = active;
      sync(force, input);
    }

    function stop() {
      if (!source) return;
      source = null;
      pending = null;
      needsInput = failed = false;
      playing = false;
      element.pause();
      element.removeAttribute("src");
      element.load();
    }

    function open(path, time, playbackRate, active) {
      stop();
      if (!path) return;
      source = path;
      element.src = path;
      update(time, playbackRate, active);
    }

    element.addEventListener("loadedmetadata", () => sync(true));
    element.addEventListener("error", () => {
      if (source && element.error) {
        failed = true;
        sync();
      }
    });
    return {open, update, stop, onInput: () => sync(true, true)};
  }

  globalThis.PearlStoryAudio = {create};
})();
