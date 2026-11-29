package com.github.sbadolankaur.rpg.engine.grid.geometry;

/** A square of the grid. x is the column and y is the row; [0,0] is the top-left (spec 3). */
public record Cell(int x, int y) {}
