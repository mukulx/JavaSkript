package dev.mukulx.javaskript.api.gui;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import io.papermc.paper.block.BlockPredicate;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.ItemAdventurePredicate;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.datacomponent.item.Tool;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.set.RegistryKeySet;
import io.papermc.paper.registry.set.RegistrySet;
import io.papermc.paper.registry.tag.TagKey;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.BlockType;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;

/** What {@link ItemBuilder} does with the data components of an item. */
final class ItemAbilities {

  private static final StackWalker CALLERS =
      StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

  // What each script was already told, so that an item made every tick does not fill the console
  private static final Map<ClassLoader, Set<String>> WARNED = new WeakHashMap<>();

  private ItemAbilities() {}

  // ==========================================
  // Components by name
  // ==========================================

  /** The component with this name, or null after a warning if this version has none. */
  static DataComponentType find(String name) {
    if (name == null) {
      throw new IllegalArgumentException("The name of an item component cannot be null");
    }
    NamespacedKey key = NamespacedKey.fromString(name.trim().toLowerCase(Locale.ROOT));
    DataComponentType type = key != null ? Registry.DATA_COMPONENT_TYPE.get(key) : null;
    if (type == null) {
      warn(
          "Minecraft "
              + Bukkit.getMinecraftVersion()
              + " has no item component '"
              + name
              + "', so items are made without it");
    }
    return type;
  }

  /** Set a component to a value written as in {@code /give}. */
  static void set(ItemStack item, String name, String value) {
    DataComponentType type = find(name);
    if (type == null) {
      return;
    }
    String text = "minecraft:stone[" + type.getKey() + "=" + value + "]";
    ItemStack read;
    try {
      read = Bukkit.getItemFactory().createItemStack(text);
    } catch (IllegalArgumentException e) {
      Throwable reason = e.getCause() != null ? e.getCause() : e;
      throw new IllegalArgumentException(
          "Cannot read the value of the item component '"
              + name
              + "': "
              // The rest points into a text that the script did not write
              + String.valueOf(reason.getMessage()).replaceFirst(" at position \\d+: .*", ""),
          e);
    }
    item.copyDataFrom(read, type::equals);
  }

  static void warn(String message) {
    ClassLoader script =
        CALLERS.walk(
            frames ->
                frames
                    .map(frame -> frame.getDeclaringClass().getClassLoader())
                    .filter(ScriptClassLoader.class::isInstance)
                    .findFirst()
                    .orElse(ItemAbilities.class.getClassLoader()));
    synchronized (WARNED) {
      if (!WARNED.computeIfAbsent(script, key -> new HashSet<>()).add(message)) {
        return;
      }
    }
    String name =
        CALLERS.walk(
            frames ->
                frames
                    .filter(frame -> frame.getDeclaringClass().getClassLoader() == script)
                    .filter(frame -> script instanceof ScriptClassLoader)
                    .findFirst()
                    .map(
                        frame ->
                            "[" + frame.getClassName() + ", line " + frame.getLineNumber() + "] ")
                    .orElse(""));
    JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
    Logger logger = plugin != null ? plugin.getLogger() : Logger.getLogger("JavaSkript");
    logger.warning(name + message);
  }

  // ==========================================
  // Changes to a part of a component
  // ==========================================

