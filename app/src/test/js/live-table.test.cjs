const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { test } = require("node:test");
const { runInNewContext } = require("node:vm");
const path = require("node:path");

const script = readFileSync(path.join(__dirname, "../../main/resources/static-demo/table.js"), "utf8");

test("reconnect reloads the table and an older response cannot restore an old decision", async () => {
  const requests = [];
  const connections = [];
  const pageEvents = new Map();
  const status = { textContent: "" };
  const dataset = { table: "/table", events: "/events" };
  let table = {
    dataset,
    html: "Initial",
    replaceWith(replacement) { table = replacement; }
  };

  class EventSource {
    static CLOSED = 2;
    handlers = new Map();
    addEventListener(name, handler) { this.handlers.set(name, handler); }
    constructor(url) {
      assert.equal(url, "/events");
      connections.push(this);
    }
    close() { this.readyState = EventSource.CLOSED; }
  }

  runInNewContext(script, {
    AbortController,
    DOMParser: class {
      parseFromString(html) {
        return {
          getElementById: () => ({
            dataset,
            html,
            replaceWith: table.replaceWith
          })
        };
      }
    },
    EventSource,
    document: {
      activeElement: null,
      querySelector: selector => selector === "#connection-status" ? status : table
    },
    window: {
      addEventListener: (name, handler) => pageEvents.set(name, handler)
    },
    fetch: (url, options) => {
      assert.equal(url, "/table");
      assert.equal(options.headers["HX-Request"], "true");
      return new Promise(resolve => requests.push({
        signal: options.signal,
        respond: html => resolve({ ok: true, text: async () => html })
      }));
    }
  });

  pageEvents.get("pageshow")();
  assert.equal(connections.length, 1);
  const first = connections[0].handlers.get("state")();
  const second = connections[0].handlers.get("changed")();
  assert.equal(requests[0].signal.aborted, true);
  requests[1].respond("New state");
  await second;
  requests[0].respond("Old decision");
  await first;
  assert.equal(table.html, "New state");

  pageEvents.get("pagehide")();
  assert.equal(connections[0].readyState, EventSource.CLOSED);
  pageEvents.get("pageshow")();
  assert.equal(connections.length, 2);
  const resumed = connections[1].handlers.get("state")();
  requests[2].respond("Restored decision");
  await resumed;
  assert.equal(table.html, "Restored decision");
});
