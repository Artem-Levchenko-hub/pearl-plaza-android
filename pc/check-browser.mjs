import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {createReadStream} from "node:fs";
import {mkdir, mkdtemp, readFile, rm, stat, writeFile} from "node:fs/promises";
import {createServer} from "node:http";
import {tmpdir} from "node:os";
import {extname, join, resolve, sep} from "node:path";

if (!process.argv[2]) throw new Error("Pass the portable bundle directory.");
const bundle = resolve(process.argv[2]);
const evidence = process.argv[3] && resolve(process.argv[3]);
const delay = ms => new Promise(done => setTimeout(done, ms));
const mime = {".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8", ".m4a": "audio/mp4"};

const host = createServer(async (request, response) => {
  const uri = new URL(request.url, "http://localhost");
  const file = resolve(bundle, "." + (uri.pathname === "/" ? "/index.html" : uri.pathname));
  try {
    if (!file.startsWith(bundle + sep)) throw new Error("outside bundle");
    const info = await stat(file);
    if (!info.isFile()) throw new Error("not a file");
    const contentType = mime[extname(file)] || "application/octet-stream";
    const range = contentType === "audio/mp4" && /^bytes=(\d+)-(\d*)$/.exec(request.headers.range ?? "");
    if (range) {
      const start = Number(range[1]);
      const end = range[2] ? Math.min(Number(range[2]), info.size - 1) : info.size - 1;
      if (start > end) {
        response.writeHead(416, {"Content-Range": `bytes */${info.size}`}).end();
        return;
      }
      response.writeHead(206, {"Content-Type": contentType, "Accept-Ranges": "bytes",
        "Content-Range": `bytes ${start}-${end}/${info.size}`, "Content-Length": end - start + 1});
      createReadStream(file, {start, end}).pipe(response);
      return;
    }
    response.writeHead(200, {"Content-Type": contentType, "Content-Length": info.size});
    createReadStream(file).pipe(response);
  } catch {
    response.writeHead(404).end();
  }
});
await new Promise(resolve => host.listen(0, "127.0.0.1", resolve));
const origin = `http://127.0.0.1:${host.address().port}`;
const profile = await mkdtemp(join(tmpdir(), "pearl-chromium-"));
const chrome = spawn(process.env.CHROMIUM ?? "chromium", [
  "--headless=new", "--no-sandbox", "--disable-dev-shm-usage",
  "--disable-background-networking", "--disable-component-update", "--disable-sync", "--no-first-run",
  "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost, EXCLUDE 127.0.0.1",
  "--use-angle=swiftshader", "--enable-unsafe-swiftshader", "--window-size=1100,680",
  "--remote-debugging-port=0", "--user-data-dir=" + profile, "about:blank",
], {stdio: ["ignore", "ignore", "ignore"]});
let socket;
const errors = [];
const external = new Set();
const videoRequests = new Set();
let id = 0;
const pending = new Map();
const closed = new Promise(done => chrome.on("close", done));

async function poll(test, label, timeout = 30000) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    const value = await test();
    if (value) return value;
    await delay(60);
  }
  throw new Error("Timed out: " + label);
}

function call(method, params = {}) {
  const request = {id: ++id, method, params};
  return new Promise((done, fail) => {
    pending.set(request.id, {done, fail});
    socket.send(JSON.stringify(request));
  });
}

async function page(expression) {
  const result = await call("Runtime.evaluate", {expression, returnByValue: true, userGesture: true});
  if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || expression);
  return result.result.value;
}

async function click(selector) {
  const [x, y] = await page(`(() => {
    const element = document.querySelector(${JSON.stringify(selector)});
    element.scrollIntoView({block:"nearest"});
    const rect = element.getBoundingClientRect();
    return [rect.x + rect.width / 2, rect.y + rect.height / 2];
  })()`);
  await call("Input.dispatchMouseEvent", {type: "mousePressed", x, y, button: "left", clickCount: 1});
  await call("Input.dispatchMouseEvent", {type: "mouseReleased", x, y, button: "left", clickCount: 1});
}

