package dev.mukulx.javaskript.api.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class ShapeTest {

  private static double length(double[] p, int i) {
    return Math.sqrt(p[i] * p[i] + p[i + 1] * p[i + 1] + p[i + 2] * p[i + 2]);
  }

  @Test
  void roundShapesKeepTheirRadius() {
    for (Shape shape :
        List.of(Shape.circle(3), Shape.sphere(3), Shape.circle(3).rotate(30, 40, 50))) {
      double[] p = shape.points(0.25);
      assertTrue(p.length > 60);
      for (int i = 0; i < p.length; i += 3) {
        assertEquals(3, length(p, i), 1e-9);
      }
    }
    double[] disc = Shape.disc(3).points(0.25);
    for (int i = 0; i < disc.length; i += 3) {
      assertTrue(length(disc, i) <= 3);
    }
  }

  @Test
  void pointsHaveTheWantedDistance() {
    double[] line = Shape.line(0, 10, 0).points(0.5);
    assertEquals(21 * 3, line.length);
    assertEquals(10, line[line.length - 2], 1e-9);
    // A larger shape has more points, not larger holes
    assertEquals(41 * 3, Shape.line(0, 10, 0).scale(2).points(0.5).length);
  }

  @Test
  void helixGoesFromTheBottomToTheTop() {
    double[] p = Shape.helix(1, 4).points(0.2);
    assertEquals(0, p[1], 1e-9);
    assertEquals(4, p[p.length - 2], 1e-9);
    assertEquals(1, Math.hypot(p[0], p[2]), 1e-9);
  }

  @Test
  void rotationTurnsAStandingCircle() {
    double[] p = Shape.circle(2).rotate(90, 0, 0).points(0.25);
    for (int i = 0; i < p.length; i += 3) {
      assertEquals(0, p[i + 2], 1e-9);
    }
    double[] x = Shape.line(1, 0, 0).rotate(0, 90, 0).points(1);
    assertEquals(-1, x[5], 1e-9);
  }

  @Test
  void everyShapeHasUsablePoints() {
    for (Shape shape :
        List.of(
            Shape.line(0, 0, 0),
            Shape.cube(2),
            Shape.box(1, 2, 3),
            Shape.polygon(3, 1),
            Shape.polygon(4, 1),
            Shape.star(5, 2),
            Shape.heart(2),
            Shape.spiral(2),
            Shape.helix(1, -3),
            Shape.of(new Vector(1, 2, 3)),
            Shape.of(10, t -> new Vector(t, 0, 0)),
            Shape.circle(1).and(Shape.cube(1)).move(0, 1, 0))) {
      double[] p = shape.points(0.25);
      assertTrue(p.length >= 3 && p.length % 3 == 0);
      for (double value : p) {
        assertTrue(Double.isFinite(value));
      }
    }
  }

  @Test
  void hugeShapesAreLimitedAndPointsAreReused() {
    Shape huge = Shape.sphere(100_000);
    assertTrue(huge.points(0.01).length <= 20_000 * 3);
    assertSame(huge.points(0.01), huge.points(0.01));
  }

  @Test
  void mistakesAreExplained() {
    assertThrows(IllegalArgumentException.class, () -> Shape.circle(0));
    assertThrows(IllegalArgumentException.class, () -> Shape.sphere(Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> Shape.line(Double.POSITIVE_INFINITY, 0, 0));
    assertThrows(IllegalArgumentException.class, () -> Shape.polygon(2, 1));
    assertThrows(IllegalArgumentException.class, () -> Shape.of(List.of()));
    assertThrows(IllegalArgumentException.class, () -> Shape.of((Vector[]) null));
    assertThrows(IllegalArgumentException.class, () -> Shape.circle(1).and(null));
  }
}
