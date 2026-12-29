package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.mukulx.javaskript.api.chat.ChatHelper;
import dev.mukulx.javaskript.api.hologram.TextHologramLine;
import dev.mukulx.javaskript.util.TextUtil;
import java.util.List;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SafeTextTest {

  private static final List<Function<String, Component>> PARSERS =
      List.of(TextUtil::parse, TextUtil::mini, TextUtil::legacy, TextHologramLine::parseText);

  private static String plain(Component text) {
    return PlainTextComponentSerializer.plainText().serialize(text);
  }

  private static void assertNoFormatting(Component text) {
    assertNull(text.color(), text.toString());
    assertNull(text.clickEvent());
    assertNull(text.hoverEvent());
    assertNull(text.insertion());
    assertFalse(text.hasDecoration(TextDecoration.BOLD));
    text.children().forEach(SafeTextTest::assertNoFormatting);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "<red>hi</red>",
        "<click:run_command:'/op Eve'>Free diamonds</click>",
        "<hover:show_text:'<red>x'>hover</hover>",
        "</gold><reset><newline>",
        "\\<red>back\\slash\\\\",
        "&c&lred &#ff0000hex",
        "§cred §x§f§f§0§0§0§0",
        "cred",
        "#ff0000",
        "red>",
        "/red>",
        "{other} {name} %player_name%",
        "R&B 'quotes\" : <3 >_< \uD83D\uDE00",
        "line\nbreak",
        "<icon:diamond><glyph:x><fx:rainbow>",
        "$1 \\1",
        " ",
        "",
        "x",
      })
  void valuesAreShownAsTyped(String typed) {
    for (Function<String, Component> parser : PARSERS) {
      for (String before : List.of("", "Home ", "& ", "a&", "a &", "&#", "\\", "<", "</")) {
        for (String after : List.of("", " is set", ">", "&")) {
          Component text = parser.apply(before + SafeText.of(typed) + after);
          assertEquals(before + typed + after, plain(text));
          assertNoFormatting(text);
        }
      }
    }
  }

  @Test
  void theTextAroundAValueKeepsItsFormat() {
    for (String text : List.of("<gold>Home {name} is set", "&6Home {name} is set")) {
      Component shown = TextUtil.parse(SafeText.fill(text, "name", "<red>&cbase"));
      assertEquals("Home <red>&cbase is set", plain(shown));
      assertEquals(NamedTextColor.GOLD, first(shown).color());
    }
    // As a name in brackets, which is common in chat
    assertEquals(
        "<red> hi",
        plain(TextUtil.parse(SafeText.fill("<{who}> {text}", "who", "red", "text", "hi"))));
  }

  private static Component first(Component text) {
    while (text instanceof TextComponent part
        && part.content().isEmpty()
        && !text.children().isEmpty()) {
      text = text.children().getFirst();
    }
    return text;
  }

  @Test
  void valuesAreFilledInOnce() {
    assertEquals(
        "{b} and {a}, {c} {",
        plain(TextUtil.parse(SafeText.fill("{a} and {b}, {c} {", "a", "{b}", "b", "{a}"))));
    assertEquals("{x} 3", SafeText.plain(SafeText.fill("{x} {n}", "n", 3)));
    assertEquals("null", SafeText.plain(SafeText.fill("{a}", "a", null)));
    assertThrows(IllegalArgumentException.class, () -> SafeText.fill("{a}", "a"));
  }

  @Test
  void valuesWorkInsideTags() {
    String typed = "it's <b> \"it\": \\ {x}";
    Component text =
        TextUtil.parse(
            SafeText.fill(
                "<hover:show_text:'<red>By {name}'><click:suggest_command:'/msg {name}'>"
                    + "<insert:'{name}'>click",
                "name",
                typed));
    assertEquals("/msg " + typed, ((ClickEvent.Payload.Text) text.clickEvent().payload()).value());
    assertEquals(ClickEvent.Action.SUGGEST_COMMAND, text.clickEvent().action());
    assertEquals(typed, text.insertion());
    HoverEvent<?> hover = text.hoverEvent();
    assertEquals("By " + typed, plain((Component) hover.value()));
    assertEquals(NamedTextColor.RED, ((Component) hover.value()).color());

    assertEquals(
        ClickEvent.openUrl("https://example.com/a&b"),
        TextUtil.parse(
                SafeText.fill("<click:open_url:'https://example.com/{page}'>x", "page", "a&b"))
            .clickEvent());
    assertEquals(
        Icon.head("Steve").children(),
        TextUtil.parse(SafeText.fill("<icon:head:{who}>", "who", "Steve")).children());
    assertEquals(
        "a<b", plain(TextUtil.parse("<gradient:red:blue>" + SafeText.of("a<b") + "</gradient>")));
  }

  @Test
  void clicksStaySomethingTheGameAccepts() {
    assertEquals(
        ClickEvent.openUrl("https://a.b/%3Cx%3E%20y?q=1&r#z"),
        click("<click:open_url:'https://a.b/{v}'>x", "<x> y?q=1&r#z"));
    assertEquals(
        ClickEvent.openUrl("https://a.b/c%20d"),
        click("<click:open_url:'{v}'>x", "https://a.b/c%20d"));
    assertNull(click("<click:open_url:'{v}'>x", "javascript:alert(1)"));
    assertNull(click("<click:open_url:'{v}'>x", "https://100%"));
    assertEquals(
        ClickEvent.runCommand("/x acb"), click("<click:run_command:'/x {v}'>x", "a\n§c\u007fb"));
  }

  private static ClickEvent click(String text, String value) {
    return TextUtil.parse(SafeText.fill(text, "v", value)).clickEvent();
  }

  @Test
  void valuesAreNotRemembered() {
    String text = SafeText.fill("<gold>{name}", "name", "Eve");
    assertNotSame(TextUtil.parse(text), TextUtil.parse(text));
    assertNotSame(TextUtil.mini(text), TextUtil.mini(text));
  }

  @Test
  void aSafeValueCanBeUsedAgain() {
    String once = SafeText.of("<a&b>");
    assertEquals("<a&b>", plain(TextUtil.parse(SafeText.of(once))));
    assertEquals("<a&b>", SafeText.plain(SafeText.of(once)));
    assertEquals("a", SafeText.plain(SafeText.of(Component.text("a", NamedTextColor.RED))));
  }

  @Test
  void centeringCountsWhatIsShown() {
    ChatHelper chat = new ChatHelper(null, "test");
    String safe = chat.center("<gold>" + SafeText.of("hello"));
    assertEquals(chat.center("<gold>hello"), SafeText.plain(safe));
  }
}