async function key(code, key = code) {
  await call("Input.dispatchKeyEvent", {type: "keyDown", code, key});
  await call("Input.dispatchKeyEvent", {type: "keyUp", code, key});
}

const waitForScene = id => poll(() => page(`
  !document.querySelector("#cutscene").hidden &&
  document.querySelector("#cutscene").dataset.scene === ${JSON.stringify(id)}
`), id);
const sceneTime = () => page('document.querySelector("#scene-progress").value');
const pauseSceneAt = (id, seconds) => poll(() => page(`(() => {
  const scene = document.querySelector("#cutscene");
  if (scene.hidden || scene.dataset.scene !== ${JSON.stringify(id)} ||
      document.querySelector("#scene-progress").value < ${seconds}) return false;
  const pause = document.querySelector("#scene-play");
  if (pause.getAttribute("aria-pressed") !== "true") pause.click();
  return true;
})()`), `${id} evidence frame`);
const objectiveReady = () => poll(() => page(`!document.querySelector("#interact").hidden &&
  !document.querySelector("#hud").hidden && document.querySelector("#interact span").textContent !== "Спросить Серёгу"`),
  "goal within reach");
const hudOpen = () => poll(() => page('!document.querySelector("#hud").hidden'), "game HUD");

async function screenshot(name) {
  if (!evidence) return;
  await mkdir(evidence, {recursive: true});
  const image = await call("Page.captureScreenshot", {format: "jpeg", quality: 88});
  await writeFile(join(evidence, name + ".jpg"), Buffer.from(image.data, "base64"));
}

