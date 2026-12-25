package dev.mukulx.javaskript.api.dialog;

import java.util.Map;

/**
 * What a player filled in on a {@link Form}. The values are already checked against the inputs: a
 * slider is within its range, a choice is one of its options.
 */
public final class Answers {

  private final Map<String, Object> values;
  private String retry;

  Answers(Map<String, Object> values) {
    this.values = values;
  }

  /** The text of a field or the chosen option. Never null. */
  public String text(String key) {
    return String.valueOf(value(key)).strip();
  }

  /** The value of a toggle. */
  public boolean bool(String key) {
    return value(key) instanceof Boolean on ? on : Boolean.parseBoolean(text(key));
  }

  /** A slider or a number typed as text, or 0 if it is not a number. */
  public double number(String key) {
    return number(key, 0);
  }

  public double number(String key, double fallback) {
    if (value(key) instanceof Number number) {
      return number.doubleValue();
    }
    try {
      double number = Double.parseDouble(text(key).replace(',', '.'));
      return Double.isFinite(number) ? number : fallback;
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  /** A whole number, or 0 if it is not a number. */
  public int whole(String key) {
    return whole(key, 0);
  }

  public int whole(String key, int fallback) {
    return (int) Math.round(number(key, fallback));
  }

  /** Show the form again with everything the player typed and this message on top. */
  public void retry(String message) {
    this.retry = message != null ? message : "";
  }

  String retryMessage() {
    return retry;
  }

  private Object value(String key) {
    Object value = values.get(key);
    if (value == null) {
      throw new IllegalArgumentException(
          "The form has no input named '" + key + "', only " + values.keySet());
    }
    return value;
  }
}
