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

test("sound waits for a gesture, resumes music and plays each new effect once", async () => {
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
    DOMParser: class { parseFromString() { return {getElementById: () => reply}; } },
    fetch: async () => ({ok: true, text: async () => ""}),
    cancelAnimationFrame() {},
    requestAnimationFrame() { assert.fail("Reduced motion must avoid animation"); },
    matchMedia: () => ({matches: true}),
    performance: {now: () => 0}
  });

  await events.fire("state");
  assert.deepEqual(tracks, []);
  controls.get("[data-enable]").fire("click");
  assert.equal(tracks[0].url, "/scene");
  assert.equal(tracks[0].volume, 0.6);
  assert.equal(tracks[0].playCount, 1);

  reply = fragment(2, "/fight", 5);
  await events.fire("changed");
  assert.deepEqual(tracks.map(track => track.url), ["/scene", "/fight", "/effect"]);
  assert.equal(tracks[0].disposed, true);
  assert.equal(tracks[2].volume, 0.4);
  await events.fire("changed");
  assert.equal(tracks.length, 3);

  reply = fragment(3, "/scene", 6);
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