try {
  const port = await poll(async () => {
    try {
      return (await readFile(join(profile, "DevToolsActivePort"), "utf8")).split("\n")[0];
    } catch {
      return null;
    }
  }, "Chromium debug port");
  const pages = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
  socket = new WebSocket(pages.find(page => page.type === "page").webSocketDebuggerUrl);
  socket.addEventListener("message", event => {
    const message = JSON.parse(event.data);
    if (message.id) {
      const request = pending.get(message.id);
      pending.delete(message.id);
      if (message.error) request.fail(new Error(message.error.message));
      else request.done(message.result);
    } else if (message.method === "Runtime.exceptionThrown") {
      errors.push(message.params.exceptionDetails.exception?.description);
    } else if (message.method === "Runtime.consoleAPICalled" && message.params.type === "error") {
      errors.push(message.params.args.map(arg => arg.description ?? arg.value).join(" "));
    } else if (message.method === "Network.requestWillBeSent") {
      const url = new URL(message.params.request.url);
      if (/\.mp4$/i.test(url.pathname)) videoRequests.add(url.pathname);
      if (url.origin !== origin && url.protocol !== "blob:" && url.protocol !== "data:") external.add(url.origin);
    }
  });
  await new Promise((done, fail) => {
    socket.addEventListener("open", done, {once: true});
    socket.addEventListener("error", fail, {once: true});
  });

  await call("Page.enable");
  await call("Runtime.enable");
  await call("Network.enable");
  await call("Page.addScriptToEvaluateOnNewDocument", {source: `
    Object.defineProperty(window, "PearlRenderer", {
      configurable: true,
      set(api) {
        const trace = {};
        window.grishaDrawTrace = trace;
        window.renderedSceneIds = [];
        let lastScene;
        Object.defineProperty(window, "PearlRenderer", {
          value: {async create(...args) {
            const renderer = await api.create(...args);
            const draw = renderer.draw;
            renderer.draw = (view, frame) => {
              draw(view, frame);
              if (frame.sceneId && frame.sceneId !== lastScene) window.renderedSceneIds.push(frame.sceneId);
              lastScene = frame.sceneId;
              const actor = frame.actors.find(person => person.id === "grisha");
              if (!actor) return;
              const {x, y, z, yaw} = frame.player;
              const rendered = {view, actor, player: {x, y, z, yaw}, hour: frame.hour,
                sceneOpen: !document.querySelector("#cutscene").hidden,
                markPresent: frame.actors.some(person => person.id === "mark" && !person.hidden)};
              if (frame.sceneId) {
                if (frame.sceneId === "grisha_balcony") {
                  trace.during = rendered;
                  if (!trace.flight && rendered.markPresent && !actor.hidden &&
                      actor.y > 2 && Math.abs(actor.earAngle) > .15) {
                    trace.flight = rendered;
                    const pause = document.querySelector("#scene-play");
                    if (pause.getAttribute("aria-pressed") !== "true") pause.click();
                  }
                }
                return;
              }
              trace.first ??= rendered;
              trace.last = rendered;
            };
            return renderer;
          }},
        });
      },
    });
  `});
  const navigation = await call("Page.navigate", {url: origin});
  assert(!navigation.errorText, navigation.errorText);
  await poll(async () => {
    if (errors.length) throw new Error(errors.join("\n"));
    return page('document.querySelector("#resume") && !document.querySelector("#resume").disabled');
  }, "WebGL and story initialization", 65000);
  assert(await page('document.querySelector("#world").width >= 1024'), "game canvas uses desktop resolution");
  assert(await page('window.PearlAssets.npc.ranges.artem[0] > 80000'), "Artem mesh loaded");
  assert(await page('window.PearlAssets.files["clinic-bench.bin"].size > 0'), "original clinic bench loaded");
  await click("#resume");
  await waitForScene("arrival");
  await poll(async () => (await sceneTime()) > .25, "opening advances on the map");
  await key("Space", " ");
  const pausedAt = await sceneTime();
  await delay(400);
  assert.equal(await sceneTime(), pausedAt);
  await call("Page.reload");
  await poll(() => page('document.querySelector("#resume")?.textContent === "Продолжить"'), "restored opening");
  await click("#resume");
  await waitForScene("arrival");
  assert.equal(await sceneTime(), pausedAt);
  assert.equal(await page('document.querySelector("#scene-play").getAttribute("aria-pressed")'), "true");
  await key("Space", " ");
  await click("#scene-speed");
  assert.equal(await page('document.querySelector("#scene-speed").getAttribute("aria-pressed")'), "true");
  await poll(async () => (await sceneTime()) > pausedAt, "continued scene");
  await key("Escape");
  await hudOpen();
  const distance = async () => Number((await page('document.querySelector("#distance").textContent')).match(/\d+/)[0]);
  const before = await distance();
  await call("Input.dispatchKeyEvent", {type: "keyDown", code: "KeyW", key: "ц"});
  try {
    await poll(async () => (await distance()) < before, "physical W moved with a Cyrillic key label");
  } finally {
    await call("Input.dispatchKeyEvent", {type: "keyUp", code: "KeyW", key: "ц"});
  }
  await key("KeyG", "п");
  await objectiveReady();
  await screenshot("pc-vlad");
  await key("KeyE", "у");
  await waitForScene("vlad_dance");
  await click("#skip");
  await hudOpen();

  const stages = await page("window.PearlStory.stages");
  const normalStage = await page('JSON.parse(localStorage.getItem("pearl-plaza-pc-story")).story.stage');
  const clinicStage = stages.find(stage => stage.id === "artem_wake");
  await click("#checkpoints");
  await poll(() => page('document.querySelector("#stages").open'), "visible checkpoint button");
  assert(await page(`Boolean(document.querySelector('#stage-list [data-stage="${clinicStage.code}"]'))`));
  await click(`#stage-list [data-stage="${clinicStage.code}"]`);
  await objectiveReady();
  assert(await page('document.querySelector("#progress").textContent.startsWith("Тест")'));
  await key("F2");
  await click("#end-trial");
  await hudOpen();
  assert.equal(await page('document.querySelector("#objective").textContent'),
    stages.find(stage => stage.code === normalStage).objective);

  const seryoga = stages.find(stage => stage.id === "seryoga");
  const pocketRoute = stages.find(stage => stage.id === "pocket_route");
  const reveal = await page('window.PearlStory.clips.find(clip => clip.id === "seryoga_ashtray")');
  await key("F2");
  await poll(() => page('document.querySelector("#stages").open'), "Seryoga checkpoint");
  await click(`[data-stage="${seryoga.code}"]`);
  await objectiveReady();
  await key("KeyE", "у");
  await waitForScene(reveal.id);
  assert.equal(reveal.audio, "story-audio/seryoga_ashtray.m4a");
  await poll(() => page(`(() => {
    const audio = document.querySelector("#story-audio");
    return !audio.paused && audio.currentTime > .25 &&
      Math.abs(audio.currentTime - document.querySelector("#scene-progress").value) < .30;
  })()`), "Seryoga's packaged audio plays with the scene clock");
  await key("Space", " ");
  assert(await page('document.querySelector("#story-audio").paused'));
  await key("Space", " ");
  await poll(() => page(`${JSON.stringify(reveal.cues.map(cue => cue.caption))}.includes(document.querySelector("#scene-caption").textContent)`),
    "Seryoga reveal shows the live captions");
  if (evidence) {
    await pauseSceneAt(reveal.id, 12);
    await screenshot("pc-seryoga-thimble");
  }
  await click("#skip");
  await hudOpen();
  assert(await page('!document.querySelector("#story-audio").hasAttribute("src")'), "skip stops the outgoing track");
  assert.equal(await page('document.querySelector("#objective").textContent'), pocketRoute.objective);
  await poll(() => page(`!document.querySelector("#interact").hidden &&
    document.querySelector("#interact span").textContent === "Спросить Серёгу"`), "pocket navigator action");
  await key("KeyE", "у");
  await poll(() => page(`document.querySelector("#subtitle").textContent.startsWith(${JSON.stringify("Серёга: «" + pocketRoute.marker + "»")})`),
    "Seryoga gives a hint without advancing the goal");
  assert.equal(await page('document.querySelector("#objective").textContent'),
    pocketRoute.objective);
  await key("F2");
  await click("#end-trial");
  await hudOpen();

  const taming = stages.find(stage => stage.id === "mark_tame");
  await key("F2");
  await poll(() => page('document.querySelector("#stages").open'), "Mark taming checkpoint");
  await click(`[data-stage="${taming.code}"]`);
  await waitForScene("mark_bond");
  await click("#skip");
  await poll(() => page('document.querySelector("#note").open'), "Seryoga's note opens after the handoff");
  assert.equal(await page('document.querySelector("#note-text").textContent'),
    "Денис, без вопросов, подойди к КБ, нужна твоя помощь. быстро.");
  await click("#read-note");
  await hudOpen();
  assert.equal(await page('document.querySelector("#objective").textContent'),
    stages.find(stage => stage.id === "seryoga").objective);
  await key("F2");
  await click("#end-trial");
  await hudOpen();

  const balcony = stages.find(stage => stage.id === "grisha_balcony");
  await key("F2");
  await poll(() => page('document.querySelector("#stages").open'), "balcony checkpoint");
  await click(`#stage-list [data-stage="${balcony.code}"]`);
  await objectiveReady();
  assert(await page('document.querySelector("#cutscene").hidden'), "the balcony waits for the normal invitation action");
  const ordinarySave = await page('localStorage.getItem("pearl-plaza-pc-story")');
  await key("KeyE", "у");
  await waitForScene("grisha_balcony");
  await poll(() => page("Boolean(window.grishaDrawTrace.flight)"),
    "Grisha flaps his ears on the later descent while Mark waits beside Denis");
  assert.equal(await page('window.grishaDrawTrace.first === undefined'), true, "the playable landing has yet to occur");
  await click("#skip");
  await hudOpen();
  const handoff = await page("window.PearlStory.sceneHandoffs.grisha_balcony");
  const first = await page("window.grishaDrawTrace.first");
  assert(first.sceneOpen, "the first playable frame is drawn before the cutscene overlay closes");
  assert.deepEqual(first.view, handoff.view);
  assert.deepEqual(first.player, handoff.player);
  assert.deepEqual(first.actor, handoff.actors.find(actor => actor.id === "grisha"));
  assert.equal(first.hour, handoff.hour);
  assert.equal(await page('document.querySelector("#objective").textContent'),
    stages.find(stage => stage.code === handoff.stage).objective);
  const resting = await poll(() => page("window.grishaDrawTrace.last?.sceneOpen === false && window.grishaDrawTrace.last"),
    "the matched camera stays in place while Denis stands");
  assert.deepEqual(resting.view, handoff.view);
  await screenshot("pc-grisha-landing");
  await call("Input.dispatchKeyEvent", {type: "keyDown", code: "KeyW", key: "ц"});
  try {
    await poll(() => page(`Math.abs(window.grishaDrawTrace.last.player.x - ${handoff.player.x}) > .05`),
      "Denis can move immediately after the scene");
  } finally {
    await call("Input.dispatchKeyEvent", {type: "keyUp", code: "KeyW", key: "ц"});
  }
  await poll(() => page("window.grishaDrawTrace.last?.view.fov === 61 && !window.grishaDrawTrace.last.sceneOpen"),
    "follow camera resumed after the matched frame");
  assert.equal(await page('localStorage.getItem("pearl-plaza-pc-story")'), ordinarySave);
  await key("F2");
  await click("#end-trial");
  await hudOpen();
  assert.equal(await page('document.querySelector("#objective").textContent'),
    stages.find(stage => stage.code === normalStage).objective);

  for (const [id, ending] of [["artem_wake"], ["canal_snake"], ["canal_bucket"],
    ["denis_home", "director"], ["denis_home", "fired"]]) {
    await key("F2");
    await poll(() => page('document.querySelector("#stages").open'), "checkpoint dialog");
    if (ending) await click(`input[value="${ending}"]`);
    const stage = stages.find(stage => stage.id === id);
    const firstScene = await page("window.renderedSceneIds.length");
    await click(`[data-stage="${stage.code}"]`);
    const edge = stage.edges.find(choice => choice.when === "always" || choice.when === ending);
    if (id === "canal_snake") {
      assert(stage.trigger.autoApproach);
      await waitForScene(edge.clips[0]);
      await screenshot("pc-canal");
    } else {
      await objectiveReady();
      if (id === "artem_wake") await screenshot("pc-artem");
      await key("KeyE", "у");
    }
    if (ending) assert(edge.clips.includes(`ending_${ending}`) && edge.clips.includes("epilogue"));
    for (const clip of edge.clips) {
      await poll(() => page(`window.renderedSceneIds.slice(${firstScene}).includes(${JSON.stringify(clip)})`),
        `rendered ${clip}`);
      if (clip === "artem_wakes") {
        assert(await page('window.PearlStory.clips.find(clip => clip.id === "artem_wakes").duration > 10'),
          "extended Artem scene loaded");
      }
      await page(`(() => {
        const scene = document.querySelector("#cutscene");
        if (!scene.hidden && scene.dataset.scene === ${JSON.stringify(clip)})
          document.querySelector("#skip").click();
      })()`);
    }
    assert.deepEqual(await page(`window.renderedSceneIds.slice(${firstScene})`), edge.clips);
    await hudOpen();
  }

  assert.equal(await page('document.querySelector("#objective").textContent'), "День рождения завершён");
  assert.equal(await page('JSON.parse(localStorage.getItem("pearl-plaza-pc-story")).story.stage'), normalStage);
  await call("Page.reload");
  await poll(() => page('document.querySelector("#resume")?.textContent === "Продолжить"'), "saved story");
  assert.deepEqual(errors, []);
  assert.deepEqual([...external], []);
  assert.deepEqual([...videoRequests], []);
  assert.equal(await page('document.querySelector("video") !== null'), false);
  console.log("Chromium 3D, saved cutscene pause, skip, pocket navigator, Grisha handoff and both epilogues passed.");
} finally {
  if (errors.length) console.error(errors);
  socket?.close();
  chrome.kill();
  host.close();
  await closed;
  await rm(profile, {recursive: true, force: true, maxRetries: 4, retryDelay: 120});
}