  /** Food alone only says how filling it is. */
  static void edible(ItemStack item) {
    if (!item.hasData(DataComponentTypes.CONSUMABLE)) {
      item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable());
    }
  }

  /** Change how an item is eaten or drunk, and keep the rest of it. */
  static void consumable(ItemStack item, Consumer<Consumable.Builder> change) {
    Consumable old = item.getData(DataComponentTypes.CONSUMABLE);
    Consumable.Builder builder = Consumable.consumable();
    if (old != null) {
      builder
          .consumeSeconds(old.consumeSeconds())
          .animation(old.animation())
          .hasConsumeParticles(old.hasConsumeParticles())
          .addEffects(old.consumeEffects());
      copy(old, Consumable.class, builder, Consumable.Builder.class, "sound");
    }
    change.accept(builder);
    item.setData(DataComponentTypes.CONSUMABLE, builder);
  }

  static void tooltip(ItemStack item, Boolean hidden, Collection<DataComponentType> more) {
    TooltipDisplay old = item.getData(DataComponentTypes.TOOLTIP_DISPLAY);
    TooltipDisplay.Builder builder = TooltipDisplay.tooltipDisplay();
    Set<DataComponentType> types = new HashSet<>(more);
    boolean hide = hidden != null && hidden;
    if (old != null) {
      types.addAll(old.hiddenComponents());
      hide = hidden != null ? hidden : old.hideTooltip();
      copy(old, TooltipDisplay.class, builder, TooltipDisplay.Builder.class, "splitLines");
    }
    item.setData(
        DataComponentTypes.TOOLTIP_DISPLAY, builder.hideTooltip(hide).hiddenComponents(types));
  }

  /** The first rule that fits a block counts, so new ones go before those the item has. */
  static void mines(ItemStack item, RegistryKeySet<BlockType> blocks, float speed) {
    Tool old = item.getData(DataComponentTypes.TOOL);
    Tool.Builder builder = Tool.tool().addRule(Tool.rule(blocks, speed, TriState.TRUE));
    if (old != null) {
      builder
          .addRules(old.rules())
          .defaultMiningSpeed(old.defaultMiningSpeed())
          .damagePerBlock(old.damagePerBlock())
          .canDestroyBlocksInCreative(old.canDestroyBlocksInCreative());
    }
    item.setData(DataComponentTypes.TOOL, builder);
  }

  static void allow(
      ItemStack item,
      DataComponentType.Valued<ItemAdventurePredicate> action,
      RegistryKeySet<BlockType> blocks) {
    ItemAdventurePredicate old = item.getData(action);
    ItemAdventurePredicate.Builder builder = ItemAdventurePredicate.itemAdventurePredicate();
    if (old != null) {
      builder.addPredicates(old.predicates());
    }
    item.setData(action, builder.addPredicate(BlockPredicate.predicate().blocks(blocks).build()));
  }

  /** Set one attribute, and keep the others, such as those a sword has by itself. */
  static void attribute(
      ItemStack item, Attribute attribute, AttributeModifier modifier, EquipmentSlotGroup slot) {
    ItemAttributeModifiers old = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
    ItemAttributeModifiers.Builder builder = ItemAttributeModifiers.itemAttributes();
    if (old != null) {
      for (ItemAttributeModifiers.Entry entry : old.modifiers()) {
        boolean replaced =
            entry.attribute().equals(attribute)
                && entry.modifier().getKey().equals(modifier.getKey());
        if (!replaced) {
          builder.addModifier(
              entry.attribute(), entry.modifier(), entry.getGroup(), entry.display());
        }
      }
    }
    item.setData(
        DataComponentTypes.ATTRIBUTE_MODIFIERS, builder.addModifier(attribute, modifier, slot));
  }

  // ==========================================
  // Differences between versions
  // ==========================================

  /**
   * Copy a property whose type is not the same in every version: sounds are keys until 26.3, and
   * groups of damage types are tags until 1.21.11.
   */
  static <V, B> void copy(V from, Class<V> type, B to, Class<B> builderType, String property) {
    try {
      Method getter = type.getMethod(property);
      Object value = getter.invoke(from);
      if (value != null) {
        builderType.getMethod(property, getter.getReturnType()).invoke(to, value);
      }
    } catch (NoSuchMethodException e) {
      // This version does not have it, so there is nothing to keep
    } catch (InvocationTargetException | IllegalAccessException e) {
      throw new IllegalStateException("Cannot copy " + property + " of " + type.getName(), e);
    }
  }

  // ==========================================
  // Blocks and items as the game wants them
  // ==========================================

  static RegistryKeySet<BlockType> blocks(Material... materials) {
    List<TypedKey<BlockType>> keys = new ArrayList<>();
    for (Material material : materials) {
      if (!material.isBlock()) {
        throw new IllegalArgumentException(material + " is not a block");
      }
      keys.add(TypedKey.create(RegistryKey.BLOCK, material.getKey()));
    }
    return RegistrySet.keySet(RegistryKey.BLOCK, keys);
  }

  static RegistryKeySet<BlockType> blocks(Tag<Material> tag) {
    TagKey<BlockType> key = TagKey.create(RegistryKey.BLOCK, tag.getKey());
    // A group that a plugin made up is not known to the game
    return Registry.BLOCK.hasTag(key)
        ? Registry.BLOCK.getTag(key)
        : blocks(tag.getValues().toArray(Material[]::new));
  }

  static RegistryKeySet<ItemType> items(Material... materials) {
    List<TypedKey<ItemType>> keys = new ArrayList<>();
    for (Material material : materials) {
      if (!material.isItem()) {
        throw new IllegalArgumentException(material + " is not an item");
      }
      keys.add(TypedKey.create(RegistryKey.ITEM, material.getKey()));
    }
    return RegistrySet.keySet(RegistryKey.ITEM, keys);
  }

  static NamespacedKey key(String text) {
    NamespacedKey key = text != null ? NamespacedKey.fromString(text) : null;
    if (key == null) {
      throw new IllegalArgumentException(
          "'" + text + "' is not a key such as 'mypack:ruby', in lower case");
    }
    return key;
  }

  static List<DataComponentType> find(String... names) {
    List<DataComponentType> types = new ArrayList<>();
    for (String name : names) {
      DataComponentType type = find(name);
      if (type != null) {
        types.add(type);
      }
    }
    return types;
  }
}
