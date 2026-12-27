package dev.mukulx.javaskript.api.resourcepack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.util.TextUtil;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PackTextTest {

  private static ResourcePack pack(String owner, int priority, Set<String> glyphs) {
    return new ResourcePack(
        owner + ":main",
        owner,
        "hash",
        null,
        null,
        priority,
        null,
        null,
        null,
        false,
        glyphs,
        TextEffect.BUILT_IN);
  }

  @AfterEach
  void tearDown() {
    PackText.use(List.of());
  }

  @Test
  void tagsWorkOnlyWhileAPackHasThem() {
    assertEquals("<fx:wave>hi", content(TextUtil.parse("<fx:wave>hi")));

    PackText.use(List.of(pack("a", 0, Set.of("coin")), pack("b", 0, Set.of("coin"))));

    Component coin = TextUtil.parse("<glyph:coin>");
    assertEquals(Key.key("b", "glyphs"), coin.font());
    assertEquals(Key.key("a", "glyphs"), TextUtil.parse("<glyph:a:coin>").font());
    assertEquals(
        PackText.effectColor("wave", NamedTextColor.RED),
        TextUtil.parse("<fx:wave:red>hi").color());
    // The text was remembered as unknown before; that must be forgotten
    assertEquals("hi", content(TextUtil.parse("<fx:wave>hi")));

    PackText.use(List.of());
    assertNull(TextUtil.parse("<glyph:coin>").font());
  }

  @Test
  void effectColorsStayCloseAndNeverEqualAPlainColor() {
    for (NamedTextColor color : NamedTextColor.NAMES.values()) {
      for (TextEffect effect : TextEffect.BUILT_IN) {
        TextColor marked = PackText.effectColor(effect.name(), color);
        assertNotEquals(color.value(), marked.value());
        assertTrue(Math.abs(color.red() - marked.red()) <= 7);
        assertTrue(Math.abs(color.green() - marked.green()) <= 7);
        assertTrue(Math.abs(color.blue() - marked.blue()) <= 7);
        // The shader reads the same id from both
        ShadowColor shadow = PackText.effectShadow(effect.name(), color);
        int id = PackText.effectId(effect.name());
        assertEquals(id, id(marked.red(), marked.green(), marked.blue(), color, 1));
        assertEquals(id, id(shadow.red(), shadow.green(), shadow.blue(), color, 4));
      }
    }
  }

  private static int id(int red, int green, int blue, TextColor base, int divisor) {
    return (red ^ base.red() / divisor) << 6
        | (green ^ base.green() / divisor) << 3
        | (blue ^ base.blue() / divisor);
  }

  @Test
  void idsAreUnique() {
    Set<Integer> ids = new HashSet<>();
    Set<Character> chars = new HashSet<>();
    for (int i = 0; i < 200; i++) {
      assertTrue(ids.add(PackText.effectId("unique" + i)));
      assertTrue(chars.add(PackText.glyphChar("n", "unique" + i)));
    }
  }

  @Test
  void brokenEffectsAreRejected() {
    for (String glsl :
        List.of(
            "color.r = 1.0",
            "if (true) { color.r = 1.0;",
            "color.r = 1.0;)",
            "#define X\n;",
            "/* color.r = 1.0;",
            "")) {
      assertThrows(IllegalArgumentException.class, () -> new TextEffect("x", glsl, null), glsl);
    }
  }

  private static String content(Component text) {
    return ((TextComponent) text).content();
  }
}
