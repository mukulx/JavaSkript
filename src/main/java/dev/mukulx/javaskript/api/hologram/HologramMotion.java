package dev.mukulx.javaskript.api.hologram;

/**
 * Where a moving hologram is at any time, in ticks. Only maths, so it knows nothing about the
 * server.
 */
final class HologramMotion {

  /**
   * How far a straight line may be off the circle, in blocks. Lines overlap a bit, so what players
   * see is off by up to three times as much.
   */
  private static final double TOLERANCE = 0.004;

  private static final int LONGEST = 20;

  /** Values that go from one state to another once, gently at both ends. */
  private static final class Change {
    final double[] from;
    final double[] to;
    final double start;
    final double length;

    Change(double[] from, double[] to, double start, double length) {
      this.from = from;
      this.to = to;
      this.start = start;
      this.length = length;
    }

    double[] at(double time) {
      double part = Math.clamp((time - start) / length, 0, 1);
      if (part == 1) {
        return to;
      }
      part = part * part * (3 - 2 * part);
      double[] now = new double[to.length];
      for (int i = 0; i < now.length; i++) {
        now[i] = from[i] + (to[i] - from[i]) * part;
      }
      return now;
    }

    double end() {
      return start + length;
    }
  }

  private double now;

  private Change slide;
  private Change turn;
  private Change grow;
  private double turned;
  private double size = 1;

  private double spinLength; // ticks for one turn, negative for the other way, 0 for none
  private double spinStart;
  private double spun;

  private double bobHeight;
  private double bobLength;
  private double bobStart;

  double now() {
    return now;
  }

  void advance(double ticks) {
    now += ticks;
  }

  // ==========================================
  // What to do
  // ==========================================

  /**
   * @param position where it is while nothing slides
   * @param ticks more than 0
   */
  void slide(double[] position, double x, double y, double z, double ticks) {
    // From where the last one ends, so opposite slides always lead back to the start
    double[] target = slide != null ? slide.to : position;
    slideTo(position, new double[] {target[0] + x, target[1] + y, target[2] + z}, ticks);
  }

  void slideTo(double[] position, double[] target, double ticks) {
    slide = new Change(positionAt(position, now), target, now, ticks);
  }

  void stopSlide() {
    slide = null;
  }

  void turn(double degrees, double ticks) {
    double target = (turn != null ? turn.to[0] : turned) + degrees;
    if (ticks <= 0) {
      turned = target;
      turn = null;
      return;
    }
    turn = new Change(new double[] {turnedAt(now)}, new double[] {target}, now, ticks);
  }

  void grow(double target, double ticks) {
    if (ticks <= 0) {
      size = target;
      grow = null;
      return;
    }
    grow = new Change(new double[] {sizeAt(now)}, new double[] {target}, now, ticks);
  }

  void spin(double ticksPerTurn) {
    spun = spunAt(now) % 360;
    spinStart = now;
    spinLength = ticksPerTurn;
  }

  void bob(double height, double ticks) {
    bobHeight = height;
    bobLength = ticks;
    bobStart = now;
  }

  /** Stay as it is right now. */
  void stop() {
    turned = turnedAt(now);
    size = sizeAt(now);
    slide = null;
    turn = null;
    grow = null;
    spin(0);
    bob(0, 0);
  }

  /**
   * Let every change be over.
   *
   * @return where it ends
   */
  double[] finish(double[] position) {
    advance(remaining());
    double[] end = positionAt(position, now);
    settle();
    return end;
  }

  /** Forget the changes that are over. */
  void settle() {
    if (slide != null && slide.end() <= now) {
      slide = null;
    }
    if (turn != null && turn.end() <= now) {
      turned = turn.to[0];
      turn = null;
    }
    if (grow != null && grow.end() <= now) {
      size = grow.to[0];
      grow = null;
    }
  }

  // ==========================================
  // State
  // ==========================================

  double[] positionAt(double[] position, double time) {
    return slide != null ? slide.at(time) : position;
  }

  double turnedAt(double time) {
    return turn != null ? turn.at(time)[0] : turned;
  }

  double sizeAt(double time) {
    return grow != null ? grow.at(time)[0] : size;
  }

  double spunAt(double time) {
    return spinLength != 0 ? spun + 360 * (time - spinStart) / spinLength : spun;
  }

  double bobAt(double time) {
    return bobLength != 0 ? bobHeight * Math.sin(2 * Math.PI * (time - bobStart) / bobLength) : 0;
  }

  double bobHeight() {
    return bobLength != 0 ? Math.abs(bobHeight) : 0;
  }

  boolean isSliding() {
    return slide != null;
  }

  /** Whether a slide, turn or change of size is not over yet. */
  boolean isChanging() {
    return slide != null || turn != null || grow != null;
  }

  boolean isEndless() {
    return spinLength != 0 || bobLength != 0;
  }

  /** Ticks until the last change is over. */
  double remaining() {
    double end = now;
    for (Change change : new Change[] {slide, turn, grow}) {
      end = change != null ? Math.max(end, change.end()) : end;
    }
    return end - now;
  }

  /**
   * How long players' games can move it in a straight line until they need the next point.
   *
   * @param radius how far the farthest part is from the axis it spins around
   * @return ticks, or 0 if it stands still
   */
  int interval(double radius) {
    double ticks = Double.MAX_VALUE;
    if (spinLength != 0) {
      double degrees =
          radius > TOLERANCE ? 2 * Math.toDegrees(Math.acos(1 - TOLERANCE / radius)) : 90;
      ticks = Math.abs(spinLength) * Math.min(degrees, 90) / 360;
    }
    if (bobLength != 0) {
      ticks = Math.min(ticks, Math.min(8, bobLength / 10));
    }
    for (Change change : new Change[] {slide, turn, grow}) {
      if (change != null) {
        ticks = Math.min(ticks, Math.clamp(change.length / 12, 2, 10));
        ticks = Math.min(ticks, Math.ceil(change.end() - now));
      }
    }
    return ticks == Double.MAX_VALUE ? 0 : (int) Math.clamp(ticks, 1, LONGEST);
  }
}
