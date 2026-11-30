import assert from "node:assert/strict";
import "./story-audio.js";

class Media extends EventTarget {
  paused = true;
  playbackRate = 1;
  currentTime = 0;
  readyState = 0;
  duration = NaN;
  attempts = 0;
  blocked = false;
  source = "";

  set src(value) { this.source = value; }
  removeAttribute() { this.source = ""; }
  load() {
    this.currentTime = 0;
    this.readyState = 0;
    this.duration = NaN;
  }
  metadata(duration) {
    this.readyState = 1;
    this.duration = duration;
    this.dispatchEvent(new Event("loadedmetadata"));
  }
  play() {
    this.attempts++;
    if (this.nextPlay) {
      const play = this.nextPlay;
      this.nextPlay = null;
      return play;
    }
    if (this.blocked) return Promise.reject(new DOMException("Requires a user gesture", "NotAllowedError"));
    this.paused = false;
    return Promise.resolve();
  }
  pause() { this.paused = true; }
}

const media = new Media();
const audio = PearlStoryAudio.create(media);
const tick = () => new Promise(resolve => setImmediate(resolve));

audio.open("story-audio/grisha_balcony.m4a", 8.48, 1, false);
media.metadata(14.10);
assert.equal(media.currentTime, 8.48, "restored paused audio seeks as soon as metadata arrives");
assert.equal(media.attempts, 0);
audio.update(8.48, 1, true);
await tick();
assert(!media.paused);
assert.equal(media.attempts, 1);
audio.update(10.5, 2, true);
assert.equal(media.playbackRate, 2);
assert.equal(media.currentTime, 10.5, "audio follows a delayed scene tick");
audio.update(10.5, 2, false);
assert(media.paused, "the shared audio pauses with the scene");
audio.update(14.1, 2, true);
assert(media.paused);
assert.equal(media.attempts, 1, "audio shorter than the scene does not restart");

let startLate;
media.nextPlay = new Promise(resolve => { startLate = resolve; });
audio.open("story-audio/canal_lift.m4a", .3, 1, true);
audio.update(.3, 1, false);
media.paused = false;
startLate();
await tick();
assert(media.paused, "a decoder starting after pause cannot leak audio");

media.blocked = true;
audio.open("story-audio/credits.m4a", 0, 1, true);
media.metadata(6.7);
await tick();
const blockedAttempts = media.attempts;
audio.update(.8, 1, true);
await tick();
assert.equal(media.attempts, blockedAttempts, "blocked playback waits for an ordinary gesture");
media.blocked = false;
audio.onInput();
await tick();
assert.equal(media.attempts, blockedAttempts + 1);
assert.equal(media.currentTime, .8);
assert(!media.paused);

let failOldPlay;
media.nextPlay = new Promise((_, reject) => { failOldPlay = reject; });
audio.open("story-audio/ending_director.m4a", 1, 1, true);
audio.open("story-audio/epilogue.m4a", 0, 1, true);
media.metadata(15.6);
failOldPlay(new DOMException("Old clip", "NotAllowedError"));
await tick();
audio.update(.43, 1, false);
audio.update(.43, 1, true);
await tick();
assert(!media.paused, "a replaced clip's rejection cannot block the current track");
audio.stop();
assert(media.paused && !media.source, "skipping unloads the outgoing audio");
const played = media.attempts;
audio.open(null, 0, 1, true);
audio.update(2, 1, true);
assert.equal(media.attempts, played, "a scene without a track stays quiet");
console.log("Scene audio pause, seek, 2×, restore, skip, autoplay recovery and clip switching passed.");
