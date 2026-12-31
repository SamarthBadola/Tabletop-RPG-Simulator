(() => {
  "use strict";
  const bar = document.querySelector("[data-sound-bar]");
  if (!bar) return;
  const enable = bar.querySelector("[data-enable]");
  const pause = bar.querySelector("[data-pause]");
  const mute = bar.querySelector("[data-mute]");
  const musicVolume = bar.querySelector("[data-music]");
  const effectVolume = bar.querySelector("[data-effects]");
  const name = bar.querySelector("[data-playing]");
  let enabled = false;
  let paused = false;
  let muted = false;
  let revision = -1;
  let effectSequence = -1;
  let trackUrl = "";
  let primary = null;
  let outgoing = null;
  let effect = null;
  let fade = 0;
  let refresh;

  function dispose(audio) {
    if (!audio) return;
    audio.pause();
    audio.removeAttribute("src");
    audio.load();
  }

  function play(audio) {
    audio.play().catch(() => {});
  }

  function setTrack(state, force = false) {
    if (!state) return;
    const next = Number(state.dataset.revision);
    if (!force && next <= revision) return;
    revision = next;
    const url = state.dataset.trackUrl || "";
    if (enabled) name.textContent = state.dataset.trackName || "Silence";
    if (!enabled || (!force && url === trackUrl)) return;
    trackUrl = url;
    cancelAnimationFrame(fade);
    dispose(outgoing);
    outgoing = primary;
    primary = url ? new Audio(url) : null;
    const duration = matchMedia("(prefers-reduced-motion: reduce)").matches || paused ? 0 : 3000;
    if (primary) {
      primary.loop = true;
      primary.volume = duration ? 0 : Number(musicVolume.value);
      primary.muted = muted;
      if (!paused) play(primary);
    }
    const startVolume = outgoing?.volume || 0;
    const start = performance.now();
    function step(time) {
      const progress = duration === 0 ? 1 : Math.min(1, (time - start) / duration);
      if (primary) primary.volume = progress * Number(musicVolume.value);
      if (outgoing) outgoing.volume = (1 - progress) * startVolume;
      if (progress < 1) fade = requestAnimationFrame(step);
      else {
        dispose(outgoing);
        outgoing = null;
        fade = 0;
      }
    }
    if (duration) fade = requestAnimationFrame(step);
    else step(start);
  }

  enable.addEventListener("click", () => {
    enabled = true;
    enable.disabled = true;
    for (const control of document.querySelectorAll("[data-on]")) control.disabled = false;
    setTrack(document.getElementById("sound-state"), true);
  });
  pause.addEventListener("click", () => {
    paused = !paused;
    pause.textContent = paused ? "Play" : "Pause";
    if (paused) {
      primary?.pause();
      outgoing?.pause();
    } else if (primary) play(primary);
  });
  mute.addEventListener("click", () => {
    muted = !muted;
    mute.setAttribute("aria-pressed", String(muted));
    for (const audio of [primary, outgoing, effect]) if (audio) audio.muted = muted;
  });
  for (const input of [musicVolume, effectVolume]) input.addEventListener("input", () => {
    input.nextElementSibling.textContent = Math.round(Number(input.value) * 100) + "%";
    if (primary && input === musicVolume && !fade) primary.volume = Number(input.value);
    if (effect && input === effectVolume) effect.volume = Number(input.value);
  });
  document.addEventListener("click", event => {
    const preview = event.target.closest("[data-preview-sound]");
    if (!preview || !enabled) return;
    dispose(effect);
    effect = new Audio(preview.dataset.previewSound);
    effect.volume = Number(effectVolume.value);
    effect.muted = muted;
    play(effect);
  });

  function applyEffects(state, audible) {
    for (const cue of state?.querySelectorAll("[data-effect-sequence]") || []) {
      const sequence = Number(cue.dataset.effectSequence);
      if (sequence <= effectSequence) continue;
      effectSequence = sequence;
      if (!audible || !enabled || !cue.dataset.effectUrl) continue;
      dispose(effect);
      effect = new Audio(cue.dataset.effectUrl);
      effect.volume = Number(effectVolume.value);
      effect.muted = muted;
      play(effect);
    }
  }

  async function refreshState(audible) {
    refresh?.abort();
    const request = new AbortController();
    refresh = request;
    try {
      const response = await fetch(bar.dataset.stateUrl, {signal: request.signal, cache: "no-store"});
      if (!response.ok) return;
      const next = new DOMParser().parseFromString(await response.text(), "text/html")
        .getElementById("sound-state");
      if (request.signal.aborted || !next || Number(next.dataset.revision) < revision) return;
      document.getElementById("sound-state")?.replaceWith(next);
      setTrack(next);
      applyEffects(next, audible);
    } catch {
      // A later state invalidation can fetch the current track again.
    }
  }
  const updates = new EventSource(bar.dataset.eventsUrl);
  updates.addEventListener("state", () => refreshState(false));
  updates.addEventListener("changed", () => refreshState(true));
  document.addEventListener("htmx:afterSettle", () => setTrack(document.getElementById("sound-state")));
  window.addEventListener("pagehide", () => {
    updates.close();
    refresh?.abort();
    cancelAnimationFrame(fade);
    for (const audio of [primary, outgoing, effect]) dispose(audio);
  }, {once: true});
  const initialState = document.getElementById("sound-state");
  setTrack(initialState);
  applyEffects(initialState, false);
})();
