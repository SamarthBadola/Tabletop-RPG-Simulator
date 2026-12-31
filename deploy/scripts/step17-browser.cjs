const { strict: assert } = require("node:assert");
const { spawn } = require("node:child_process");
const { randomBytes } = require("node:crypto");
const { mkdtemp, readFile, rm } = require("node:fs/promises");
const { tmpdir } = require("node:os");
const { join } = require("node:path");
const { setTimeout: delay } = require("node:timers/promises");

const base = new URL(process.argv[2] ?? "http://127.0.0.1:8080");
if (!["127.0.0.1", "localhost"].includes(base.hostname)) {
  throw new Error("Run this test against a fresh local stack with the live player view enabled.");
}

async function until(label, fn) {
  const deadline = Date.now() + 12000;
  while (Date.now() < deadline) {
    const result = await fn();
    if (result) return result;
    await delay(100);
  }
  throw new Error("Timed out waiting for " + label);
}

async function test(browser) {
  const debugPort = await until("Edge DevTools port", async () => {
    try {
      return (await readFile(join(browser.profile, "DevToolsActivePort"), "utf8")).split("\n")[0];
    } catch (error) {
      if (error.code !== "ENOENT") throw error;
      return null;
    }
  });
  const target = await (await fetch("http://127.0.0.1:" + debugPort + "/json/new?about:blank", {
    method: "PUT",
  })).json();
  const socket = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => {
    socket.addEventListener("open", resolve, { once: true });
    socket.addEventListener("error", reject, { once: true });
  });
  const pending = new Map();
  let count = 0;
  socket.addEventListener("message", ({ data }) => {
    const message = JSON.parse(data);
    if (!message.id) return;
    const { resolve, reject, timeout } = pending.get(message.id) ?? {};
    if (!resolve) return;
    clearTimeout(timeout);
    pending.delete(message.id);
    if (message.error) reject(new Error(message.error.message));
    else resolve(message.result);
  });
  function cdp(method, params = {}) {
    const id = ++count;
    return new Promise((resolve, reject) => {
      const timeout = setTimeout(() => {
        pending.delete(id);
        reject(new Error("Browser did not finish " + method));
      }, 15000);
      pending.set(id, { resolve, reject, timeout });
      socket.send(JSON.stringify({ id, method, params }));
    });
  }
  async function evaluate(expression) {
    const result = await cdp("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
    if (result.exceptionDetails) throw new Error(result.result.description);
    return result.result.value;
  }
  async function navigate(path) {
    const navigation = await cdp("Page.navigate", { url: new URL(path, base).href });
    assert.equal(navigation.errorText, undefined, path);
    await until(path, () => evaluate("document.readyState === 'complete' && location.pathname === " + JSON.stringify(path)));
  }
  async function key(name, code) {
    for (const type of ["keyDown", "keyUp"]) {
      const text = type === "keyDown" && name === "Enter" ? "\r" : undefined;
      await cdp("Input.dispatchKeyEvent", {
        type, key: name, code: name, windowsVirtualKeyCode: code, text, unmodifiedText: text,
      });
    }
  }
  const suffix = randomBytes(4).toString("hex");
  const existing = Boolean(process.env.RPG_BROWSER_DM);
  const auth = {
    username: process.env.RPG_BROWSER_DM ?? ("browser-" + suffix),
    displayName: "Browser DM",
    password: process.env.RPG_BROWSER_PASSWORD ?? ("Browser-Test-" + randomBytes(16).toString("hex")),
  };

  try {
    await cdp("Page.enable");
    await cdp("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
    await cdp("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "reduce" }] });
    // Count plays using the browser's real authenticated audio request. Fade timing is checked in sound.test.cjs.
    await cdp("Page.addScriptToEvaluateOnNewDocument", { runImmediately: true, source: "(" + function () {
      window.testPlays = [];
      window.Audio = class {
        constructor(url) { this.url = url; }
        play() {
          return fetch(this.url, { headers: { Range: "bytes=0-3" } })
            .then(response => window.testPlays.push([this.url, response.status]));
        }
        pause() {}
        removeAttribute() {}
        load() {}
      };
    } + ")()" });

    await navigate(existing ? "/login" : "/register");
    const fixture = await evaluate("(" + async function (registration, existing) {
      const parse = markup => new DOMParser().parseFromString(markup, "text/html");
      async function submit(formPath, route, fields, file) {
        const page = parse(await (await fetch(formPath)).text());
        const form = [...page.forms].find(form => new URL(form.getAttribute("action"), location.origin).pathname === route);
        if (!form) throw new Error("Form not found: " + route);
        const body = new FormData();
        for (const input of form.querySelectorAll("input[type=hidden][name]")) body.set(input.name, input.value);
        for (const [name, value] of Object.entries(fields)) body.set(name, value);
        if (file) body.set("file", file, "test.mp3");
        const response = await fetch(route, { method: "POST", body: file ? body : new URLSearchParams(body) });
        if (!response.ok) throw new Error(route + " returned " + response.status);
        return response;
      }
      const signIn = existing ? "/login" : "/register";
      await submit(signIn, signIn, registration);
      const setup = new URL((await submit("/campaigns", "/campaigns", { name: "Browser table" })).url).pathname;
      const campaign = setup.replace(/\/setup$/, "");
      await submit(setup, setup, { step: 1, skip: "true" });
      await submit(campaign, campaign + "/sessions", {});
      const players = campaign + "/players";
      const issue = await submit(players, campaign + "/invites", {});
      const invite = parse(await issue.text()).querySelector("#new-invite-code")?.textContent.trim();
      const sounds = campaign + "/sounds";
      const frame = new Uint8Array(417);
      frame.set([255, 251, 144]);
      await submit(sounds, sounds, { name: "Browser audio fixture", kind: "music" },
        new Blob([frame], { type: "audio/mpeg" }));
      const library = parse(await (await fetch(sounds)).text());
      const trackUrl = library.querySelector("[data-preview-sound]").dataset.previewSound;
      const scenes = campaign + "/scenes";
      const sceneList = parse(await (await submit(scenes, scenes, {
        name: "Browser location", light: "BRIGHT", soundId: trackUrl.split("/").pop(),
      })).text());
      const activation = [...sceneList.forms].find(form => form.getAttribute("action").endsWith("/activations"));
      await submit(scenes, new URL(activation.getAttribute("action"), location.origin).pathname, {});
      return { campaign, sounds, trackUrl, invite };
    } + ")(" + JSON.stringify(auth) + "," + existing + ")");
    assert.ok(fixture.invite, "A player invite was issued");

    for (const theme of ["light", "dark"]) {
      await evaluate("localStorage.setItem('theme', " + JSON.stringify(theme) + ")");
      await navigate(fixture.sounds);
      assert.equal(await evaluate("document.documentElement.dataset.theme"), theme);
      assert.equal(await evaluate("document.documentElement.scrollWidth"), 390);
      assert.equal(await evaluate("document.querySelector('[data-playing]').getAttribute('aria-live')"), "polite");
      assert.equal(await evaluate("matchMedia('(prefers-reduced-motion: reduce)').matches"), true);
      assert.deepEqual(await evaluate("window.testPlays"), [], "page loaded the instrumented Audio constructor");
      assert.equal(await evaluate("document.querySelector('[data-pause]').disabled"), true);
      await evaluate("document.querySelector('[data-enable]').focus()");
      await key("Enter", 13);
      assert.equal(await evaluate("document.querySelector('[data-enable]').disabled"), true);
      assert.equal(await evaluate("document.querySelector('#sound-state').dataset.trackUrl"), fixture.trackUrl);
      await until("audio request after Enable sound", () => evaluate("testPlays.length === 1"));
      assert.deepEqual(await evaluate("testPlays"), [[fixture.trackUrl, 206]]);
      assert.equal(await evaluate("document.querySelector('[data-playing]').textContent"), "Browser audio fixture");
      await key("Tab", 9);
      assert.equal(await evaluate("document.activeElement.matches('[data-pause]')"), true);
      await key("Enter", 13);
      assert.equal(await evaluate("document.querySelector('[data-pause]').textContent"), "Play");
    }

    await cdp("Network.clearBrowserCookies");
    await navigate("/register");
    const player = { ...auth, username: "player-" + suffix, displayName: "Browser player", inviteCode: fixture.invite };
    const registered = await evaluate("(" + async function (values) {
      const form = document.querySelector('form[action="/register"]');
      const body = new URLSearchParams(new FormData(form));
      for (const [name, value] of Object.entries(values)) body.set(name, value);
      const response = await fetch("/register", { method: "POST", body });
      return { status: response.status, path: new URL(response.url).pathname };
    } + ")(" + JSON.stringify(player) + ")");
    assert.equal(registered.status, 200);
    assert.notEqual(registered.path, "/register");
    await navigate(fixture.campaign + "/table");
    assert.equal(await evaluate("document.querySelector('h1').textContent"), "Table");
    assert.equal(await evaluate("document.querySelector('[data-sound-bar]')"), null);
    assert.deepEqual(await evaluate("window.testPlays"), []);
    assert.equal(await evaluate("fetch(" + JSON.stringify(fixture.trackUrl) + ").then(r => r.status)"), 403);
    console.log("Step 17 browser checks passed: DM opt-in, keyboard, live label, phone width, both themes, reduced motion, and player isolation.");
  } finally {
    socket.close();
  }
}

(async () => {
  const profile = await mkdtemp(join(tmpdir(), "step17-browser-"));
  const browser = spawn(process.env.RPG_BROWSER ?? "msedge", [
    "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--no-proxy-server",
    "--remote-debugging-port=0", "--user-data-dir=" + profile, "about:blank",
  ], { stdio: "ignore", windowsHide: true });
  const stopped = new Promise(resolve => {
    browser.once("exit", resolve);
    browser.once("error", resolve);
  });
  try {
    await test({ profile });
  } finally {
    browser.kill();
    await stopped;
    await rm(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 250 });
  }
})().catch(error => { console.error(error.message); process.exitCode = 1; });
