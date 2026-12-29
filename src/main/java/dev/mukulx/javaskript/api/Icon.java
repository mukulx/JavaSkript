package dev.mukulx.javaskript.api;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Properties;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;

/**
 * Small pictures inside text, without a resource pack: items, mobs, potion effects, player faces
 * and a few interface symbols.
 *
 * <p>In text they are written {@code <icon:diamond>}, {@code <icon:zombie>}, {@code <icon:speed>},
 * {@code <icon:heart>} or {@code <icon:head:Steve>}.
 */
public final class Icon {

  /** The {@code <icon:...>} tag. An unknown name stays visible as written. */
  public static final TagResolver TAG = TagResolver.resolver("icon", Icon::tag);

  private static final Properties PICTURES = load();

  private Icon() {}

  /** The icon with this name, or empty text if there is none. */
  public static Component of(String name) {
    Component icon = find(name);
    return icon != null ? icon : Component.empty();
  }

  public static Component of(Material material) {
    return material != null ? of(material.getKey().value()) : Component.empty();
  }

  /** The face of a player. */
  public static Component of(OfflinePlayer player) {
    return player != null ? head(ObjectContents.playerHead(player)) : Component.empty();
  }

  /** The icon of a {@link Material}, {@link ItemStack}, player, name or finished text. */
  public static Component from(Object icon) {
    return switch (icon) {
      case null -> Component.empty();
      case ComponentLike text -> text.asComponent();
      case Material material -> of(material);
      case ItemStack item -> of(item.getType());
      case OfflinePlayer player -> of(player);
      case String name -> of(name);
      default ->
          throw new IllegalArgumentException(
              "An icon must be a Material, ItemStack, player, name or Component, not "
                  + icon.getClass().getName());
    };
  }

  /** The face of the player with this name. */
  public static Component head(String playerName) {
    return head(ObjectContents.playerHead(playerName));
  }

  private static Component head(ObjectContents head) {
    return Component.object(head).color(NamedTextColor.WHITE);
  }

  private static Component find(String name) {
    if (name == null) {
      return null;
    }
    String key = name.toLowerCase(Locale.ROOT);
    if (key.startsWith("minecraft:")) {
      key = key.substring("minecraft:".length());
    }
    if (key.equals("player_head")) {
      return head(ObjectContents.playerHead().build());
    }
    String picture = PICTURES.getProperty(key);
    if (picture == null) {
      picture = PICTURES.getProperty(key + "_spawn_egg");
    }
    if (picture == null) {
      return null;
    }
    int hash = picture.indexOf('#');
    String path = hash < 0 ? picture : picture.substring(0, hash);
    // The game paints icons in the color of the text around them, so each needs its own
    TextColor color =
        hash < 0 ? NamedTextColor.WHITE : TextColor.fromHexString(picture.substring(hash));
    return Component.object(ObjectContents.sprite(atlas(path), Key.key("minecraft", path)))
        .color(color);
  }

  private static Key atlas(String path) {
    if (path.startsWith("item/")) {
      return Key.key("minecraft", "items");
    }
    return Key.key("minecraft", path.startsWith("block/") ? "blocks" : "gui");
  }

  private static Tag tag(ArgumentQueue arguments, Context context) {
    String name = arguments.popOr("An icon needs a name").value();
    if (arguments.hasNext()) {
      String second = arguments.pop().value();
      if (name.equals("head")) {
        return Tag.selfClosingInserting(head(SafeText.plain(second)));
      }
      name = name + ':' + second;
    }
    Component icon = find(name);
    if (icon == null) {
      throw context.newException("There is no icon named " + name);
    }
    return Tag.selfClosingInserting(icon);
  }

  private static Properties load() {
    Properties pictures = new Properties();
    try (InputStream file = Icon.class.getResourceAsStream("/icons.properties")) {
      if (file != null) {
        pictures.load(file);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return pictures;
  }
}
