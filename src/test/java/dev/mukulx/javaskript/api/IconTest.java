package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.mukulx.javaskript.util.TextUtil;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import net.kyori.adventure.text.object.SpriteObjectContents;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class IconTest {

  private static void assertPicture(Component icon, String atlas, String sprite) {
    ObjectComponent object = assertInstanceOf(ObjectComponent.class, icon);
    SpriteObjectContents contents = assertInstanceOf(SpriteObjectContents.class, object.contents());
    assertEquals(Key.key(atlas), contents.atlas());
    assertEquals(Key.key(sprite), contents.sprite());
  }

  @Test
  void findsItemsBlocksMobsEffectsAndSymbols() {
    assertPicture(Icon.of(Material.DIAMOND), "items", "item/diamond");
    assertPicture(Icon.of("minecraft:STONE"), "blocks", "block/stone");
    assertPicture(Icon.of("zombie"), "items", "item/zombie_spawn_egg");
    assertPicture(Icon.of("speed"), "gui", "mob_effect/speed");
    assertPicture(Icon.of("heart"), "gui", "hud/heart/full");
    assertEquals(Component.empty(), Icon.of("no_such_thing"));
  }

  @Test
  void keepsItsColorsInsideColoredText() {
    Component text = TextUtil.parse("<gold><icon:diamond> Gem");
    assertEquals(NamedTextColor.GOLD, text.color());
    assertEquals(NamedTextColor.WHITE, text.children().getFirst().color());
    assertEquals(TextColor.color(0x48B518), Icon.of(Material.OAK_LEAVES).color());
  }

  @Test
  void worksInTextWithNamespacesAndHeads() {
    assertPicture(TextUtil.parse("<icon:minecraft:diamond>"), "items", "item/diamond");
    ObjectComponent head =
        assertInstanceOf(ObjectComponent.class, TextUtil.parse("<icon:head:Steve>"));
    assertEquals("Steve", assertInstanceOf(PlayerHeadObjectContents.class, head.contents()).name());
  }

  @Test
  void anUnknownNameStaysVisible() {
    assertEquals(
        "<icon:dimond> x",
        PlainTextComponentSerializer.plainText().serialize(TextUtil.parse("<icon:dimond> x")));
  }

  @Test
  void refusesOtherThings() {
    assertThrows(IllegalArgumentException.class, () -> Icon.from(5));
    assertEquals(Component.empty(), Icon.from(null));
  }
}
