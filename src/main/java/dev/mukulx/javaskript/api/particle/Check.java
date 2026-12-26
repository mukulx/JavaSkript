package dev.mukulx.javaskript.api.particle;

/** Rejects values that would make the client draw nothing or crash, naming the option. */
final class Check {

  private Check() {}

  static double number(String name, double value) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("The " + name + " of a particle must be a number");
    }
    return value;
  }

  static double positive(String name, double value) {
    if (number(name, value) <= 0) {
      throw new IllegalArgumentException(
          "The " + name + " of a particle must be more than 0, not " + value);
    }
    return value;
  }

  static double notNegative(String name, double value) {
    if (number(name, value) < 0) {
      throw new IllegalArgumentException(
          "The " + name + " of a particle cannot be negative: " + value);
    }
    return value;
  }

  static int atLeast(String name, int min, int value) {
    if (value < min) {
      throw new IllegalArgumentException(
          "The " + name + " of a particle must be at least " + min + ", not " + value);
    }
    return value;
  }

  static <T> T given(String name, T value) {
    if (value == null) {
      throw new IllegalArgumentException("The " + name + " of a particle cannot be null");
    }
    return value;
  }
}
