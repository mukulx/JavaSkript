package dev.mukulx.javaskript.api.particle;

import java.util.Collection;
import java.util.function.DoubleFunction;
import org.bukkit.util.Vector;

/**
 * Points to draw with particles, around the place an effect is spawned at. Shapes never change;
 * every method returns a new one.
 *
 * <pre>{@code
 * particle("flame").shape(Shape.circle(2).and(Shape.star(5, 2))).spawn(location);
 * }</pre>
 */
public final class Shape {

  private static final int MAX_POINTS = 20_000;
  private static final double TURN = Math.PI * 2;

  /** Creates x, y, z of every point, with about this distance between them. */
  private interface Source {
    double[] points(double gap);
  }

  private interface Curve {
    void at(double t, double[] out, int index);
  }

  private final Source source;
  private volatile Drawn drawn;

  private record Drawn(double gap, double[] points) {}

  private Shape(Source source) {
    this.source = source;
  }

  /** The points as x, y, z, x, y, z... The array is shared and must not be changed. */
  double[] points(double gap) {
    Drawn last = drawn;
    if (last == null || last.gap != gap) {
      last = new Drawn(gap, source.points(gap));
      drawn = last;
    }
    return last.points;
  }

  private static int steps(double length, double gap) {
    return (int) Math.max(1, Math.min(MAX_POINTS, Math.ceil(length / gap)));
  }

  private static double[] trace(int points, double parts, Curve curve) {
    double[] out = new double[points * 3];
    for (int i = 0; i < points; i++) {
      curve.at(i / parts, out, i * 3);
    }
    return out;
  }

  private static void set(double[] out, int index, double x, double y, double z) {
    out[index] = x;
    out[index + 1] = y;
    out[index + 2] = z;
  }

  /** A line from the place to this distance from it. */
  public static Shape line(double x, double y, double z) {
    Check.number("line", x + y + z);
    double length = Math.sqrt(x * x + y * y + z * z);
    return new Shape(
        gap -> {
          int n = steps(length, gap);
          return trace(n + 1, n, (t, out, i) -> set(out, i, x * t, y * t, z * t));
        });
  }

  /** A flat ring. */
  public static Shape circle(double radius) {
    Check.positive("radius", radius);
    return new Shape(
        gap -> {
          int n = Math.max(3, steps(TURN * radius, gap));
          return trace(
              n,
              n,
              (t, out, i) ->
                  set(out, i, Math.cos(t * TURN) * radius, 0, Math.sin(t * TURN) * radius));
        });
  }

  /** A filled circle. */
  public static Shape disc(double radius) {
    Check.positive("radius", radius);
    double golden = Math.PI * (3 - Math.sqrt(5));
    return new Shape(
        gap -> {
          int n = steps(Math.PI * radius * radius, gap * gap);
          return trace(
              n,
              1,
              (k, out, i) -> {
                double r = radius * Math.sqrt((k + 0.5) / n);
                set(out, i, Math.cos(k * golden) * r, 0, Math.sin(k * golden) * r);
              });
        });
  }

  /** The surface of a ball. */
  public static Shape sphere(double radius) {
    Check.positive("radius", radius);
    double golden = Math.PI * (3 - Math.sqrt(5));
    return new Shape(
        gap -> {
          int n = steps(4 * Math.PI * radius * radius, gap * gap);
          return trace(
              n,
              1,
              (k, out, i) -> {
                double y = 1 - 2 * (k + 0.5) / n;
                double r = Math.sqrt(1 - y * y) * radius;
                set(out, i, Math.cos(k * golden) * r, y * radius, Math.sin(k * golden) * r);
              });
        });
  }

  /** The edges of a cube around the place. */
  public static Shape cube(double size) {
    return box(size, size, size);
  }

  /** The edges of a box around the place. */
  public static Shape box(double width, double height, double depth) {
    double x = Check.positive("width", width) / 2;
    double y = Check.positive("height", height) / 2;
    double z = Check.positive("depth", depth) / 2;
    Shape all = null;
    for (int a = -1; a <= 1; a += 2) {
      for (int b = -1; b <= 1; b += 2) {
        Shape alongX = line(width, 0, 0).move(-x, a * y, b * z);
        Shape alongY = line(0, height, 0).move(a * x, -y, b * z);
        Shape alongZ = line(0, 0, depth).move(a * x, b * y, -z);
        Shape edges = alongX.and(alongY).and(alongZ);
        all = all == null ? edges : all.and(edges);
      }
    }
    return all;
  }

  /** A flat outline with equal sides, e.g. 3 for a triangle. */
  public static Shape polygon(int sides, double radius) {
    Check.atLeast("number of sides", 3, sides);
    Check.positive("radius", radius);
    return corners(sides, sides, radius, radius);
  }

  /** A flat star. */
  public static Shape star(int points, double radius) {
    Check.atLeast("number of star points", 2, points);
    Check.positive("radius", radius);
    return corners(points * 2, points * 2, radius, radius * 0.4);
  }

  private static Shape corners(int count, double parts, double even, double odd) {
    Shape all = null;
    for (int i = 0; i < count; i++) {
      double from = i % 2 == 0 ? even : odd;
      double to = (i + 1) % 2 == 0 ? even : odd;
      if (count % 2 != 0) {
        from = even;
        to = even;
      }
      double x = Math.cos(i / parts * TURN) * from;
      double z = Math.sin(i / parts * TURN) * from;
      double dx = Math.cos((i + 1) / parts * TURN) * to - x;
      double dz = Math.sin((i + 1) / parts * TURN) * to - z;
      Shape side = line(dx, 0, dz).move(x, 0, z);
      all = all == null ? side : all.and(side);
    }
    return all;
  }

