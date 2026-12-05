(async () => {
  "use strict";

  const byId = id => document.getElementById(id);
  const canvas = byId("world");
  const hud = byId("hud");
  const pause = byId("pause");
  const checkpoints = byId("stages");
  const note = byId("note");
  const cutscene = byId("cutscene");
  const sceneCaption = byId("scene-caption");
  const sceneProgress = byId("scene-progress");
  const scenePlay = byId("scene-play");
  const sceneSpeed = byId("scene-speed");
  const status = byId("status");
  const resume = byId("resume");
  const choose = byId("choose");
  const interact = byId("interact");
  const subtitle = byId("subtitle");
  const marker = byId("marker");
  const keys = new Set();
  const askSeryoga = "Спросить Серёгу";
  const actionText = interact.querySelector("span");
  const storageKey = "pearl-plaza-pc-story";
  const releaseKeys = () => keys.clear();
  const clamp = (value, low, high) => Math.max(low, Math.min(value, high));
  const movement = new Set(["KeyW", "KeyA", "KeyS", "KeyD", "ShiftLeft", "ShiftRight", "Space"]);
  const keyScenes = new Set(["vlad", "mark", "mark_chase", "mark_chase_last", "mark_tame", "seryoga", "clinic_bench", "artem_wake", "grisha_balcony",
    "canal_snake", "canal_bucket", "canal_douse", "denis_home", "ending_director", "ending_fired", "post_credits"]);

  let saved;
  try {
    saved = JSON.parse(localStorage.getItem(storageKey));
  } catch {
    // Private windows can still play with an in-memory session.
  }

  try {
    const data = window.PearlStory;
    const collision = window.PearlCollision.create(window.PearlCollisionData);
    const cutsceneWorld = window.PearlCutscenes.create(data, collision);
    const sceneAudio = window.PearlStoryAudio.create(byId("story-audio"));
    let story = window.PearlStoryRuntime.create(data, saved?.story);
    let savedRun = null;
    const renderer = await window.PearlRenderer.create(canvas, window.PearlAssets);
    const clinic = data.stages.find(stage => stage.id === "clinic_bench").position;
    const clinicFloor = collision.floor(clinic.x, clinic.z, clinic.y);
    const clinicStages = new Set(["clinic_bench", "bakery_liza", "artem_wake", "artem_waking", "grisha_call"]);
    const sceneHandoffs = data.sceneHandoffs ?? {};
    const player = {...data.spawn, speed: 0};
    let mode = "pause";
    let wasLocked = false;
    let pitch = -.21;
    let cameraBack = 4;
    let verticalSpeed = 0;
    let grounded = true;
    let time = 0;
    let hourAtStart = Number.isFinite(saved?.hour) ? saved.hour : 15;
    let lastFrame;
    let lastSave = 0;
    let activeScene;
    let sceneRate = 1;
    let landingCamera;
    let grishaFollower;
    let lines = [];
    let lineEnds = 0;
    let notice;
    let dragging = false;
    let markerFloor;
    let targetStage, targetPosition;
    let hudTime = 0;
    let rendered = false;
    const worldHour = () => hourAtStart + time / 240;

    function restorePosition(value) {
      if (!value || ![value.x, value.y, value.z, value.yaw].every(Number.isFinite)) return false;
      const floor = collision.floor(value.x, value.z, value.y);
      if (!Number.isFinite(floor) || !collision.walkable(value.x, value.z, undefined, floor)) return false;
      Object.assign(player, {x: value.x, y: floor, z: value.z, yaw: value.yaw, speed: 0});
      grounded = true;
      verticalSpeed = 0;
      return true;
    }

    function save() {
      if (savedRun) return;
      try {
        const {x, y, z, yaw} = player;
        localStorage.setItem(storageKey, JSON.stringify({story: story.save(), position: {x, y, z, yaw}, hour: worldHour()}));
      } catch {
        // Saving is optional for a portable session.
      }
    }

    function stopPointer() {
      releaseKeys();
      dragging = false;
      if (document.pointerLockElement === canvas) document.exitPointerLock();
    }

    function lockPointer() {
      if (document.pointerLockElement || !canvas.requestPointerLock) return;
      try {
        canvas.requestPointerLock()?.catch(() => {});
      } catch {
        // With mouse capture unavailable, holding the mouse button rotates the camera.
      }
    }

    function showPause() {
      mode = "pause";
      syncSceneAudio();
      hud.hidden = true;
      stopPointer();
      save();
      if (!pause.open) pause.showModal();
      resume.focus();
    }

    function runCamera() {
      mode = "play";
      hud.hidden = false;
      if (pause.open) pause.close();
      if (checkpoints.open) checkpoints.close();
      updateHud();
    }

    function playCurrent() {
      if (story.clip()) {
        openScene();
      } else {
        activeScene = null;
        sceneAudio.stop();
        if (openNote()) return;
        runCamera();
        lockPointer();
      }
    }

    function openNote() {
      const paper = story.current().note;
      if (!paper) return false;
      mode = "note";
      stopPointer();
      if (pause.open) pause.close();
      if (checkpoints.open) checkpoints.close();
      hud.hidden = cutscene.hidden = true;
      byId("note-title").textContent = paper.title;
      byId("note-text").textContent = paper.text;
      if (!note.open) note.showModal();
      byId("read-note").focus();
      return true;
    }

    function readNote() {
      if (!story.readNote()) return;
      note.close();
      save();
      runCamera();
      lockPointer();
    }

    function openScene() {
      const shot = story.activeScene();
      if (!shot) return;
      story.takeDialogue();
      lines = [];
      lineEnds = 0;
      if (shot.gameplay) {
        activeScene = {shot};
        cutscene.hidden = true;
        sceneAudio.open(shot.audio, story.sceneTime(), 1, !story.scenePaused() && !document.hidden);
        runCamera();
        save();
        return;
      }
      activeScene = cutsceneWorld.begin(shot, player);
      mode = "scene";
      lastFrame = undefined;
      sceneAudio.open(shot.audio, story.sceneTime(), sceneRate, !story.scenePaused() && !document.hidden);
      stopPointer();
      if (pause.open) pause.close();
      if (checkpoints.open) checkpoints.close();
      hud.hidden = true;
      cutscene.dataset.scene = shot.id;
      cutscene.hidden = false;
      sceneProgress.max = shot.duration;
      updateScenePause();
      drawScene();
      save();
    }

    function updateScenePause() {
      const paused = story.scenePaused();
      scenePlay.textContent = paused ? "Продолжить" : "Пауза";
      scenePlay.setAttribute("aria-pressed", String(paused));
    }

    function toggleScenePause() {
      if (mode !== "scene") return;
      story.toggleScenePause();
      lastFrame = undefined;
      syncSceneAudio(true);
      updateScenePause();
      save();
    }

    function drawScene() {
      const frame = cutsceneWorld.frame(activeScene, story.sceneTime(), worldHour());
      renderer.draw(frame.camera, {...frame, sceneId: activeScene.shot.id});
      sceneProgress.value = story.sceneTime();
      if (sceneCaption.textContent !== frame.caption) sceneCaption.textContent = frame.caption;
      sceneCaption.hidden = !frame.caption;
      rendered = true;
    }

    function syncSceneAudio(input = false) {
      const inline = activeScene?.shot.gameplay;
      if (mode === "scene" || inline) {
        const running = mode === "scene" || mode === "play";
        sceneAudio.update(story.sceneTime(), inline ? 1 : sceneRate, running && !story.scenePaused() && !document.hidden, input);
      }
    }

    function finishScene() {
      if (mode !== "scene" || !activeScene || !story.finish(activeScene.shot.id)) return;
      sceneAudio.stop();
      const handoff = sceneHandoffs[activeScene.shot.id];
      if (story.clip()) {
        openScene();
        return;
      }
      activeScene = null;
      if (handoff?.stage === story.current().code && restorePosition(handoff.player)) {
        hourAtStart = handoff.hour - time / 240;
        grishaFollower = handoff.actors.find(actor => actor.id === "grisha");
        playingFrame(handoff.view);
        landingCamera = {handoff, start: null};
      }
      cutscene.hidden = true;
      save();
      if (!openNote()) runCamera();
    }

    function refreshTarget() {
      const stage = story.current();
      const position = story.target();
      if (targetPosition !== position) {
        targetPosition = position;
        markerFloor = position && collision.floor(position.x, position.z, position.y);
      }
      if (targetStage === stage) return;
      targetStage = stage;
      byId("progress").textContent = stage.id === "complete" ? "" : (savedRun ? "Тест · " : "") + stage.progress;
      byId("objective").textContent = stage.objective;
      byId("marker-name").textContent = stage.marker;
    }

    function jumpToTarget() {
      const stage = story.current();
      const target = story.target();
      if (!target) return false;
      const clinicGoal = stage.id === "clinic_bench" || stage.id === "artem_wake";
      const frontOfBench = clinicGoal ? collision.approach(target, -Math.PI / 2 + .32) : null;
      const point = frontOfBench ?? (stage.chase ? null : stage.approach) ??
        collision.approach(target, player.yaw, stage.trigger?.radius);
      if (!point) {
        notice = {text: "Здесь не нашлось свободного места. Подойди к цели пешком.", until: time + 3};
        return false;
      }
      Object.assign(player, point, {yaw: Math.atan2(target.x - point.x, point.z - target.z), speed: 0});
      notice = null;
      grounded = true;
      verticalSpeed = 0;
      pitch = -.21;
      // Leave the camera near the player at narrow courtyards and building doors.
      cameraBack = 3.2;
      landingCamera = null;
      save();
      return true;
    }

    function showCheckpoints() {
      if (mode === "scene" || mode === "note") return;
      if (pause.open) pause.close();
      mode = "checkpoints";
      hud.hidden = true;
      stopPointer();
      const savedEnding = story.save().director ? "director" : "fired";
      checkpoints.querySelector(`input[value="${savedEnding}"]`).checked = true;
      byId("restart").hidden = Boolean(savedRun);
      byId("end-trial").hidden = !savedRun;
      for (const control of checkpoints.querySelectorAll("[data-stage]")) {
        if (+control.dataset.stage === story.current().code) control.setAttribute("aria-current", "step");
        else control.removeAttribute("aria-current");
      }
      byId("jump").disabled = !story.current().position;
      if (!checkpoints.open) checkpoints.showModal();
    }

    function chooseStage(code) {
      const director = checkpoints.querySelector('input[name="ending"]:checked').value === "director";
      if (!savedRun) {
        save();
        savedRun = {story: story.save(), position: {...player}, pitch, cameraBack, hour: worldHour(),
          landingCamera, time};
      }
      if (!story.select(code, director)) return;
      targetStage = null;
      notice = null;
      lines = [];
      lineEnds = 0;
      landingCamera = null;
      jumpToTarget();
      save();
      playCurrent();
    }

    function endTrial() {
      if (!savedRun) return;
      story = window.PearlStoryRuntime.create(data, savedRun.story);
      Object.assign(player, data.spawn, {speed: 0});
      grounded = true;
      verticalSpeed = 0;
      restorePosition(savedRun.position);
      pitch = savedRun.pitch;
      cameraBack = savedRun.cameraBack;
      hourAtStart = savedRun.hour - time / 240;
      landingCamera = savedRun.landingCamera;
      if (landingCamera && landingCamera.start !== null) landingCamera.start += time - savedRun.time;
      savedRun = null;
      targetStage = null;
      notice = null;
      lines = [];
      lineEnds = 0;
      story.start();
      save();
      playCurrent();
    }

    function available(distance) {
      const stage = story.current();
      if (mode !== "play" || !stage.trigger || !story.canAct() || story.clip()) return false;
      if (stage.trigger.kind === "anywhere") return true;
      if (!targetPosition || !grounded || distance > stage.trigger.radius
          || Math.abs(markerFloor - player.y) > stage.trigger.levelTolerance) return false;
      const dx = targetPosition.x - player.x;
      const dz = targetPosition.z - player.z;
      const probes = Math.max(1, Math.ceil(distance / .15));
      for (let step = 1; step <= probes; step++) {
        const t = step / probes;
        if (collision.solidAt(player.x + dx * t, player.z + dz * t, .08,
          player.y + (markerFloor - player.y) * t + .6)) return false;
      }
      return true;
    }

    function canAskSeryoga() {
      return mode === "play" && grounded && targetStage.pocketDestination === true;
    }

    function targetDirection(target) {
      const angle = Math.atan2(target.x - player.x, player.z - target.z) - player.yaw;
      return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    function advance(automatic = false) {
      if (automatic && !story.current().trigger?.autoApproach) return;
      refreshTarget();
      const target = targetPosition;
      const distance = target ? Math.hypot(target.x - player.x, target.z - player.z) : Infinity;
      if (!available(distance)) {
        if (!target || automatic || !canAskSeryoga()) return;
        followAfterLanding();
        const angle = targetDirection(target);
        const offset = Math.abs(angle);
        const direction = offset < Math.PI / 4 ? "прямо" : offset > 3 * Math.PI / 4 ? "позади"
          : angle > 0 ? "справа" : "слева";
        const meters = Math.round(distance);
        const hint = meters < 3 ? " рядом." : ` — ${meters} м ${direction}.`;
        notice = {text: `Серёга: «${targetStage.marker}»${hint}`, started: time, until: time + 4, pocket: true};
        updateHud();
        return;
      }
      if (!story.interact()) return;
      notice = null;
      if (story.clip()) {
        openScene();
      } else {
        save();
        lines = story.takeDialogue();
        lineEnds = 0;
        updateHud();
      }
    }

    function updateHud() {
      refreshTarget();
      const target = targetPosition;
      const distance = target ? Math.hypot(target.x - player.x, target.z - player.z) : Infinity;
      let indication = "";
      if (target) {
        const relative = targetDirection(target);
        const arrows = ["↑", "↗", "→", "↘", "↓", "↙", "←", "↖"];
        const arrow = arrows[(Math.round(relative / (Math.PI / 4)) + arrows.length) % arrows.length];
        indication = `${arrow} ${Math.round(distance)} м`;
      }
      byId("distance").textContent = indication;
      const label = available(distance) ? targetStage.action : canAskSeryoga() ? askSeryoga : "";
      if (actionText.textContent !== label) actionText.textContent = label;
      interact.hidden = !label;
      byId("mouse-hint").hidden = document.pointerLockElement === canvas;
      if (notice?.until < time) notice = null;
      if (time >= lineEnds) {
        subtitle.textContent = lines.shift() ?? "";
        lineEnds = time + clamp(subtitle.textContent.length * .045, 1.8, 4.5);
      }
      if (notice) {
        subtitle.textContent = notice.text;
        lineEnds = notice.until;
      }
      if (activeScene?.shot.gameplay) {
        const seconds = story.sceneTime();
        subtitle.textContent = activeScene.shot.cues.find(cue => cue.start <= seconds && seconds < cue.end)?.caption ?? "";
      }
      subtitle.hidden = !subtitle.textContent;
    }

    function move(dt) {
      const direction = Number(keys.has("KeyW")) - Number(keys.has("KeyS"));
      const sideways = Number(keys.has("KeyD")) - Number(keys.has("KeyA"));
      const inputLength = Math.hypot(direction, sideways);
      if (notice?.pocket && (inputLength || !grounded)) notice.pocket = false;
      const running = keys.has("ShiftLeft") || keys.has("ShiftRight");
      const speed = running ? 6.7 : 3.5;
      const sin = Math.sin(player.yaw);
      const cos = Math.cos(player.yaw);
      const previousX = player.x;
      const previousZ = player.z;
      if (inputLength > 0) {
        followAfterLanding();
        const step = speed * dt / inputLength;
        const next = collision.move(player, (sin * direction + cos * sideways) * step,
          (-cos * direction + sin * sideways) * step);
        player.x = next.x;
        player.z = next.z;
        if (grounded) player.y = next.y;
      }
      const targetSpeed = Math.hypot(player.x - previousX, player.z - previousZ) / Math.max(dt, .001);
      player.speed += (targetSpeed - player.speed) * Math.min(1, dt * 12);
      if (!grounded) {
        const floor = collision.floor(player.x, player.z, player.y);
        verticalSpeed -= 11 * dt;
        const nextY = player.y + verticalSpeed * dt;
        if (verticalSpeed <= 0 && nextY <= floor) {
          player.y = floor;
          verticalSpeed = 0;
          grounded = true;
        } else {
          player.y = nextY;
        }
      }
    }

    function followAfterLanding() {
      if (landingCamera?.start === null) landingCamera.start = time;
    }

    function camera() {
      if (landingCamera?.start === null) return landingCamera.handoff.view;
      const glance = notice?.pocket ? clamp(Math.min(time - notice.started, notice.until - time) / .55, 0, 1) : 0;
      const focus = glance * glance * (3 - 2 * glance);
      const yaw = player.yaw + focus * Math.PI * .87;
      const tilt = pitch + (-.10 - pitch) * focus;
      const sin = Math.sin(yaw);
      const cos = Math.cos(yaw);
      const clinicDistance = Math.hypot(clinic.x - player.x, clinic.z - player.z);
      const shoulder = clinicStages.has(targetStage.id) ? .74 * clamp(1 - clinicDistance / 8, 0, 1) : 0;
      const target = [player.x + (sin * .55 + cos * shoulder) * (1 - focus), player.y + 1.46,
        player.z + (-cos * .55 + sin * shoulder) * (1 - focus)];
      const direction = [sin * Math.cos(tilt), Math.sin(tilt), -cos * Math.cos(tilt)];
      const cameraDistance = cameraBack + (1.75 - cameraBack) * focus;
      let distance = cameraDistance;
      for (let step = .7; step <= cameraDistance; step += .25) {
        const x = target[0] - step * direction[0];
        const y = target[1] - step * direction[1];
        const z = target[2] - step * direction[2];
        if (collision.solidAt(x, z, .16, y)) {
          distance = Math.max(.55, step - .27);
          break;
        }
      }
      const eye = direction.map((axis, i) => target[i] - axis * distance);
      eye[1] = Math.max(eye[1], collision.floor(eye[0], eye[2], player.y) + .32);
      const follow = {target, eye, yaw, fov: 61};
      if (!landingCamera) return follow;
      const fraction = clamp((time - landingCamera.start) / .45, 0, 1);
      if (fraction >= 1) {
        landingCamera = null;
        return follow;
      }
      const mix = fraction * fraction * (3 - 2 * fraction);
      const {view, player: landing} = landingCamera.handoff;
      const offset = [player.x - landing.x, player.y - landing.y, player.z - landing.z];
      const blend = (first, last) => first * (1 - mix) + last * mix;
      const vector = (first, last) => first.map((value, i) => blend(value + offset[i], last[i]));
      const delta = Math.atan2(Math.sin(yaw - view.yaw), Math.cos(yaw - view.yaw));
      return {target: vector(view.target, target), eye: vector(view.eye, eye), yaw: view.yaw + delta * mix,
        fov: blend(view.fov, follow.fov), near: view.near, far: view.far};
    }

    function putMarker(view) {
      if (mode !== "play" || !targetPosition) {
        marker.hidden = true;
        return;
      }
      const {x, z} = targetPosition;
      const point = [x - view.eye[0], markerFloor + (targetStage.trigger.kind === "actor" ? 2.16 : 1.5) - view.eye[1], z - view.eye[2]];
      const direction = view.target.map((value, i) => value - view.eye[i]);
      const length = Math.hypot(...direction);
      const forward = direction.map(value => value / length);
      const sin = Math.sin(view.yaw);
      const cos = Math.cos(view.yaw);
      const right = [cos, 0, sin];
      const up = [-forward[1] * sin, forward[2] * -cos + forward[0] * sin, forward[1] * cos];
      const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
      const depth = dot(point, forward);
      marker.hidden = true;
      if (depth < .45 || depth > 75) return;
      const focal = canvas.clientHeight / (2 * Math.tan(view.fov * Math.PI / 360));
      const screenX = canvas.clientWidth / 2 + focal * dot(point, right) / depth;
      const screenY = canvas.clientHeight / 2 - focal * dot(point, up) / depth;
      if (screenX < 48 || screenX > canvas.clientWidth - 48 || screenY < 45
          || screenY > canvas.clientHeight - 45) return;
      marker.style.left = `${Math.round(screenX)}px`;
      marker.style.top = `${Math.round(screenY)}px`;
      marker.hidden = false;
    }

    function playingFrame(fixedView, dt = 0) {
      refreshTarget();
      const target = targetPosition;
      const view = fixedView ?? camera();
      const actors = [];
      if (targetStage.trigger?.kind === "actor") {
        actors.push({id: targetStage.chase ? "mark" : targetStage.id, appearance: targetStage.trigger.appearance,
          x: target.x, y: markerFloor, z: target.z, speed: target.speed,
          yaw: target.speed > .05 ? target.yaw : Math.atan2(player.x - target.x, target.z - player.z)});
      }
      const resting = targetStage.collected < 3;
      const atClinic = (resting || targetStage.id === "grisha_call") &&
        Math.hypot(clinic.x - view.eye[0], clinic.z - view.eye[2]) < 45;
      if (atClinic) {
        const artem = data.cast.artem;
        actors.push({id: "artem", appearance: artem.appearance, resting, ...(resting ? artem.asleep : artem.awake)});
      }
      grishaFollower = targetStage.grishaCompanion && story.clip() !== "grisha_balcony"
        ? cutsceneWorld.followGrisha(grishaFollower, player, grounded ? dt : 0)
        : null;
      if (grishaFollower) actors.push(grishaFollower);
      const mark = cutsceneWorld.markForStage(targetStage.id, player, actors, targetStage.grishaCompanion);
      if (mark) actors.push(mark);
      renderer.draw(view, {time, hour: worldHour(), player, actors, pocketSeryoga: targetStage.pocketSeryoga === true,
        clinic: atClinic ? [clinic.x, clinicFloor, clinic.z] : null});
      putMarker(view);
      rendered = true;
    }

    function resizeCanvas() {
      const width = Math.max(1, canvas.clientWidth);
      const height = Math.max(1, canvas.clientHeight);
      const cap = Math.sqrt((1920 * 1080) / (width * height));
      const scale = Math.min(window.devicePixelRatio || 1, 1.5, cap);
      canvas.width = Math.max(1, Math.round(width * scale));
      canvas.height = Math.max(1, Math.round(height * scale));
      rendered = false;
    }

    function frame(now) {
      const elapsed = lastFrame === undefined ? 0 : Math.max(0, (now - lastFrame) / 1000);
      const dt = Math.min(.25, elapsed);
      lastFrame = now;
      if (mode === "scene") {
        const paused = story.scenePaused();
        const sceneElapsed = document.hidden ? 0 : elapsed;
        if (!paused) time += sceneElapsed;
        const finished = story.advanceScene(sceneElapsed * sceneRate);
        if (!finished) syncSceneAudio();
        if (!paused || !rendered) drawScene();
        if (finished) finishScene();
        else if (time - lastSave > 2) {
          lastSave = time;
          save();
        }
      } else if (mode === "play") {
        time += dt;
        if (activeScene?.shot.gameplay) {
          if (story.advanceScene(document.hidden ? 0 : elapsed)) {
            story.finish(activeScene.shot.id);
            activeScene = null;
            sceneAudio.stop();
            subtitle.textContent = "";
            if (story.clip()) openScene();
            save();
          } else syncSceneAudio();
        }
        // Keep collision and gravity steps short even when rendering misses a frame.
        const steps = Math.max(1, Math.ceil(dt / .05));
        for (let step = 0; step < steps; step++) {
          move(dt / steps);
          story.updateChase(dt / steps, player, grounded, collision);
        }
        advance(true);
        if (mode === "play") {
          if (time - hudTime >= .1) {
            updateHud();
            hudTime = time;
          }
          playingFrame(undefined, dt);
          if (time - lastSave > 2) {
            lastSave = time;
            save();
          }
        }
      } else if (!rendered) {
        playingFrame();
      }
      requestAnimationFrame(frame);
    }

    for (const stage of data.stages) {
      if (!stage.trigger && !stage.completion) continue;
      const control = document.createElement("button");
      control.textContent = stage.id === "party_director" || stage.id === "party_fired"
        ? stage.objective + (stage.id === "party_director" ? " · директор" : " · новая глава")
        : stage.objective;
      control.dataset.stage = stage.code;
      control.addEventListener("click", () => chooseStage(stage.code));
      byId(keyScenes.has(stage.id) ? "stage-list" : "other-stages").append(control);
    }

    resume.addEventListener("click", () => {
      story.start();
      playCurrent();
    });
    choose.addEventListener("click", showCheckpoints);
    byId("checkpoints").addEventListener("click", showCheckpoints);
    byId("end-trial").addEventListener("click", endTrial);
    byId("close-stages").addEventListener("click", () => {
      checkpoints.close();
      showPause();
    });
    byId("restart").addEventListener("click", () => {
      story.reset();
      Object.assign(player, data.spawn, {speed: 0});
      grounded = true;
      verticalSpeed = 0;
      time = 0;
      hourAtStart = 15;
      landingCamera = null;
      lastSave = 0;
      hudTime = 0;
      lines = [];
      notice = null;
      lineEnds = 0;
      story.start();
      save();
      playCurrent();
    });
    byId("jump").addEventListener("click", () => {
      if (savedRun) story.setDirector(checkpoints.querySelector('input[name="ending"]:checked').value === "director");
      jumpToTarget();
      playCurrent();
    });
    checkpoints.addEventListener("cancel", event => {
      event.preventDefault();
      checkpoints.close();
      showPause();
    });
    pause.addEventListener("cancel", event => {
      event.preventDefault();
      playCurrent();
    });
    byId("read-note").addEventListener("click", readNote);
    note.addEventListener("cancel", event => {
      event.preventDefault();
      readNote();
    });
    interact.addEventListener("click", () => advance());
    byId("skip").addEventListener("click", finishScene);
    scenePlay.addEventListener("click", toggleScenePause);
    sceneSpeed.addEventListener("click", () => {
      sceneRate = sceneRate === 1 ? 2 : 1;
      sceneSpeed.setAttribute("aria-pressed", String(sceneRate === 2));
      syncSceneAudio(true);
    });

    document.addEventListener("keydown", event => {
      if (event.altKey || event.ctrlKey || event.metaKey) return;
      if (mode === "scene") {
        if (event.code === "Space" || event.code === "Escape") {
          event.preventDefault();
          if (!event.repeat) {
            if (event.code === "Space") toggleScenePause();
            else finishScene();
          }
        } else if (!event.repeat) sceneAudio.onInput();
        return;
      }
      if (event.code === "F2") {
        event.preventDefault();
        if (!event.repeat) showCheckpoints();
        return;
      }
      if (mode !== "play") return;
      if (activeScene?.shot.gameplay && !event.repeat) sceneAudio.onInput();
      if (movement.has(event.code) || ["Escape", "KeyE", "KeyG"].includes(event.code)) event.preventDefault();
      if (movement.has(event.code)) keys.add(event.code);
      if (event.repeat) return;
      if (event.code === "Space" && grounded) {
        followAfterLanding();
        grounded = false;
        verticalSpeed = 4.5;
      }
      if (event.code === "KeyE") advance();
      if (event.code === "KeyG" && jumpToTarget()) updateHud();
      if (event.code === "Escape") showPause();
    });
    document.addEventListener("keyup", event => keys.delete(event.code));
    document.addEventListener("pointerdown", () => {
      if (mode === "scene" || activeScene?.shot.gameplay) sceneAudio.onInput();
    });
    document.addEventListener("pointerlockchange", () => {
      const locked = document.pointerLockElement === canvas;
      if (wasLocked && !locked && mode === "play") showPause();
      wasLocked = locked;
    });
    canvas.addEventListener("pointerdown", () => {
      if (mode !== "play") return;
      dragging = true;
      lockPointer();
    });
    window.addEventListener("pointerup", () => { dragging = false; });
    document.addEventListener("mousemove", event => {
      if (mode !== "play" || (document.pointerLockElement !== canvas && !dragging)) return;
      if (event.movementX || event.movementY) followAfterLanding();
      if (notice?.pocket && (event.movementX || event.movementY)) notice.pocket = false;
      player.yaw += event.movementX * .0027;
      pitch = clamp(pitch - event.movementY * .0027, -.95, .82);
    });
    canvas.addEventListener("wheel", event => {
      if (mode !== "play") return;
      event.preventDefault();
      if (event.deltaY) followAfterLanding();
      cameraBack = clamp(cameraBack + Math.sign(event.deltaY) * .5, 1.4, 7);
    }, {passive: false});
    window.addEventListener("blur", releaseKeys);
    window.addEventListener("resize", resizeCanvas);
    window.addEventListener("pagehide", () => {
      if (mode === "scene" || activeScene?.shot.gameplay) sceneAudio.update(story.sceneTime(), activeScene?.shot.gameplay ? 1 : sceneRate, false);
      save();
    });
    document.addEventListener("visibilitychange", () => {
      lastFrame = undefined;
      syncSceneAudio();
      if (!document.hidden) return;
      releaseKeys();
      save();
    });

    restorePosition(saved?.position);
    refreshTarget();
    resizeCanvas();
    playingFrame();
    status.textContent = saved?.story ? "Продолжи с сохранённого этапа." : "Пешая история по району Плазы.";
    resume.textContent = saved?.story ? "Продолжить" : "Играть";
    resume.disabled = false;
    choose.disabled = false;
    requestAnimationFrame(frame);
  } catch (error) {
    console.error(error);
    status.textContent = "Район не загрузился. Распакуй всю папку и открой index.html в Chrome или Edge с включённым WebGL.";
  }
})();
