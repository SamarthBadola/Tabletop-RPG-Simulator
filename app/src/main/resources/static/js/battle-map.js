(() => {
  "use strict";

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

    context.fillStyle = "#e7edec";
    context.fillRect(0, 0, canvas.width, canvas.height);
    const reach = board.dataset.reach.split(",");
    reach.forEach((row, y) => [...row].forEach((cell, x) => {
      if (cell === "1") fillCell(x, y, "#9bcac1");
    }));
    board.querySelectorAll("[data-spell-area]").forEach(square => {
      fillCell(square.dataset.column, square.dataset.row, "#e4ab7b");
    });
    board.querySelectorAll("[data-terrain]").forEach(square => {
      if (square.dataset.terrain === "CLEAR" && !square.dataset.structure) return;
      fillCell(square.dataset.column, square.dataset.row,
        square.dataset.structure === "DOOR_OPEN" ? "#afcfbf" : square.dataset.structure === "DOOR_CLOSED" ? "#765a46" :
          square.dataset.terrain === "OBSTACLE" ? "#344843" : "#cec192");
    });
    board.querySelectorAll("[data-fog]").forEach(square => {
      if (square.dataset.fog === "NONE") return;
      fillCell(square.dataset.column, square.dataset.row,
        square.dataset.fog === "DENSE" ? "#546979b3" : "#9aafbd85");
    });
    context.strokeStyle = "#667d77";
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
      context.strokeStyle = "#005046";
      context.lineWidth = 2;
      path.forEach((point, index) => {
        const x = (Number(point.dataset.column) + 0.5) * size;
        const y = (Number(point.dataset.row) + 0.5) * size;
        if (index === 0) context.moveTo(x, y);
        else context.lineTo(x, y);
      });
      context.stroke();
    }

    context.font = Math.max(8, size * 0.55) + "px sans-serif";
    context.textAlign = "center";
    context.textBaseline = "middle";
    board.querySelectorAll("[data-token]").forEach(token => {
      const span = Number(token.dataset.span);
      fillCell(token.dataset.column, token.dataset.row, "#184e46", span);
      context.fillStyle = "#ffffff";
      context.fillText(token.dataset.token, (Number(token.dataset.column) + span / 2) * size,
        (Number(token.dataset.row) + span / 2) * size);
    });

    canvas.onclick = event => {
      const bounds = canvas.getBoundingClientRect();
      const column = Math.min(columns - 1, Math.floor((event.clientX - bounds.left) * columns / bounds.width));
      const row = Math.min(rows - 1, Math.floor((event.clientY - bounds.top) * rows / bounds.height));
      const input = map.querySelector("[data-map-input]");
      if (input) {
        input.value = column + "," + row;
        input.focus();
      }
    };

    function fillCell(column, row, color, span = 1) {
      context.fillStyle = color;
      context.fillRect(column * size, row * size, span * size, span * size);
    }
  }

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
