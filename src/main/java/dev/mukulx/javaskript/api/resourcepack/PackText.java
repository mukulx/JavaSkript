package dev.mukulx.javaskript.api.resourcepack;

import dev.mukulx.javaskript.util.TextUtil;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * The {@code <glyph:name>} and {@code <fx:name>} tags: pictures and text effects from resource
 * packs. A name that no pack has stays visible as written.
 *
 * <p>The shader recognises an effect by the text's color. An effect color is one of 64 base colors
 * (0, 85, 170 or 255 per channel) with the effect's id in the lowest 3 bits of each channel, so
 * players without the pack see practically the base color. The text's shadow carries the same id.
 */
public final class PackText {

  public static final TagResolver TAGS =
      TagResolver.resolver(
          TagResolver.resolver("glyph", PackText::glyphTag),
          TagResolver.resolver("fx", PackText::effectTag));

  /**
   * Ids that change all three channels, but not equally: a gradient passing a base color, or a
   * shade of gray, then never looks like an effect by accident.
   */
  private static final int[] EFFECT_IDS =
      IntStream.range(1, 512)
          .filter(id -> id >> 6 != 0 && (id >> 3 & 7) != 0 && (id & 7) != 0 && id % 73 != 0)
          .toArray();

  private static final int FIRST_GLYPH = 0xE000;
  private static final int GLYPHS = 0xF8FF - FIRST_GLYPH + 1;

  // Never given back, so text that is already shown keeps its meaning
  private static final IdPool effectIds = new IdPool(EFFECT_IDS.length, "text effects");
  private static final IdPool glyphIds = new IdPool(GLYPHS, "glyphs");

  private static volatile Map<String, Component> glyphs = Map.of();
  private static volatile Set<String> effects = Set.of();

  private PackText() {}

  /** Names of the text effects that can be used right now. */
  public static Set<String> effectNames() {
    return effects;
  }

  /** The names that {@code <glyph:...>} knows right now. */
  public static Set<String> glyphNames() {
    return new TreeSet<>(glyphs.keySet());
  }

  /** Use the glyphs and effects of these packs, lowest priority first. */
  static void use(List<ResourcePack> packs) {
    Map<String, Component> newGlyphs = new HashMap<>();
    Set<String> newEffects = new TreeSet<>();
    for (ResourcePack pack : packs) {
      for (String name : pack.glyphs()) {
        Component glyph = glyph(pack.getNamespace(), name);
        newGlyphs.put(name, glyph);
        newGlyphs.put(pack.getNamespace() + ":" + name, glyph);
      }
      pack.effects().forEach(effect -> newEffects.add(effect.name()));
    }
    if (!newGlyphs.equals(glyphs) || !newEffects.equals(effects)) {
      glyphs = Map.copyOf(newGlyphs);
      effects = Collections.unmodifiableSet(newEffects);
      TextUtil.forgetParsed();
    }
  }

  static Component glyph(String namespace, String name) {
    return Component.text(String.valueOf(glyphChar(namespace, name)))
        .font(Key.key(namespace, "glyphs"))
        .color(NamedTextColor.WHITE);
  }

  /** The character of a glyph; the same after a restart unless two names clash. */
  static char glyphChar(String namespace, String name) {
    return (char) (FIRST_GLYPH + glyphIds.allocate(namespace + ":" + name));
  }

  static int effectId(String name) {
    return EFFECT_IDS[effectIds.allocate(name)];
  }

  private static final class IdPool {
    private final Map<String, Integer> ids = new HashMap<>();
    private final BitSet used;
    private final int size;
    private final String what;

    private IdPool(int size, String what) {
      this.size = size;
      this.what = what;
      this.used = new BitSet(size);
    }

    private synchronized int allocate(String name) {
      Integer known = ids.get(name);
      if (known != null) {
        return known;
      }
      if (ids.size() >= size) {
        throw new IllegalStateException("There can be at most " + size + " " + what);
      }
      int id = used.nextClearBit(Math.floorMod(name.hashCode(), size));
      if (id >= size) {
        id = used.nextClearBit(0);
      }
      ids.put(name, id);
      used.set(id);
      return id;
    }
  }

  /**
   * The text color that turns an effect on, as close to {@code color} as the 64 base colors are.
   */
  static TextColor effectColor(String effect, TextColor color) {
    int id = effectId(effect);
    return TextColor.color(
        level(color.red()) * 85 ^ id >> 6,
        level(color.green()) * 85 ^ (id >> 3 & 7),
        level(color.blue()) * 85 ^ (id & 7));
  }

  static ShadowColor effectShadow(String effect, TextColor color) {
    int id = effectId(effect);
    return ShadowColor.shadowColor(
        level(color.red()) * 85 / 4 ^ id >> 6,
        level(color.green()) * 85 / 4 ^ (id >> 3 & 7),
        level(color.blue()) * 85 / 4 ^ (id & 7),
        255);
  }

  private static int level(int channel) {
    return Math.round(channel / 85f);
  }

  private static Tag glyphTag(ArgumentQueue arguments, Context context) {
    String name = arguments.popOr("A glyph needs a name").value();
    if (arguments.hasNext()) {
      name = name + ":" + arguments.pop().value();
    }
    Component glyph = glyphs.get(name);
    if (glyph == null) {
      throw context.newException("There is no glyph named " + name);
    }
    return Tag.selfClosingInserting(glyph);
  }

  private static Tag effectTag(ArgumentQueue arguments, Context context) {
    String name = arguments.popOr("A text effect needs a name").value();
    if (!effects.contains(name)) {
      throw context.newException("There is no text effect named " + name);
    }
    TextColor color = NamedTextColor.WHITE;
    if (arguments.hasNext()) {
      String wanted = arguments.pop().value();
      color =
          wanted.startsWith("#")
              ? TextColor.fromHexString(wanted)
              : NamedTextColor.NAMES.value(wanted);
      if (color == null) {
        throw context.newException("There is no color named " + wanted);
      }
    }
    return Tag.styling(effectColor(name, color), effectShadow(name, color));
  }
}
