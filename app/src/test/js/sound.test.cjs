const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { test } = require("node:test");
const { runInNewContext } = require("node:vm");
const path = require("node:path");

const script = readFileSync(path.join(__dirname, "../../main/resources/static-demo/media/sound.js"), "utf8");

function control(value = "") {
  return {
    value,
    listeners: new Map(),
    attributes: new Map(),
    nextElementSibling: {},
    addEventListener(name, listener) { this.listeners.set(name, listener); },
    setAttribute(name, value) { this.attributes.set(name, value); },
    fire(name) { return this.listeners.get(name)(); }
  };
}

function harness({ reducedMotion = true } = {}) {
  const controls = new Map([
    ["[data-enable]", control()], ["[data-pause]", control()], ["[data-mute]", control()],
    ["[data-music]", control("0.6")], ["[data-effects]", control("0.4")], ["[data-playing]", control()]
  ]);
  const tracks = [];
  const events = control();
  const page = control();
  const document = control();
  const bar = { dataset: {stateUrl: "/state", eventsUrl: "/events"}, querySelector: name => controls.get(name) };

  function fragment(revision, trackUrl, cue) {
    return {
      dataset: {revision, trackUrl, trackName: trackUrl},
      querySelectorAll: () => cue ? [{dataset: {effectSequence: cue, effectUrl: "/effect"}}] : [],
      replaceWith(next) { current = next; }
    };
  }

  let current = fragment(1, "/scene", 4);
  let reply = current;
  let request = async () => reply;
  let now = 0;
  let nextFrame = 0;
  const frames = new Map();
  const stream = { closed: false, close() { this.closed = true; } };
  Object.assign(events, stream);
  document.querySelector = () => bar;
  document.querySelectorAll = () => [...controls.values()];
  document.getElementById = () => current;
  runInNewContext(script, {
    document, window: page, AbortController,
    Audio: class {
      constructor(url) { this.url = url; this.playCount = 0; tracks.push(this); }
      play() { this.playCount++; return Promise.resolve(); }
      pause() { this.paused = true; }
      removeAttribute() { this.disposed = true; }
      load() {}
    },
    EventSource: class { constructor() { return events; } },
    DOMParser: class { parseFromString(state) { return {getElementById: () => state}; } },
    fetch: async () => {
      const state = await request();
      return {ok: true, text: async () => state};
    },
    cancelAnimationFrame(id) { frames.delete(id); },
    requestAnimationFrame(step) {
      assert.equal(reducedMotion, false, "Reduced motion must avoid animation");
      frames.set(++nextFrame, step);
      return nextFrame;
    },
    matchMedia: () => ({matches: reducedMotion}),
    performance: {now: () => now}
  });

  return {
    controls, events, page, tracks,
    current: () => current,
    setReply(next) { reply = next; },
    setRequest(next) { request = next; },
    frame(time) {
      now = time;
      const queued = [...frames.values()];
      frames.clear();
      queued.forEach(step => step(now));
    },
    fragment
  };
}

test("sound waits for a gesture, resumes music and plays each new effect once", async () => {
  const { controls, events, tracks, fragment, setReply } = harness();
  await events.fire("state");
  assert.deepEqual(tracks, []);
  controls.get("[data-enable]").fire("click");
  assert.equal(tracks[0].url, "/scene");
  assert.equal(tracks[0].volume, 0.6);
  assert.equal(tracks[0].playCount, 1);

  setReply(fragment(2, "/fight", 5));
  await events.fire("changed");
  assert.deepEqual(tracks.map(track => track.url), ["/scene", "/fight", "/effect"]);
  assert.equal(tracks[0].disposed, true);
  assert.equal(tracks[2].volume, 0.4);
  await events.fire("changed");
  assert.equal(tracks.length, 3);

  setReply(fragment(3, "/scene", 6));
  await events.fire("state");
  assert.equal(tracks[3].url, "/scene");
  assert.equal(tracks.length, 4);
  assert.equal(tracks[1].disposed, true);
  await events.fire("changed");
  assert.equal(tracks.length, 4);

  controls.get("[data-pause]").fire("click");
  assert.equal(tracks[3].paused, true);
  controls.get("[data-pause]").fire("click");
  assert.equal(tracks[3].playCount, 2);
  controls.get("[data-mute]").fire("click");
  assert.equal(tracks[3].muted, true);
});

test("music crossfades for three seconds, respects mute and pause, and cancels on departure", async () => {
  const { controls, events, page, tracks, fragment, setReply, frame } = harness({ reducedMotion: false });
  controls.get("[data-enable]").fire("click");
  frame(3000);
  assert.equal(tracks[0].volume, 0.6);

  setReply(fragment(2, "/fight"));
  await events.fire("changed");
  assert.equal(tracks[1].volume, 0);
  frame(4500);
  assert.equal(tracks[0].volume, 0.3);
  assert.equal(tracks[1].volume, 0.3);
  frame(5999);
  assert.equal(tracks[0].disposed, undefined);
  frame(6000);
  assert.equal(tracks[0].disposed, true);
  assert.equal(tracks[1].volume, 0.6);

  controls.get("[data-mute]").fire("click");
  controls.get("[data-pause]").fire("click");
  setReply(fragment(3, "/scene"));
  await events.fire("changed");
  assert.equal(tracks[1].disposed, true);
  assert.equal(tracks[2].muted, true);
  assert.equal(tracks[2].playCount, 0);
  assert.equal(controls.get("[data-playing]").textContent, "/scene");
  assert.equal(controls.get("[data-mute]").attributes.get("aria-pressed"), "true");
  controls.get("[data-pause]").fire("click");
  assert.equal(tracks[2].playCount, 1);

  setReply(fragment(4, "/"));
  await events.fire("changed");
  frame(7500);
  setReply(fragment(5, ""));
  await events.fire("changed");
  assert.equal(tracks[2].disposed, true);
  assert.equal(controls.get("[data-playing]").textContent, "Silence");
  page.fire("pagehide");
  assert.equal(events.closed, true);
  assert.equal(tracks[3].disposed, true);
  frame(12000);
  assert.equal(tracks.length, 4);
});

test("reconnect supersedes an older pending fetch even when the track revision is equal", async () => {
  const { controls, events, tracks, current, fragment, setRequest } = harness();
  controls.get("[data-enable]").fire("click");

  let finishOld;
  const old = new Promise(resolve => { finishOld = resolve; });
  setRequest(() => old);
  const stale = events.fire("changed");
  const fresh = fragment(1, "/scene", 5);
  setRequest(async () => fresh);
  await events.fire("state");
  finishOld(fragment(1, "/scene", 6));
  await stale;
  assert.equal(current(), fresh);
  assert.deepEqual(tracks.map(track => track.url), ["/scene"]);

  setRequest(async () => fragment(1, "/scene", 7));
  await events.fire("changed");
  assert.deepEqual(tracks.map(track => track.url), ["/scene", "/effect"]);
});
