(() => {
    const root = document.querySelector("[data-effects-enabled]");
    if (!root) return;
    const selector = "[data-effect-log] [data-effect-sequence]";
    const lastSequence = () => Math.max(0, ...Array.from(root.querySelectorAll(selector),
        entry => Number(entry.dataset.effectSequence)));
    let seen = lastSequence();
    let generation = 0;
    const active = new Map();

    function remove(anchor, effect) {
        if (!effect || active.get(anchor) !== effect) return;
        active.delete(anchor);
        effect.remove();
        anchor.classList.remove("combat-effect-hit");
    }

    function draw(entry) {
        if (root.dataset.effectsEnabled !== "true") return;
        const { effectTarget, effectKind, effectAmount, effectCritical } = entry.dataset;
        const anchors = root.querySelectorAll(`[data-effect-anchor="${CSS.escape(effectTarget)}"]`);
        for (const anchor of anchors) {
            remove(anchor, active.get(anchor));
            if (active.size >= 5) break;
            const effect = document.createElement("span");
            effect.className = "combat-effect";
            effect.dataset.effectKind = effectKind;
            effect.setAttribute("aria-hidden", "true");
            effect.textContent = effectKind === "miss" ? "Miss"
                : (effectKind === "heal" ? "+" : "−") + effectAmount
                    + (effectCritical === "true" ? " Critical" : "");
            active.set(anchor, effect);
            if (effectKind === "damage") anchor.classList.add("combat-effect-hit");
            anchor.append(effect);
            setTimeout(() => remove(anchor, effect), 850);
        }
    }

    const observer = new MutationObserver(() => {
        const next = lastSequence();
        if (root.dataset.effectsEnabled !== "true") {
            generation++;
            for (const [anchor, effect] of active) remove(anchor, effect);
            seen = Math.max(seen, next);
            return;
        }
        if (next <= seen) return;
        const entries = Array.from(root.querySelectorAll(selector))
            .filter(entry => Number(entry.dataset.effectSequence) > seen && entry.dataset.effectKind)
            .sort((a, b) => Number(a.dataset.effectSequence) - Number(b.dataset.effectSequence));
        seen = next;
        const batch = ++generation;
        entries.slice(0, 5).forEach((entry, index) =>
            setTimeout(() => { if (batch === generation) draw(entry); }, index * 100));
    });
    observer.observe(root, { childList: true, subtree: true, attributes: true,
        attributeFilter: ["data-effects-enabled"] });
})();
