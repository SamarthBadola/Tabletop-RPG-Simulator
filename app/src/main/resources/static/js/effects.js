(() => {
  "use strict";

  // Decoration only: hidden from assistive technology (the log says the same), no focus, no pointer events.
  const root = document.querySelector("[data-effects-enabled]");
  if (!root) return;

  const selector = "[data-effect-log] [data-effect-sequence]";
  const sequences = () => Array.from(root.querySelectorAll(selector), entry => Number(entry.dataset.effectSequence));
  const lastSequence = () => Math.max(0, ...sequences());
  // A command reloads the page, so the last sequence drawn is kept per encounter. Only newer entries from the last two minutes play.
  const storeKey = root.dataset.effectsKey ? "effects:" + root.dataset.effectsKey : null;
  const stored = (() => {
    try {
      const value = storeKey ? JSON.parse(sessionStorage.getItem(storeKey)) : null;
      return value && Date.now() - value.at < 120000 ? value.sequence : null;
    } catch { return null; }
  })();
  const remember = sequence => {
    try { if (storeKey) sessionStorage.setItem(storeKey, JSON.stringify({ sequence, at: Date.now() })); } catch { /* storage is optional */ }
  };

  let seen = stored === null ? lastSequence() : stored;
  let generation = 0;
  const active = new Map();
  remember(Math.max(seen, lastSequence()));

  function remove(anchor, effect) {
    if (!effect || active.get(anchor) !== effect) return;
    active.delete(anchor);
    effect.remove();
    anchor.classList.remove("combat-effect-hit");
  }

  const targetsPlaying = () => new Set(Array.from(active.keys(), anchor => anchor.dataset.effectAnchor)).size;

  function draw(entry) {
    if (root.dataset.effectsEnabled !== "true") return;
    const { effectTarget, effectKind, effectAmount, effectCritical } = entry.dataset;
    const anchors = root.querySelectorAll(`[data-effect-anchor="${CSS.escape(effectTarget)}"]`);
    if (anchors.length === 0) return;
    // At most five targets show an effect at once. The rest are in the log only.
    const replacing = Array.from(anchors).some(anchor => active.has(anchor));
    if (!replacing && targetsPlaying() >= 5) return;
    for (const anchor of anchors) {
      remove(anchor, active.get(anchor));
      const effect = document.createElement("span");
      effect.className = "combat-effect";
      effect.dataset.effectKind = effectKind;
      effect.setAttribute("aria-hidden", "true");
      if (effectCritical === "true") {
        const critical = document.createElement("span");
        critical.className = "combat-effect__critical";
        critical.textContent = "Critical";
        effect.append(critical);
      }
      const text = document.createElement("span");
      text.textContent = effectKind === "miss" ? "Miss" : (effectKind === "heal" ? "+" : "−") + effectAmount;
      effect.append(text);
      active.set(anchor, effect);
      if (effectKind === "damage") anchor.classList.add("combat-effect-hit");
      anchor.append(effect);
      setTimeout(() => remove(anchor, effect), 1100);
    }
  }

  function play(entries) {
    const batch = ++generation;
    entries.slice(0, 5).forEach((entry, index) =>
      setTimeout(() => { if (batch === generation) draw(entry); }, 120 + index * 100));
  }

  const fresh = () => Array.from(root.querySelectorAll(selector))
    .filter(entry => Number(entry.dataset.effectSequence) > seen && entry.dataset.effectKind)
    .sort((a, b) => Number(a.dataset.effectSequence) - Number(b.dataset.effectSequence));

  if (stored !== null && root.dataset.effectsEnabled === "true") {
    const entries = fresh();
    seen = Math.max(seen, lastSequence());
    if (entries.length > 0) play(entries);
  } else {
    seen = Math.max(seen, lastSequence());
  }

  const observer = new MutationObserver(() => {
    const next = lastSequence();
    if (root.hasAttribute("data-skip-live-effects")) {
      root.removeAttribute("data-skip-live-effects");
      generation++;
      seen = Math.max(seen, next);
      remember(seen);
      return;
    }
    if (root.dataset.effectsEnabled !== "true") {
      generation++;
      for (const [anchor, effect] of active) remove(anchor, effect);
      seen = Math.max(seen, next);
      remember(seen);
      return;
    }
    if (next <= seen) return;
    const entries = fresh();
    seen = next;
    remember(seen);
    play(entries);
  });
  observer.observe(root, { childList: true, subtree: true, attributes: true,
    attributeFilter: ["data-effects-enabled"] });
})();
