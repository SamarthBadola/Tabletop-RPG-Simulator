
import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { readFile, mkdtemp, realpath, rm } from "node:fs/promises";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { promisify } from "node:util";

const browser = process.argv[2];
if (!browser) throw new Error("Specify a Chromium browser executable");
const assets = "app/src/main/resources/static-demo/immersion/";
const page = `<!doctype html><html lang="en"><head>
<link rel="stylesheet" href="/immersion.css"><script defer src="/effects.js"></script>
<script defer src="/verify.js"></script></head><body>
<main data-effects-enabled="true">
<div data-effect-anchor="arya"><button id="command">Next command</button></div>
<div data-effect-anchor="goblin"></div><div data-effect-anchor="paladin"></div>
<ul data-effect-log></ul></main><output id="result">pending</output></body></html>`;
const verify = `
(async () => {
    const root = document.querySelector("main");
    const log = document.querySelector("ul");
    const effect = kind => document.querySelector(".combat-effect[data-effect-kind=" + kind + "]");
    const check = (ok, reason) => { if (!ok) throw new Error(reason); };
    const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
    let violations = 0;
    document.addEventListener("securitypolicyviolation", () => violations++);
    let clicked = false;
    document.querySelector("button").addEventListener("click", () => clicked = true);
    const entry = (seq, kind, target, amount, critical) => {
        const li = document.createElement("li");
        Object.assign(li.dataset, {effectSequence: seq, effectKind: kind, effectTarget: target,
            effectCritical: critical});
        if (amount !== null) li.dataset.effectAmount = amount;
        return li;
    };
    try {
        log.append(entry(1, "damage", "arya", 6, true), entry(2, "heal", "paladin", 4, false),
            entry(3, "miss", "goblin", null, false));
        await wait(350);
        check(effect("damage")?.textContent.endsWith("6 Critical"), "Critical damage");
        check(effect("heal")?.textContent === "+4", "Healing");
        check(effect("miss")?.textContent === "Miss", "Miss");
        check(effect("damage").getAttribute("aria-hidden") === "true", "Screen reader suppression");
        check(getComputedStyle(effect("damage")).pointerEvents === "none", "Pointer interaction");
        document.querySelector("button").click();
        check(clicked, "Next command");
        const reduced = new URLSearchParams(location.search).has("reduced");
        check(matchMedia("(prefers-reduced-motion: reduce)").matches === reduced, "Motion browser mode");
        check(getComputedStyle(effect("damage")).animationName === (reduced ? "effect-fade" : "effect-rise"),
            "Motion animation");
        check(document.querySelector("[data-effect-anchor=arya]").classList.contains("combat-effect-hit"),
            "Damage flash class");
        if (reduced) check(getComputedStyle(document.querySelector("[data-effect-anchor=arya]")).animationName
            === "none", "No reduced-motion flash");
        check(!document.querySelector("[style]") && violations === 0, "Strict CSP");
        root.dataset.effectsEnabled = "false";
        log.append(entry(4, "heal", "paladin", 2, false));
        await wait(50);
        check(!document.querySelector(".combat-effect"), "Effects disabled");
        document.querySelector("output").textContent = "passed";
    } catch (error) {
        document.querySelector("output").textContent = "failed " + error.message;
    }
})();
`;
const files = {
  "/effects.js": ["text/javascript", await readFile(assets + "effects.js")],
  "/immersion.css": ["text/css", await readFile(assets + "immersion.css")],
  "/verify.js": ["text/javascript", verify],
  "/": ["text/html", page],
};
const server = createServer((request, response) => {
    const [type, body] = files[new URL(request.url, "http://localhost").pathname] ?? ["text/plain", ""];
    response.writeHead(200, {
        "Content-Type": type,
        "Content-Security-Policy": "default-src 'self'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'; object-src 'none'; style-src 'self'; script-src 'self'; img-src 'self' data:",
    });
    response.end(body);
});
await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
const parent = await realpath(tmpdir());
const profile = await mkdtemp(join(parent, "rpg-immersion-browser-"));
try {
    for (const reduced of [false, true]) {
        const { stdout } = await promisify(execFile)(browser, [
            "--headless=new", "--disable-gpu", "--no-first-run", "--dump-dom",
            "--virtual-time-budget=1500", "--user-data-dir=" + profile,
            ...(reduced ? ["--force-prefers-reduced-motion"] : []),
            "http://127.0.0.1:" + server.address().port + "/" + (reduced ? "?reduced" : ""),
        ], { windowsHide: true, timeout: 30000 });
        assert.match(stdout, /<output id="result">passed<\/output>/, stdout.match(/<output[^>]*>[^<]*/)?.[0]);
        console.log(reduced ? "Reduced-motion effects passed" : "Normal effects passed");
    }
} finally {
    server.close();
    if (dirname(await realpath(profile)) === parent) {
        await rm(profile, { recursive: true, force: true, maxRetries: 5 });
    }
}
