package com.github.sbadolankaur.rpg.engine.grid;

import static com.github.sbadolankaur.rpg.engine.grid.AreaShape.Coverage.DMG_XGTE;
import static com.github.sbadolankaur.rpg.engine.grid.AreaShape.Coverage.HALF_ALL;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Cone;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Cube;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Intersection;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Line;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Sphere;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Square;
import java.util.List;
import org.junit.jupiter.api.Test;

class AreaShapeTest {
  private static final Intersection ORIGIN = new Intersection(0, 0);

  @Test
  void referenceSphereSquareCountsMatchTheRuleset() {
    int[] radii = {5, 10, 15, 20, 30};
    int[] expected = {4, 12, 32, 52, 112};
    for (int i = 0; i < radii.length; i++) {
      var sphere = new Sphere(ORIGIN, radii[i]);
      assertThat(covered(sphere, HALF_ALL)).hasSize(expected[i]);
      assertThat(covered(sphere, DMG_XGTE)).containsExactlyElementsOf(covered(sphere, HALF_ALL));
    }
  }

  @Test
  void referenceSphereCentersAgreeWithIntegerBoundsOnHalfArea() {
    var previous = java.util.Set.<Square>of();
    for (int radius : new int[] {5, 10, 15, 20, 30}) {
      var sphere = new Sphere(ORIGIN, radius);
      var current = java.util.Set.copyOf(covered(sphere, HALF_ALL));
      assertThat(current).containsAll(previous);
      for (var square : candidates()) {
        assertThat(current.contains(square))
            .as("Radius %s at %s", radius, square)
            .isEqualTo(halfArea(square, radius));
      }
      previous = current;
    }
  }

  // Integer lower and upper area bounds from inscribed and intersecting subcells.
  private static boolean halfArea(Square square, int feet) {
    int n = 128;
    long radius = (long) feet * n;
    int inside = 0;
    int overlap = 0;
    for (int dx = 0; dx < n; dx++) {
      long x = 5L * (square.column() * n + dx);
      for (int dy = 0; dy < n; dy++) {
        long y = 5L * (square.row() * n + dy);
        long minX = Math.min(Math.abs(x), Math.abs(x + 5));
        long minY = Math.min(Math.abs(y), Math.abs(y + 5));
        long maxX = Math.max(Math.abs(x), Math.abs(x + 5));
        long maxY = Math.max(Math.abs(y), Math.abs(y + 5));
        if (maxX * maxX + maxY * maxY <= radius * radius) inside++;
        if (minX * minX + minY * minY < radius * radius) overlap++;
      }
    }
    if (inside * 2 >= n * n) return true;
    assertThat(overlap * 2)
        .as("Half-area bounds for %s at %s feet", square, feet)
        .isLessThan(n * n);
    return false;
  }

  @Test
  void areaCodeUsesNoFloatingPointTypesOrTrigonometry() throws Exception {
    var root = java.nio.file.Path.of("src/main/java/com/github/sbadolankaur/rpg/engine/grid");
    var forbidden =
        java.util.regex.Pattern.compile(
            "\\b(?:float|double|Float|Double|floatValue|doubleValue)\\b|\\bMath\\s*\\.\\s*(?:sqrt|sin|cos|atan2|hypot)\\b");
    for (String file : List.of("AreaShape.java", "AreaProjection.java")) {
      var source = java.nio.file.Files.readString(root.resolve(file));
      assertThat(forbidden.matcher(source).find()).as(file).isFalse();
    }
  }

  @Test
  void axisConeUsesFourCentersAndEightSquaresWithPositiveOverlap() {
    var cone = new Cone(ORIGIN, new Intersection(2, 0), 15);
    assertThat(covered(cone, HALF_ALL))
        .containsExactlyInAnyOrder(
            new Square(1, -1), new Square(1, 0), new Square(2, -1), new Square(2, 0));
    assertThat(covered(cone, DMG_XGTE))
        .containsExactlyInAnyOrder(
            new Square(0, -1),
            new Square(0, 0),
            new Square(1, -1),
            new Square(1, 0),
            new Square(2, -2),
            new Square(2, -1),
            new Square(2, 0),
            new Square(2, 1));
  }

