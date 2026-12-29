package dev.mukulx.javaskript.api;

import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;

/**
 * Text from players that is shown exactly as typed, never read as colors, tags or buttons.
 *
 * <p>A safe value is an ordinary String for every place that reads MiniMessage or {@code &} colors:
 * messages, titles, items, menus, sidebars, holograms, dialogs and so on.
 */
public final class SafeText {

  // Characters with a meaning in formatted text travel as Unicode noncharacters, which no font,
  // keyboard or glyph uses, and are put back after the text was parsed.
  private static final String SPECIAL = "<>&§\\'\":{}%#/\n\r ";
  private static final char FIRST = '\uFDD0';

  /** In front of every value, so that a {@code &} or {@code <} before it does not join with it. */
  private static final char START = '\uFDEF';

  private SafeText() {}

  /** This value as text that formatting never reads. A player becomes the name. */
  public static String of(Object value) {
    String text =
        switch (value) {
          case ComponentLike component ->
              PlainTextComponentSerializer.plainText().serialize(component.asComponent());
          case OfflinePlayer player -> String.valueOf(player.getName());
          case CommandSender sender -> sender.getName();
          case null, default -> String.valueOf(value);
        };
    if (text.isEmpty()) {
      return text;
    }
    StringBuilder safe = new StringBuilder(text.length() + 1).append(START);
    for (int i = 0; i < text.length(); i++) {
      char letter = text.charAt(i);
      int special = SPECIAL.indexOf(letter);
      safe.append(special < 0 ? letter : (char) (FIRST + special));
    }
    return safe.toString();
  }

  /**
   * Put values into the {@code {name}} places of a text. The text may have formatting, the values
   * are shown as they are.
   *
   * @param values names and values in turn, e.g. {@code "home", typed, "count", 3}
   */
  public static String fill(String text, Object... values) {
    if (values.length % 2 != 0) {
      throw new IllegalArgumentException(
          "Every name needs a value, e.g. \"home\", typed. Got " + values.length + " arguments");
    }
    if (text == null || values.length == 0) {
      return text;
    }
    StringBuilder filled = new StringBuilder(text.length() + 32);
    int copied = 0;
    int open = text.indexOf('{');
    while (open >= 0) {
      int close = text.indexOf('}', open);
      if (close < 0) {
        break;
      }
      int value = find(text, open + 1, close, values);
      if (value >= 0) {
        filled.append(text, copied, open).append(of(values[value]));
        copied = close + 1;
        open = text.indexOf('{', copied);
      } else {
        open = text.indexOf('{', open + 1);
      }
    }
    return filled.append(text, copied, text.length()).toString();
  }

  private static int find(String text, int from, int to, Object[] values) {
    for (int i = 0; i < values.length; i += 2) {
      String name = String.valueOf(values[i]);
      if (name.length() == to - from && text.startsWith(name, from)) {
        return i + 1;
      }
    }
    return -1;
  }

  /** Whether a safe value is part of this text. */
  public static boolean isIn(String text) {
    return text.indexOf(START) >= 0;
  }

  /** The text as it was typed, for places that do not read formatting. */
  public static String plain(String text) {
    // Not by the first character of a value: a gradient turns every letter into a text of its own
    if (text.chars().noneMatch(letter -> letter >= FIRST && letter <= START)) {
      return text;
    }
    StringBuilder plain = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char letter = text.charAt(i);
      int special = letter - FIRST;
      if (special >= 0 && special < SPECIAL.length()) {
        plain.append(SPECIAL.charAt(special));
      } else if (letter != START) {
        plain.append(letter);
      }
    }
    return plain.toString();
  }
}
