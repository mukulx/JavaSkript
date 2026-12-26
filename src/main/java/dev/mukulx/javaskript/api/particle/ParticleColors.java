package dev.mukulx.javaskript.api.particle;

import java.util.Locale;
import java.util.Map;
import org.bukkit.Color;

/** Colors by name or as {@code #rgb}, {@code #rrggbb} and {@code #aarrggbb}. */
final class ParticleColors {

  private static final int WHEEL = 64;
  private static final Color[] RAINBOW = new Color[WHEEL];

  private static final Map<String, Color> NAMES =
      Map.ofEntries(
          Map.entry("white", Color.WHITE),
          Map.entry("silver", Color.SILVER),
          Map.entry("gray", Color.GRAY),
          Map.entry("grey", Color.GRAY),
          Map.entry("black", Color.BLACK),
          Map.entry("red", Color.RED),
          Map.entry("maroon", Color.MAROON),
          Map.entry("yellow", Color.YELLOW),
          Map.entry("olive", Color.OLIVE),
          Map.entry("lime", Color.LIME),
          Map.entry("green", Color.GREEN),
          Map.entry("aqua", Color.AQUA),
          Map.entry("cyan", Color.AQUA),
          Map.entry("teal", Color.TEAL),
          Map.entry("blue", Color.BLUE),
          Map.entry("navy", Color.NAVY),
          Map.entry("magenta", Color.FUCHSIA),
          Map.entry("fuchsia", Color.FUCHSIA),
          Map.entry("purple", Color.PURPLE),
          Map.entry("orange", Color.ORANGE),
          Map.entry("gold", Color.fromRGB(0xFFAA00)),
          Map.entry("pink", Color.fromRGB(0xFF69B4)),
          Map.entry("brown", Color.fromRGB(0x8B4513)));

  static {
    for (int i = 0; i < WHEEL; i++) {
      double hue = i * 6.0 / WHEEL;
      RAINBOW[i] = Color.fromRGB(channel(hue + 2), channel(hue), channel(hue + 4));
    }
  }

  private ParticleColors() {}

  private static int channel(double hue) {
    double h = hue % 6;
    double value = h < 1 ? h : h < 3 ? 1 : h < 4 ? 4 - h : 0;
    return (int) Math.round(value * 255);
  }

  /** A color of the rainbow; 0 and 1 are the same red. */
  static Color rainbow(double position) {
    return RAINBOW[Math.floorMod((int) Math.floor(position * WHEEL), WHEEL)];
  }

  /** The color, or null if this is none. */
  static Color find(String text) {
    if (text == null) {
      return null;
    }
    String value = text.trim().toLowerCase(Locale.ROOT);
    if (!value.startsWith("#")) {
      return NAMES.get(value);
    }
    String hex = value.substring(1);
    if (!hex.matches("[0-9a-f]+")) {
      return null;
    }
    return switch (hex.length()) {
      case 3 -> Color.fromRGB(Integer.parseInt(hex.replaceAll("(.)", "$1$1"), 16));
      case 6 -> Color.fromRGB(Integer.parseInt(hex, 16));
      case 8 -> Color.fromARGB((int) Long.parseLong(hex, 16));
      default -> null;
    };
  }

  static Color parse(String text) {
    Color color = find(text);
    if (color == null) {
      throw new IllegalArgumentException(
          "'" + text + "' is not a color. Use a name like red or a code like #ff8800");
    }
    return color;
  }
}
