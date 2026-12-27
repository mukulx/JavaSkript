package dev.mukulx.javaskript.api.resourcepack;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An animated look for text, written {@code <fx:name>text</fx>} or {@code <fx:name:red>}. Effects
 * of all packs are put into one shader, so they never replace each other.
 *
 * <p>Both parts are a few GLSL statements. They can read {@code vec2 position} (in text pixels),
 * {@code float time} (in seconds), {@code vec3 hsv(vec3)} and {@code float random(float)}.
 *
 * @param color changes {@code vec4 color}, e.g. {@code color.rgb *= 0.5;}; empty for none
 * @param motion changes {@code vec2 offset} in text pixels and can also read {@code float letter},
 *     e.g. {@code offset.y += sin(time * 5.0 + position.x * 0.15);}; empty for none
 */
public record TextEffect(String name, String color, String motion) {

  private static final Pattern NAME = Pattern.compile("[a-z0-9_-]+");

  /** {@code rainbow}, {@code wave}, {@code shake}, {@code pulse} and {@code shimmer}. */
  public static final List<TextEffect> BUILT_IN =
      List.of(
          new TextEffect(
              "rainbow",
              "color.rgb = hsv(vec3(fract(position.x * 0.005 - time * 0.3), 0.7, 1.0));",
              ""),
          new TextEffect("wave", "", "offset.y += sin(time * 5.0 + position.x * 0.15) * 1.5;"),
          new TextEffect(
              "shake",
              "",
              "float beat = floor(time * 20.0);"
                  + " offset += vec2(random(letter + beat), random(letter + beat + 0.5)) - 0.5;"),
          new TextEffect("pulse", "color.rgb *= 0.7 + 0.3 * sin(time * 4.0);", ""),
          new TextEffect(
              "shimmer",
              "color.rgb = mix(color.rgb, vec3(1.0),"
                  + " pow(max(0.0, sin(position.x * 0.05 - time * 3.0)), 16.0));",
              ""));

  public TextEffect {
    if (name == null || !NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "Invalid text effect name '" + name + "': use lower-case letters, digits, '_' or '-'");
    }
    color = check(name, color);
    motion = check(name, motion);
    if (color.isEmpty() && motion.isEmpty()) {
      throw new IllegalArgumentException("Text effect '" + name + "' does nothing");
    }
  }

  /**
   * Finds the mistakes that would break the text of every player, because all effects share one
   * shader. Only the game can check the rest.
   */
  private static String check(String name, String glsl) {
    String code = Objects.requireNonNullElse(glsl, "").strip();
    if (code.isEmpty()) {
      return code;
    }
    String bare = code.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ").strip();
    if (bare.contains("#") || bare.contains("/*")) {
      throw new IllegalArgumentException(
          "Text effect '" + name + "' cannot use '#' lines or an unclosed comment");
    }
    StringBuilder open = new StringBuilder();
    for (char c : bare.toCharArray()) {
      int kind = "({[".indexOf(c);
      if (kind >= 0) {
        open.append(")}]".charAt(kind));
      } else if (")}]".indexOf(c) >= 0) {
        int last = open.length() - 1;
        if (last < 0 || open.charAt(last) != c) {
          throw new IllegalArgumentException("Text effect '" + name + "' has an extra '" + c + "'");
        }
        open.setLength(last);
      }
    }
    if (!open.isEmpty()) {
      throw new IllegalArgumentException(
          "Text effect '" + name + "' is missing a '" + open.charAt(open.length() - 1) + "'");
    }
    if (!bare.endsWith(";") && !bare.endsWith("}")) {
      throw new IllegalArgumentException("Text effect '" + name + "' must end with ';'");
    }
    return code;
  }
}
