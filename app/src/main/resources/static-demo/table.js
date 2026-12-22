(() => {
  let events;
  let pending;
  let sequence = 0;
  const status = document.querySelector("#connection-status");
  const region = () => document.querySelector("#table") || document.querySelector("[data-live-encounter]");

  async function refresh(update) {
    const table = region();
    if (!table) return;
    if (table.dataset.liveEncounter && update?.data) {
      const signal = JSON.parse(update.data);
      if (signal.scope === "encounter" && signal.id !== table.dataset.liveEncounter) return;
      if (update.type === "state" && signal.encounterId === table.dataset.liveEncounter
          && String(signal.encounterVersion) === table.dataset.encounterVersion
          && String(signal.campaignVersion) === table.dataset.campaignVersion) return;
    }
    const generation = ++sequence;
    pending?.abort();
    const fetchRequest = new AbortController();
    pending = fetchRequest;
    try {
      const response = await fetch(table.dataset.table, {
        headers: { "HX-Request": "true", "Accept": "text/html" },
        signal: fetchRequest.signal,
        cache: "no-store"
      });
      if (generation !== sequence) return;
      if (response.redirected || response.status === 401) {
        window.location.reload();
        return;
      }
      if (response.status === 403 || response.status === 404) {
        disconnect();
        table.replaceChildren();
        status.textContent = "This table is no longer available.";
        return;
      }
      if (!response.ok) throw new Error("Table refresh failed");
      const html = await response.text();
      if (generation !== sequence) return;
      const updated = new DOMParser().parseFromString(html, "text/html")
        .getElementById(table.id);
      if (!updated) throw new Error("Table fragment is missing");
      const focused = document.activeElement;
      const form = focused?.form;
      const selector = form && focused.name
        ? Array.from(updated.querySelectorAll("form")).find(candidate => candidate.action === form.action)
        : null;
      const replacement = selector && Array.from(selector.elements)
        .find(input => input.name === focused.name && input.type === focused.type
          && (input.type !== "submit" || input.value === focused.value));
      if (update?.type === "state" && table.dataset.liveEncounter) {
        const effects = table.closest("[data-effects-enabled]");
        if (effects) effects.setAttribute("data-skip-live-effects", "");
      }
      table.replaceWith(updated);
      window.htmx?.process(updated);
      replacement?.focus({ preventScroll: true });
      status.textContent = "";
    } catch (error) {
      if (error.name !== "AbortError" && generation === sequence) {
        status.textContent = "The table could not refresh. Reconnect or reload the page.";
      }
    }
  }

  function connect() {
    const table = region();
    if (events || !table?.dataset.events) return;
    events = new EventSource(table.dataset.events);
    events.addEventListener("state", refresh);
    events.addEventListener("changed", refresh);
    events.addEventListener("error", () => {
      status.textContent = "Live updates disconnected. Reconnecting…";
      if (events?.readyState === EventSource.CLOSED) refresh();
    });
  }

  function disconnect() {
    ++sequence;
    pending?.abort();
    events?.close();
    events = undefined;
  }

  window.addEventListener("pageshow", connect);
  window.addEventListener("pagehide", disconnect);
  connect();
})();
