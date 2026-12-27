package dev.mukulx.javaskript.api.dialog;

import io.papermc.paper.dialog.DialogResponseView;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * What a player filled in on a {@link Form} or before joining. The values are already checked
 * against the inputs: a slider is within its range, a choice is one of its options.
 */
public final class Answers {

  private final Map<String, Object> values;
  // For a dialog whose inputs are not known; both null otherwise
  private final DialogResponseView others;
  private final BiConsumer<String, Object> read;
  private String retry;

  Answers(Map<String, Object> values) {
    this(values, null, null);
  }

  /**
   * @param others what the client sent, for inputs that are not in the values
   * @param read is told about each of those that is read
   */
  Answers(Map<String, Object> values, DialogResponseView others, BiConsumer<String, Object> read) {
    this.values = values;
    this.others = others;
    this.read = read;
  }

  /** Whether there is an answer with this name. Reading one that is missing is an error. */
  public boolean has(String key) {
    return values.containsKey(key) || other(key) != null;
  }

  /** The text of a field or the chosen option. Never null. */
  public String text(String key) {
    return String.valueOf(value(key)).strip();
  }

  /** The value of a toggle. */
  public boolean bool(String key) {
    Object value = value(key);
    if (value instanceof Number number) {
      return number.doubleValue() != 0;
    }
    return value instanceof Boolean on ? on : Boolean.parseBoolean(text(key));
  }

  /** A slider or a number typed as text, or 0 if it is not a number. */
  public double number(String key) {
    return number(key, 0);
  }

  public double number(String key, double fallback) {
    Object value = value(key);
    if (value instanceof Number number) {
      return number.doubleValue();
    }
    if (value instanceof Boolean on) {
      return on ? 1 : 0;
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
      value = other(key);
      if (value != null) {
        read.accept(key, value);
      }
    }
    if (value == null) {
      throw new IllegalArgumentException(
          "There is no input named '" + key + "', only " + values.keySet());
    }
    return value;
  }

  private Object other(String key) {
    if (others == null) {
      return null;
    }
    String text = others.getText(key);
    if (text != null) {
      return text;
    }
    // Every number can be read as a toggle, and a toggle is sent as 0 or 1
    Float number = others.getFloat(key);
    return number != null && (number == 0 || number == 1) ? (Object) (number == 1) : number;
  }
}
