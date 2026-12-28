package dev.mukulx.javaskript.util;

import dev.mukulx.javaskript.api.Icon;
import dev.mukulx.javaskript.api.resourcepack.PackText;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * High-performance text and component parser supporting MiniMessage, legacy ampersand, section
 * symbol formatting, and zero-allocation plain-text fast paths.
 */
public final class TextUtil {

  private static final MiniMessage MINI_MESSAGE =
      MiniMessage.builder()
          .tags(TagResolver.resolver(TagResolver.standard(), Icon.TAG, PackText.TAGS))
          .build();
  private static final LegacyComponentSerializer LEGACY_AMPERSAND =
      LegacyComponentSerializer.builder().character('&').hexColors().build();

  // Scripts send the same few texts over and over, and parsing one takes many microseconds
  private static final Remembered MINI = new Remembered(MINI_MESSAGE::deserialize);
  private static final Remembered FORMATTED = new Remembered(TextUtil::format);

  /**
   * Recently parsed texts. Each text has two possible places, and a new one pushes the older one
   * out. Threads may overwrite each other, which only means that a text is parsed again.
   */
  static final class Remembered {
    private static final int PLACES = 2048; // a power of two
    private static final int LONGEST = 1000;

    private record Entry(String text, Component parsed) {}

    private volatile Entry[] entries = new Entry[PLACES];
    private final Function<String, Component> parser;

    Remembered(Function<String, Component> parser) {
      this.parser = parser;
    }

    Component get(String text) {
      if (text.length() > LONGEST) {
        return parser.apply(text);
      }
      // An in-flight parse can only write to the generation it started with.
      Entry[] entries = this.entries;
      int hash = text.hashCode();
      int place = (hash ^ hash >>> 16) & PLACES - 1;
      Entry entry = entries[place];
      if (entry != null && entry.text.equals(text)) {
        return entry.parsed;
      }
      Entry older = entries[place ^ 1];
      if (older != null && older.text.equals(text)) {
        return older.parsed;
      }
      Component parsed = parser.apply(text);
      if (entry != null) {
        entries[place ^ 1] = entry;
      }
      entries[place] = new Entry(text, parsed);
      return parsed;
    }

    void clear() {
      entries = new Entry[PLACES];
    }
  }

  private TextUtil() {}

  /** Parse MiniMessage. The result of recently used texts is remembered. */
  public static Component mini(String input) {
    return MINI.get(input);
  }

  /** Parse texts again when they are next used, because the tags that exist have changed. */
  public static void forgetParsed() {
    MINI.clear();
    FORMATTED.clear();
  }

  /** MiniMessage with the {@code <icon:...>}, {@code <glyph:...>} and {@code <fx:...>} tags. */
  public static MiniMessage miniMessage() {
    return MINI_MESSAGE;
  }

  /** Parse legacy colour codes only, written with either {@code &} or {@code §}. */
  public static Component legacy(String input) {
    if (input == null || input.isEmpty()) {
      return Component.empty();
    }
    return LEGACY_AMPERSAND.deserialize(input.replace('§', '&'));
  }

  /**
   * Parse formatted text with support for MiniMessage tags (<gold>, <bold>, <gradient:...>) and
   * legacy color codes (&a, &l). Default italics are disabled.
   *
   * @param input Raw text string
   * @return Formatted Adventure Component
   */
  public static Component parse(String input) {
    if (input == null || input.isEmpty()) {
      return Component.empty();
    }

    // Fast-path: return plain text component immediately if no formatting tags present
    if (!input.contains("<") && !input.contains("&") && !input.contains("§")) {
      return Component.text(input).decoration(TextDecoration.ITALIC, false);
    }

    return FORMATTED.get(input);
  }

  private static Component format(String input) {
    Component comp;
    if (input.contains("<") && input.contains(">")) {
      try {
        comp = MINI_MESSAGE.deserialize(input);
      } catch (Exception ignored) {
        comp = LEGACY_AMPERSAND.deserialize(input.replace('§', '&'));
      }
    } else {
      comp = LEGACY_AMPERSAND.deserialize(input.replace('§', '&'));
    }

    if (!comp.hasDecoration(TextDecoration.ITALIC)) {
      comp = comp.decoration(TextDecoration.ITALIC, false);
    }
    return comp;
  }
}
