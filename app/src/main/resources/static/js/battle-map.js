(() => {
  "use strict";

  // Colours come from the theme tokens, so the map follows Teal dark and Sky light.
  function palette() {
    const style = getComputedStyle(document.documentElement);
    const read = (name, fallback) => style.getPropertyValue(name).trim() || fallback;
    return {
      ground: read("--md-sys-color-surface-container-lowest", "#fbfdff"),
      grid: read("--md-sys-color-outline-variant", "#9db8cc"),
      reach: read("--md-sys-color-primary", "#0b5c9e"),
      area: read("--md-sys-color-tertiary", "#7a5a00"),
      wall: read("--md-sys-color-outline", "#5f7a90"),
      difficult: read("--md-sys-color-secondary", "#3f4946"),
      doorOpen: read("--md-sys-color-secondary", "#3f6a8c"),
      doorClosed: read("--md-sys-color-tertiary", "#7a5a00"),
      fog: read("--md-sys-color-inverse-surface", "#0b2a40"),
      path: read("--md-sys-color-primary", "#0b5c9e"),
      character: read("--md-sys-color-primary-container", "#9ccbf0"),
      onCharacter: read("--md-sys-color-on-primary-container", "#042b49"),
      monster: read("--md-sys-color-error-container", "#ffd9d4"),
      onMonster: read("--md-sys-color-on-error-container", "#6e0a02"),
      trap: read("--md-sys-color-tertiary-container", "#ffe4a0"),
      onTrap: read("--md-sys-color-on-tertiary-container", "#3e2d00"),
      ring: read("--md-sys-color-on-surface", "#0b2a40")
    };
  }

  // A theme colour with an opacity, for fills drawn over the grid.
  function alpha(color, value) {
    const hex = color.replace("#", "");
    if (hex.length !== 6) return color;
    const channel = index => parseInt(hex.slice(index, index + 2), 16);
    return "rgba(" + channel(0) + "," + channel(2) + "," + channel(4) + "," + value + ")";
  }

  // The same two letters as the card's initials (Words.initials): the first letter of the first two words.
  function initialsOf(name) {
    return (name || "").trim().split(/\s+/, 3).filter(Boolean).slice(0, 2)
      .map(word => String.fromCodePoint(word.codePointAt(0))).join("").toUpperCase();
  }

  // Portraits are loaded once. The map draws the initials until a picture arrives, then draws again.
  const portraits = new Map();
  function portraitImage(url, map) {
    let image = portraits.get(url);
    if (!image) {
      image = new Image();
      image.decoding = "async";
      portraits.set(url, image);
      image.addEventListener("load", () => document.querySelectorAll("#map, [data-trap-map]").forEach(draw));
      image.src = url;
    }
    return image.complete && image.naturalWidth > 0 ? image : null;
  }

  function draw(map) {
    const board = map.querySelector("[data-battle-map]");
    if (!board) return;
    const canvas = board.querySelector("canvas");
    const columns = Number(board.dataset.columns);
    const rows = Number(board.dataset.rows);
    const size = Math.min(Number(board.dataset.size), Math.max(5, Math.floor(960 / Math.max(columns, rows))));
    canvas.width = columns * size;
    canvas.height = rows * size;
    const context = canvas.getContext("2d");
    if (!context) return;
    const colors = palette();

    function fillCell(column, row, color, span = 1) {
      context.fillStyle = color;
      context.fillRect(column * size, row * size, span * size, span * size);
    }

    context.fillStyle = colors.ground;
    context.fillRect(0, 0, canvas.width, canvas.height);
    const reach = (board.dataset.reach || "").split(",");
    reach.forEach((row, y) => [...row].forEach((cell, x) => {
      if (cell === "1") fillCell(x, y, alpha(colors.reach, 0.28));
    }));
    board.querySelectorAll("[data-spell-area]").forEach(square => {
      fillCell(square.dataset.column, square.dataset.row, alpha(colors.area, 0.45));
    });
    board.querySelectorAll("[data-terrain]").forEach(square => {
      if (square.dataset.terrain === "CLEAR" && !square.dataset.structure) return;
      const structure = square.dataset.structure;
      const color = structure === "DOOR_OPEN" ? alpha(colors.doorOpen, 0.6)
        : structure ? colors.doorClosed
          : square.dataset.terrain === "OBSTACLE" ? colors.wall : alpha(colors.difficult, 0.35);
      fillCell(square.dataset.column, square.dataset.row, color);
    });
    board.querySelectorAll("[data-fog]").forEach(square => {
      if (square.dataset.fog === "NONE") return;
      fillCell(square.dataset.column, square.dataset.row,
        alpha(colors.fog, square.dataset.fog === "DENSE" ? 0.6 : 0.28));
    });
    context.strokeStyle = colors.grid;
    context.lineWidth = 1;
    context.beginPath();
    for (let column = 1; column < columns; column++) {
      context.moveTo(column * size, 0);
      context.lineTo(column * size, canvas.height);
    }
    for (let row = 1; row < rows; row++) {
      context.moveTo(0, row * size);
      context.lineTo(canvas.width, row * size);
    }
    context.stroke();

    const path = [...map.querySelectorAll("[data-path-cell]")];
    if (path.length > 1) {
      context.beginPath();
      context.strokeStyle = colors.path;
      context.lineWidth = 3;
      path.forEach((point, index) => {
        const x = (Number(point.dataset.column) + 0.5) * size;
        const y = (Number(point.dataset.row) + 0.5) * size;
        if (index === 0) context.moveTo(x, y);
        else context.lineTo(x, y);
      });
      context.stroke();
    }

    // A character is a circle and a monster a rounded square (UX 4.11). A trap is a small square.
    // A token shows the creature's portrait or its initials, muted when it is down or dead (UX 4.13).
    context.font = "500 " + Math.max(9, size * 0.4) + "px Roboto, sans-serif";
    context.textAlign = "center";
    context.textBaseline = "middle";
    // Tokens that share initials, such as two goblins, are told apart by a number: G1 and G2.
    const sameInitials = {};
    board.querySelectorAll("[data-token][data-name]").forEach(token => {
      token.dataset.initials = initialsOf(token.dataset.name);
      sameInitials[token.dataset.initials] = (sameInitials[token.dataset.initials] || 0) + 1;
    });
    const seenInitials = {};
    board.querySelectorAll("[data-token]").forEach(token => {
      const span = Number(token.dataset.span);
      const left = Number(token.dataset.column) * size + size * 0.08;
      const top = Number(token.dataset.row) * size + size * 0.08;
      const side = span * size - size * 0.16;
      const trap = token.dataset.token === "T";
      const monster = token.dataset.monster === "true";
      const muted = Boolean(token.dataset.state);
      const portrait = !trap && token.dataset.portrait ? portraitImage(token.dataset.portrait, map) : null;
      const outline = () => {
        context.beginPath();
        if (monster || trap) context.roundRect(left, top, side, side, Math.max(3, side * 0.22));
        else context.arc(left + side / 2, top + side / 2, side / 2, 0, Math.PI * 2);
      };
      context.save();
      if (muted) context.globalAlpha = 0.55;
      context.fillStyle = trap ? colors.trap : monster ? colors.monster : colors.character;
      outline();
      context.fill();
      if (portrait) {
        context.save();
        outline();
        context.clip();
        const scale = Math.max(side / portrait.naturalWidth, side / portrait.naturalHeight);
        const width = portrait.naturalWidth * scale;
        const height = portrait.naturalHeight * scale;
        context.drawImage(portrait, left + (side - width) / 2, top + (side - height) / 2, width, height);
        context.restore();
      } else {
        context.fillStyle = trap ? colors.onTrap : monster ? colors.onMonster : colors.onCharacter;
        const initials = token.dataset.initials || token.dataset.token;
        seenInitials[initials] = (seenInitials[initials] || 0) + 1;
        const label = trap ? "" : sameInitials[initials] > 1 ? initials + seenInitials[initials] : initials;
        context.fillText(label, left + side / 2, top + side / 2 + 1);
      }
      context.restore();
      context.strokeStyle = colors.ring;
      context.lineWidth = 1.5;
      outline();
      context.stroke();
    });

    // Anchors over the canvas, so a combat effect can rise from a token. The script places them through the
    // style property, which the content security policy allows. The markup holds no style attribute.
    const anchors = board.querySelector("[data-token-anchors]");
    if (anchors) {
      // An anchor that is already there is kept, so an effect playing in it is not cut off when the map is
      // drawn again, for example when a portrait finishes loading.
      const existing = new Map(Array.from(anchors.children, anchor => [anchor.dataset.effectAnchor, anchor]));
      const wanted = new Set();
      board.querySelectorAll("[data-token][data-combatant]").forEach(token => {
        wanted.add(token.dataset.combatant);
        let anchor = existing.get(token.dataset.combatant);
        if (!anchor) {
          anchor = document.createElement("span");
          anchor.className = "battle-map__anchor";
          anchor.dataset.effectAnchor = token.dataset.combatant;
          anchors.append(anchor);
        }
        const span = Number(token.dataset.span);
        anchor.style.left = (Number(token.dataset.column) / columns * 100) + "%";
        anchor.style.top = (Number(token.dataset.row) / rows * 100) + "%";
        anchor.style.width = (span / columns * 100) + "%";
        anchor.style.height = (span / rows * 100) + "%";
      });
      existing.forEach((anchor, id) => { if (!wanted.has(id)) anchor.remove(); });
    }

    // Clicking a square fills the coordinate field that was used last, or the first one on the page.
    canvas.onclick = event => {
      const bounds = canvas.getBoundingClientRect();
      const column = Math.min(columns - 1, Math.floor((event.clientX - bounds.left) * columns / bounds.width));
      const row = Math.min(rows - 1, Math.floor((event.clientY - bounds.top) * rows / bounds.height));
      const input = lastCoordinateInput && map.contains(lastCoordinateInput)
        ? lastCoordinateInput : map.querySelector("[data-map-input]");
      if (input) {
        input.value = column + "," + row;
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.focus();
      }
    };
  }

  let lastCoordinateInput = null;
  document.addEventListener("focusin", event => {
    if (event.target.matches?.("[data-map-input]")) lastCoordinateInput = event.target;
  });

  function refresh() {
    document.querySelectorAll("#map, [data-trap-map]").forEach(draw);
  }
  document.addEventListener("click", event => {
    const button = event.target.closest("[data-add-hazard-cell]");
    if (!button) return;
    const rows = button.closest("[data-hazard-cells]").querySelector("[data-hazard-cell-rows]");
    if (rows.children.length >= 1000) return;
    const row = rows.firstElementChild.cloneNode(true);
    row.querySelectorAll("input").forEach(input => { input.value = ""; });
    rows.append(row);
    row.querySelector("input").focus();
  });
  document.addEventListener("DOMContentLoaded", refresh);
  // The theme choice sets data-theme on the page. The system choice changes with the device.
  new MutationObserver(refresh).observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });
  window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", refresh);
  document.addEventListener("htmx:afterSwap", event => {
    refresh();
    if (event.detail.target.id !== "map") return;
    const map = document.getElementById("map");
    if (!map?.dataset.setupVersion || !map.dataset.mapAction) return;
    const version = BigInt(map.dataset.setupVersion);
    const workspace = map.closest("#encounter");
    workspace?.querySelectorAll("form.cmd").forEach(form => {
      if (map.contains(form)) return;
      const expected = form.elements.namedItem("expectedVersion");
      const action = form.elements.namedItem("actionId");
      // The setup controls stay in place when one map command advances their version.
      if (expected && action && BigInt(expected.value) === version - 1n) {
        expected.value = version.toString();
        action.value = map.dataset.mapAction;
      }
    });
  });
})();