  /** An upright heart. */
  public static Shape heart(double size) {
    Check.positive("size", size);
    double scale = size / 32;
    return new Shape(
        gap -> {
          int n = Math.max(8, steps(size * 3.2, gap));
          return trace(
              n,
              n,
              (t, out, i) -> {
                double a = t * TURN;
                double x = 16 * Math.pow(Math.sin(a), 3);
                double y =
                    13 * Math.cos(a) - 5 * Math.cos(2 * a) - 2 * Math.cos(3 * a) - Math.cos(4 * a);
                set(out, i, x * scale, y * scale, 0);
              });
        });
  }

  /** A spring that makes about one turn per block. */
  public static Shape helix(double radius, double height) {
    return helix(radius, height, Math.max(1, Math.abs(height)));
  }

  public static Shape helix(double radius, double height, double turns) {
    Check.positive("radius", radius);
    Check.number("height", height);
    Check.positive("number of turns", turns);
    double length = Math.hypot(TURN * radius * turns, height);
    return new Shape(
        gap -> {
          int n = steps(length, gap);
          return trace(
              n + 1,
              n,
              (t, out, i) -> {
                double a = t * TURN * turns;
                set(out, i, Math.cos(a) * radius, t * height, Math.sin(a) * radius);
              });
        });
  }

  /** A flat spiral from the middle outwards, with three turns. */
  public static Shape spiral(double radius) {
    return spiral(radius, 3);
  }

  public static Shape spiral(double radius, double turns) {
    Check.positive("radius", radius);
    Check.positive("number of turns", turns);
    return new Shape(
        gap -> {
          int n = steps(Math.PI * radius * turns, gap);
          return trace(
              n + 1,
              n,
              (t, out, i) -> {
                double r = Math.sqrt(t);
                double a = r * TURN * turns;
                set(out, i, Math.cos(a) * r * radius, 0, Math.sin(a) * r * radius);
              });
        });
  }

  /** Your own points. */
  public static Shape of(Vector... points) {
    return of(java.util.Arrays.asList(Check.given("points", points)));
  }

  public static Shape of(Collection<Vector> points) {
    double[] out = new double[Check.given("points", points).size() * 3];
    if (out.length == 0) {
      throw new IllegalArgumentException("A particle shape needs at least one point");
    }
    int i = 0;
    for (Vector point : points) {
      Check.given("point", point);
      Check.number("point", point.getX() + point.getY() + point.getZ());
      set(out, i, point.getX(), point.getY(), point.getZ());
      i += 3;
    }
    return new Shape(gap -> out);
  }

  /** Your own curve: the function gets values from 0 to 1 and returns the points. */
  public static Shape of(int points, DoubleFunction<Vector> curve) {
    Check.atLeast("number of points", 1, points);
    java.util.List<Vector> all = new java.util.ArrayList<>();
    for (int i = 0; i < Math.min(points, MAX_POINTS); i++) {
      all.add(curve.apply(points == 1 ? 0 : i / (points - 1.0)));
    }
    return of(all);
  }

  /** Both shapes together. */
  public Shape and(Shape other) {
    Check.given("shape", other);
    return new Shape(
        gap -> {
          double[] first = points(gap);
          double[] second = other.points(gap);
          double[] out = java.util.Arrays.copyOf(first, first.length + second.length);
          System.arraycopy(second, 0, out, first.length, second.length);
          return out;
        });
  }

  public Shape move(double x, double y, double z) {
    Check.number("position", x + y + z);
    return map(1, (px, py, pz, out, i) -> set(out, i, px + x, py + y, pz + z));
  }

  /** Larger or smaller, with the same distance between the particles. */
  public Shape scale(double factor) {
    Check.positive("scale", factor);
    return map(factor, (px, py, pz, out, i) -> set(out, i, px * factor, py * factor, pz * factor));
  }

  /** Turn around the x, then the z, then the y axis, in degrees. */
  public Shape rotate(double x, double y, double z) {
    double[] m = rotation(x, y, z);
    return map(1, (px, py, pz, out, i) -> turn(m, px, py, pz, out, i));
  }

  private interface Change {
    void apply(double x, double y, double z, double[] out, int index);
  }

  private Shape map(double scale, Change change) {
    return new Shape(
        gap -> {
          double[] from = points(gap / scale);
          double[] out = new double[from.length];
          for (int i = 0; i < from.length; i += 3) {
            change.apply(from[i], from[i + 1], from[i + 2], out, i);
          }
          return out;
        });
  }

  static void turn(double[] m, double x, double y, double z, double[] out, int i) {
    set(
        out,
        i,
        m[0] * x + m[1] * y + m[2] * z,
        m[3] * x + m[4] * y + m[5] * z,
        m[6] * x + m[7] * y + m[8] * z);
  }

  /** The matrix that turns around x, then z, then y. */
  static double[] rotation(double x, double y, double z) {
    Check.number("rotation", x + y + z);
    double a = Math.toRadians(x);
    double b = Math.toRadians(y);
    double c = Math.toRadians(z);
    double sx = Math.sin(a);
    double cx = Math.cos(a);
    double sy = Math.sin(b);
    double cy = Math.cos(b);
    double sz = Math.sin(c);
    double cz = Math.cos(c);
    return new double[] {
      cy * cz,
      -cy * sz * cx + sy * sx,
      cy * sz * sx + sy * cx,
      sz,
      cz * cx,
      -cz * sx,
      -sy * cz,
      sy * sz * cx + cy * sx,
      -sy * sz * sx + cy * cx
    };
  }
}
