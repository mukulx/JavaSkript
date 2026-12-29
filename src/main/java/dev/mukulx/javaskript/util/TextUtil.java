package dev.mukulx.javaskript.util;

import dev.mukulx.javaskript.api.Icon;
import dev.mukulx.javaskript.api.SafeText;
import dev.mukulx.javaskript.api.resourcepack.PackText;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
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
  private static final Remembered MINI = new Remembered(TextUtil::deserialize);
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
      // Texts with values of players rarely come twice, and would push the others out
      if (text.length() > LONGEST || SafeText.isIn(text)) {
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

  // The names of the actions belong to other types since Adventure 5, which Minecraft 26 has
  private static final Object RUN_COMMAND = ClickEvent.runCommand("/").action();
  private static final Object SUGGEST_COMMAND = ClickEvent.suggestCommand("/").action();
  private static final Object COPY = ClickEvent.copyToClipboard("a").action();
  private static final Object OPEN_URL = ClickEvent.openUrl("https://example.com").action();

  private static final Pattern NOT_IN_COMMANDS = Pattern.compile("[§\\x00-\\x1F\\x7F]");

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
    Component parsed = LEGACY_AMPERSAND.deserialize(input.replace('§', '&'));
    return SafeText.isIn(input) ? showSafeText(parsed) : parsed;
  }

  /** Put back what {@link SafeText} replaced, now that nothing reads the text as formatting. */
  public static Component showSafeText(Component parsed) {
    Component shown =
        switch (parsed) {
          case TextComponent text -> text.content(SafeText.plain(text.content()));
          case TranslatableComponent text when !text.arguments().isEmpty() -> {
            List<TranslationArgument> arguments = new ArrayList<>();
            for (TranslationArgument argument : text.arguments()) {
              arguments.add(
                  argument.value() instanceof Component value
                      ? TranslationArgument.component(showSafeText(value))
                      : argument);
            }
            yield text.arguments(arguments);
          }
          default -> parsed;
        };
    if (shown.insertion() != null) {
      shown = shown.insertion(SafeText.plain(shown.insertion()));
    }
    if (shown.clickEvent() != null) {
      shown = shown.clickEvent(showSafeText(shown.clickEvent()));
    }
    HoverEvent<?> hover = shown.hoverEvent();
    if (hover != null && hover.value() instanceof Component text) {
      shown = shown.hoverEvent(HoverEvent.showText(showSafeText(text)));
    } else if (hover != null
        && hover.value() instanceof HoverEvent.ShowEntity entity
        && entity.name() != null) {
      shown = shown.hoverEvent(HoverEvent.showEntity(entity.name(showSafeText(entity.name()))));
    }
    if (!shown.children().isEmpty()) {
      List<Component> children = new ArrayList<>(shown.children().size());
      for (Component child : shown.children()) {
        children.add(showSafeText(child));
      }
      shown = shown.children(children);
    }
    return shown;
  }

  private static ClickEvent showSafeText(ClickEvent click) {
    if (!(click.payload() instanceof ClickEvent.Payload.Text text)
        || !SafeText.isIn(text.value())) {
      return click;
    }
    String value = SafeText.plain(text.value());
    Object action = click.action();
    if (action == COPY) {
      return ClickEvent.copyToClipboard(value);
    }
    if (action == OPEN_URL) {
      return link(value);
    }
    // The game refuses a whole message for one of these in a command
    value = NOT_IN_COMMANDS.matcher(value).replaceAll("");
    if (action == RUN_COMMAND) {
      return ClickEvent.runCommand(value);
    }
    return action == SUGGEST_COMMAND ? ClickEvent.suggestCommand(value) : null;
  }

  /** The game also refuses a message with a wrong link, so that one gets no link. */
  private static ClickEvent link(String address) {
    StringBuilder url = new StringBuilder();
    for (char letter : address.toCharArray()) {
      if (letter <= ' ' || "<>\"\\{}|^`".indexOf(letter) >= 0) {
        url.append(String.format("%%%02X", (int) letter));
      } else {
        url.append(letter);
      }
    }
    try {
      String scheme = URI.create(url.toString()).getScheme();
      return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)
          ? ClickEvent.openUrl(url.toString())
          : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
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
      return Component.text(SafeText.plain(input)).decoration(TextDecoration.ITALIC, false);
    }

    return FORMATTED.get(input);
  }

  private static Component deserialize(String input) {
    Component parsed = MINI_MESSAGE.deserialize(input);
    return SafeText.isIn(input) ? showSafeText(parsed).compact() : parsed;
  }

  private static Component format(String input) {
    Component comp;
    if (input.contains("<") && input.contains(">")) {
      try {
        comp = deserialize(input);
      } catch (Exception ignored) {
        comp = legacy(input);
      }
    } else {
      comp = legacy(input);
    }

    if (!comp.hasDecoration(TextDecoration.ITALIC)) {
      comp = comp.decoration(TextDecoration.ITALIC, false);
    }
    return comp;
  }
}