  @Test
  void diagonalLineUsesOneCenterAndSixSquaresWithPositiveOverlap() {
    var line = new Line(ORIGIN, new Intersection(2, 2), 10, 5);
    assertThat(covered(line, HALF_ALL)).containsExactly(new Square(0, 0));
    assertThat(covered(line, DMG_XGTE))
        .containsExactlyInAnyOrder(
            new Square(-1, 0),
            new Square(0, -1),
            new Square(0, 0),
            new Square(0, 1),
            new Square(1, 0),
            new Square(1, 1));
  }

  @Test
  void rotatingTheOriginFaceRotatesAnAlignedCubeInBothCoverageModes() {
    var east = new Cube(ORIGIN, new Intersection(0, -2), 10);
    var north = new Cube(ORIGIN, new Intersection(-2, 0), 10);
    for (var coverage : AreaShape.Coverage.values()) {
      assertThat(covered(east, coverage))
          .containsExactlyInAnyOrder(
              new Square(0, -1), new Square(0, 0), new Square(1, -1), new Square(1, 0));
      assertThat(covered(north, coverage))
          .containsExactlyInAnyOrderElementsOf(
              covered(east, coverage).stream()
                  .map(square -> new Square(-square.row() - 1, square.column()))
                  .toList());
    }
  }

  @Test
  void positiveOverlapExcludesContactAlongAnEdge() {
    var line = new Line(ORIGIN, new Intersection(2, 0), 10, 10);
    for (var coverage : AreaShape.Coverage.values()) {
      assertThat(line.contains(new Square(1, 0), coverage)).isTrue();
      assertThat(line.contains(new Square(2, 0), coverage)).isFalse();
      assertThat(line.contains(new Square(1, 1), coverage)).isFalse();
    }
    var cone = new Cone(ORIGIN, new Intersection(6, 2), 15);
    assertThat(cone.contains(new Square(0, -1), HALF_ALL)).isFalse();
    assertThat(cone.contains(new Square(0, -1), DMG_XGTE)).isTrue();
  }

  @Test
  void nonAxisDirectionsRotateAndReflectInBothCoverageModes() {
    for (var coverage : AreaShape.Coverage.values()) {
      for (int[] direction :
          List.of(
              new int[] {2, 0},
              new int[] {2, 2},
              new int[] {0, 2},
              new int[] {-2, 2},
              new int[] {-2, 0},
              new int[] {-2, -2},
              new int[] {0, -2},
              new int[] {2, -2},
              new int[] {6, 2})) {
        int x = direction[0];
        int y = direction[1];
        var original = new Intersection(x, y);
        var rotated = new Intersection(-y, x);
        var reflected = new Intersection(x, -y);
        for (var square : candidates()) {
          var quarterTurn = new Square(-square.row() - 1, square.column());
          var mirror = new Square(square.column(), -square.row() - 1);
          assertThat(new Cone(ORIGIN, original, 20).contains(square, coverage))
              .isEqualTo(new Cone(ORIGIN, rotated, 20).contains(quarterTurn, coverage))
              .isEqualTo(new Cone(ORIGIN, reflected, 20).contains(mirror, coverage));
          assertThat(new Line(ORIGIN, original, 20, 5).contains(square, coverage))
              .isEqualTo(new Line(ORIGIN, rotated, 20, 5).contains(quarterTurn, coverage))
              .isEqualTo(new Line(ORIGIN, reflected, 20, 5).contains(mirror, coverage));
        }
      }
    }
  }

  @Test
  void eachSelfCubePlacementCoversNineSquaresAndExcludesTheCaster() {
    var caster = new Square(0, 0);
    var placements = Cube.fromCaster(caster, 15).toList();
    assertThat(placements).hasSize(12).doesNotHaveDuplicates();
    for (var cube : placements) {
      assertThat(covered(cube, HALF_ALL)).hasSize(9).doesNotContain(caster);
      assertThat(covered(cube, DMG_XGTE)).containsExactlyElementsOf(covered(cube, HALF_ALL));
    }
  }

  private static List<Square> covered(AreaShape shape, AreaShape.Coverage coverage) {
    return candidates().stream().filter(square -> shape.contains(square, coverage)).toList();
  }

  private static List<Square> candidates() {
    return java.util.stream.IntStream.range(-8, 8)
        .boxed()
        .flatMap(x -> java.util.stream.IntStream.range(-8, 8).mapToObj(y -> new Square(x, y)))
        .toList();
  }
}
