package dev.mukulx.javaskript.api.gui;

import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.datacomponent.DataComponentBuilder;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.DamageResistant;
import io.papermc.paper.datacomponent.item.DeathProtection;
import io.papermc.paper.datacomponent.item.Enchantable;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import io.papermc.paper.datacomponent.item.Repairable;
import io.papermc.paper.datacomponent.item.SwingAnimation;
import io.papermc.paper.datacomponent.item.UseCooldown;
import io.papermc.paper.datacomponent.item.UseRemainder;
import io.papermc.paper.datacomponent.item.Weapon;
import io.papermc.paper.datacomponent.item.blocksattacks.DamageReduction;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;
import io.papermc.paper.registry.set.RegistryKeySet;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.BlockType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionType;

/**
 * Universal, fluent, and highly extensible Item Builder.
 *
 * <p>Features: - MiniMessage and legacy color formatting for names and lore - Static factory
 * methods (of, from, skull) - Specialized meta support (Leather, Potion, Skull, Damage, PDC) - Open
 * generic Consumer mutator {@link #meta(Class, Consumer)} for 100% Bukkit flexibility - Cloned item
 * modifications
 */
public class ItemBuilder implements Cloneable {

  private final ItemStack item;
  private ItemMeta meta;

  // ==========================================
  // Constructors & Factories
  // ==========================================

  public ItemBuilder(Material material) {
    this(material, 1);
  }

  public ItemBuilder(Material material, int amount) {
    Material safeMaterial = (material == null || material.isAir()) ? Material.STONE : material;
    this.item = new ItemStack(safeMaterial, Math.max(1, amount));
    this.meta = item.getItemMeta();
  }

  public ItemBuilder(ItemStack item) {
    if (item == null || item.getType() == Material.AIR) {
      this.item = new ItemStack(Material.STONE, 1);
    } else {
      this.item = item.clone();
    }
    this.meta = this.item.getItemMeta();
  }

  public static ItemBuilder of(Material material) {
    return new ItemBuilder(material, 1);
  }

  public static ItemBuilder of(Material material, int amount) {
    return new ItemBuilder(material, amount);
  }

  public static ItemBuilder from(ItemStack itemStack) {
    return new ItemBuilder(itemStack);
  }

  public static ItemBuilder skull() {
    return new ItemBuilder(Material.PLAYER_HEAD);
  }

  public static ItemBuilder skull(OfflinePlayer player) {
    return skull().skullOwner(player);
  }

  public static ItemBuilder skull(String playerNameOrBase64) {
    ItemBuilder b = skull();
    if (playerNameOrBase64 != null && playerNameOrBase64.length() > 36) {
      return b.skullTexture(playerNameOrBase64);
    }
    return b.skullOwner(playerNameOrBase64);
  }

  // ==========================================
  // Basic Properties
  // ==========================================

  public ItemBuilder amount(int amount) {
    item.setAmount(Math.max(1, amount));
    return this;
  }

  @SuppressWarnings("deprecation")
  public ItemBuilder material(Material material) {
    item.setType(material);
    this.meta = item.getItemMeta();
    return this;
  }

  // ==========================================
  // Display Name & Lore (MiniMessage + Legacy)
  // ==========================================

  public ItemBuilder name(Component name) {
    if (meta != null) {
      meta.displayName(name);
    }
    return this;
  }

  public ItemBuilder name(String name) {
    return name(parseComponent(name));
  }

  public ItemBuilder lore(Component... lore) {
    if (meta != null) {
      meta.lore(lore != null ? Arrays.asList(lore) : Collections.emptyList());
    }
    return this;
  }

  public ItemBuilder lore(String... lore) {
    if (meta != null) {
      List<Component> components = new ArrayList<>();
      if (lore != null) {
        for (String line : lore) {
          components.add(parseComponent(line));
        }
      }
      meta.lore(components);
    }
    return this;
  }

  public ItemBuilder lore(List<String> lore) {
    if (meta != null && lore != null) {
      List<Component> components = new ArrayList<>();
      for (String line : lore) {
        components.add(parseComponent(line));
      }
      meta.lore(components);
    }
    return this;
  }

  public ItemBuilder appendLore(String... lines) {
    if (meta != null && lines != null) {
      List<Component> existing = meta.lore();
      List<Component> updated = existing != null ? new ArrayList<>(existing) : new ArrayList<>();
      for (String line : lines) {
        updated.add(parseComponent(line));
      }
      meta.lore(updated);
    }
    return this;
  }

  public ItemBuilder appendLore(Component... lines) {
    if (meta != null && lines != null) {
      List<Component> existing = meta.lore();
      List<Component> updated = existing != null ? new ArrayList<>(existing) : new ArrayList<>();
      Collections.addAll(updated, lines);
      meta.lore(updated);
    }
    return this;
  }

  public ItemBuilder clearLore() {
    if (meta != null) {
      meta.lore(Collections.emptyList());
    }
    return this;
  }

  // ==========================================
  // Enchantments & Glow
  // ==========================================

  public ItemBuilder enchant(Enchantment enchantment) {
    return enchant(enchantment, 1, true);
  }

  public ItemBuilder enchant(Enchantment enchantment, int level) {
    return enchant(enchantment, level, true);
  }

  public ItemBuilder enchant(Enchantment enchantment, int level, boolean ignoreLevelRestriction) {
    if (meta != null && enchantment != null) {
      meta.addEnchant(enchantment, level, ignoreLevelRestriction);
    }
    return this;
  }

  public ItemBuilder removeEnchant(Enchantment enchantment) {
    if (meta != null && enchantment != null) {
      meta.removeEnchant(enchantment);
    }
    return this;
  }

  public ItemBuilder clearEnchants() {
    if (meta != null) {
      for (Enchantment e : new ArrayList<>(meta.getEnchants().keySet())) {
        meta.removeEnchant(e);
      }
    }
    return this;
  }

  public ItemBuilder glow() {
    return glow(true);
  }

  public ItemBuilder glow(boolean glow) {
    if (glow) {
      enchant(Enchantment.UNBREAKING, 1);
      flags(ItemFlag.HIDE_ENCHANTS);
    } else {
      removeEnchant(Enchantment.UNBREAKING);
    }
    return this;
  }

  // ==========================================
  // Flags & Durability
  // ==========================================

  public ItemBuilder flags(ItemFlag... flags) {
    if (meta != null && flags != null) {
      meta.addItemFlags(flags);
    }
    return this;
  }

  public ItemBuilder removeFlags(ItemFlag... flags) {
    if (meta != null && flags != null) {
      meta.removeItemFlags(flags);
    }
    return this;
  }

  public ItemBuilder hideAll() {
    if (meta != null) {
      meta.addItemFlags(ItemFlag.values());
    }
    return this;
  }

  public ItemBuilder unbreakable() {
    return unbreakable(true);
  }

  public ItemBuilder unbreakable(boolean unbreakable) {
    if (meta != null) {
      meta.setUnbreakable(unbreakable);
    }
    return this;
  }

  public ItemBuilder damage(int damage) {
    if (meta instanceof Damageable damageable) {
      damageable.setDamage(Math.max(0, damage));
    }
    return this;
  }

  public ItemBuilder durability(int durability) {
    return damage(durability);
  }

  @SuppressWarnings("deprecation")
  public ItemBuilder customModelData(Integer data) {
    if (meta != null) {
      meta.setCustomModelData(data);
    }
    return this;
  }

  // ==========================================
  // Skull Meta
  // ==========================================

  public ItemBuilder skullOwner(OfflinePlayer player) {
    if (meta instanceof SkullMeta skullMeta && player != null) {
      skullMeta.setOwningPlayer(player);
    }
    return this;
  }

  public ItemBuilder skullOwner(String playerName) {
    if (meta instanceof SkullMeta skullMeta && playerName != null) {
      skullMeta.setOwningPlayer(Bukkit.getOfflinePlayer(playerName));
    }
    return this;
  }

  public ItemBuilder skullTexture(String base64OrUrl) {
    if (meta instanceof SkullMeta skullMeta && base64OrUrl != null && !base64OrUrl.isEmpty()) {
      try {
        // 1. Try Paper PlayerProfile API
        Class<?> profileClass = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
        java.lang.reflect.Method createProfileMethod =
            Bukkit.class.getMethod("createProfile", UUID.class);
        Object profile = createProfileMethod.invoke(null, UUID.randomUUID());

        Class<?> propertyClass = Class.forName("com.destroystokyo.paper.profile.ProfileProperty");
        java.lang.reflect.Constructor<?> propCtor =
            propertyClass.getConstructor(String.class, String.class);
        Object prop = propCtor.newInstance("textures", base64OrUrl);

        java.lang.reflect.Method setPropMethod =
            profileClass.getMethod("setProperty", propertyClass);
        setPropMethod.invoke(profile, prop);

        java.lang.reflect.Method setPlayerProfileMethod =
            SkullMeta.class.getMethod("setPlayerProfile", profileClass);
        setPlayerProfileMethod.invoke(skullMeta, profile);
      } catch (Exception e) {
        // 2. Fallback to Mojang GameProfile reflection
        try {
          Class<?> gameProfileClass = Class.forName("com.mojang.authlib.GameProfile");
          java.lang.reflect.Constructor<?> gpCtor =
              gameProfileClass.getConstructor(UUID.class, String.class);
          Object gameProfile = gpCtor.newInstance(UUID.randomUUID(), "CustomSkull");

          Class<?> propertyClass = Class.forName("com.mojang.authlib.properties.Property");
          java.lang.reflect.Constructor<?> propCtor =
              propertyClass.getConstructor(String.class, String.class);
          Object prop = propCtor.newInstance("textures", base64OrUrl);

          java.lang.reflect.Method getPropertiesMethod =
              gameProfileClass.getMethod("getProperties");
          Object propertyMap = getPropertiesMethod.invoke(gameProfile);
          java.lang.reflect.Method putMethod =
              propertyMap.getClass().getMethod("put", Object.class, Object.class);
          putMethod.invoke(propertyMap, "textures", prop);

          java.lang.reflect.Field profileField = skullMeta.getClass().getDeclaredField("profile");
          profileField.setAccessible(true);
          profileField.set(skullMeta, gameProfile);
        } catch (Exception ignored) {
        }
      }
    }
    return this;
  }

  // ==========================================
  // Leather Armor Color
  // ==========================================

  public ItemBuilder color(Color color) {
    if (meta instanceof LeatherArmorMeta leatherMeta && color != null) {
      leatherMeta.setColor(color);
    }
    return this;
  }

  public ItemBuilder color(int red, int green, int blue) {
    return color(Color.fromRGB(red, green, blue));
  }

  public ItemBuilder color(int rgbHex) {
    return color(Color.fromRGB(rgbHex));
  }

  // ==========================================
  // Potion Meta
  // ==========================================

  public ItemBuilder potionType(PotionType type) {
    if (meta instanceof PotionMeta potionMeta && type != null) {
      potionMeta.setBasePotionType(type);
    }
    return this;
  }

  public ItemBuilder potionColor(Color color) {
    if (meta instanceof PotionMeta potionMeta && color != null) {
      potionMeta.setColor(color);
    }
    return this;
  }

  public ItemBuilder addPotionEffect(PotionEffect effect) {
    return addPotionEffect(effect, true);
  }

  public ItemBuilder addPotionEffect(PotionEffect effect, boolean overwrite) {
    if (meta instanceof PotionMeta potionMeta && effect != null) {
      potionMeta.addCustomEffect(effect, overwrite);
    }
    return this;
  }

  // ==========================================
  // PersistentDataContainer (PDC)
  // ==========================================

  public ItemBuilder pdc(String key, String value) {
    if (meta != null && key != null && value != null) {
      meta.getPersistentDataContainer()
          .set(
              new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")),
              PersistentDataType.STRING,
              value);
    }
    return this;
  }

  public ItemBuilder pdc(String key, int value) {
    if (meta != null && key != null) {
      meta.getPersistentDataContainer()
          .set(
              new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")),
              PersistentDataType.INTEGER,
              value);
    }
    return this;
  }

  public ItemBuilder pdc(String key, double value) {
    if (meta != null && key != null) {
      meta.getPersistentDataContainer()
          .set(
              new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")),
              PersistentDataType.DOUBLE,
              value);
    }
    return this;
  }

  public ItemBuilder pdc(String key, boolean value) {
    if (meta != null && key != null) {
      meta.getPersistentDataContainer()
          .set(
              new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")),
              PersistentDataType.BYTE,
              (byte) (value ? 1 : 0));
    }
    return this;
  }

  public <T, Z> ItemBuilder pdc(String key, PersistentDataType<T, Z> type, Z value) {
    if (meta != null && key != null && type != null && value != null) {
      meta.getPersistentDataContainer()
          .set(
              new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")),
              type,
              value);
    }
    return this;
  }

  public boolean hasPdc(String key) {
    if (meta == null || key == null) return false;
    return meta.getPersistentDataContainer()
        .has(new NamespacedKey("javaskript", key.toLowerCase(Locale.ROOT).replace(" ", "_")));
  }

  // ==========================================
  // Food & Drinks
  // ==========================================

  /** Let players eat the item: 1 point is half a drumstick, bread has 5 and a saturation of 6. */
  public ItemBuilder food(int points, double saturation) {
    return edit(
        stack -> {
          FoodProperties old = stack.getData(DataComponentTypes.FOOD);
          stack.setData(
              DataComponentTypes.FOOD,
              FoodProperties.food()
                  .nutrition(Math.max(0, points))
                  .saturation((float) Math.max(0, saturation))
                  .canAlwaysEat(old != null && old.canAlwaysEat()));
          ItemAbilities.edible(stack);
        });
  }

  /** Let players eat the item when they are not hungry, like a golden apple. */
  public ItemBuilder alwaysEdible() {
    return edit(
        stack -> {
          FoodProperties old = stack.getData(DataComponentTypes.FOOD);
          FoodProperties.Builder food = FoodProperties.food().canAlwaysEat(true);
          if (old != null) {
            food.nutrition(old.nutrition()).saturation(old.saturation());
          }
          stack.setData(DataComponentTypes.FOOD, food);
          ItemAbilities.edible(stack);
        });
  }

  /** Let players drink the item. It needs no {@link #food}. */
  public ItemBuilder drink() {
    Consumable potion = Material.POTION.getDefaultData(DataComponentTypes.CONSUMABLE);
    return edit(
        stack ->
            ItemAbilities.consumable(
                stack,
                consumable -> {
                  consumable
                      .animation(potion.animation())
                      .hasConsumeParticles(potion.hasConsumeParticles());
                  ItemAbilities.copy(
                      potion, Consumable.class, consumable, Consumable.Builder.class, "sound");
                }));
  }

  /** How long it takes to eat or drink the item. Most food takes 1.6 seconds. */
  public ItemBuilder consumeSeconds(double seconds) {
    return edit(
        stack ->
            ItemAbilities.consumable(
                stack, consumable -> consumable.consumeSeconds((float) Math.max(0, seconds))));
  }

  /** Effects for who eats or drinks the item. */
  public ItemBuilder consumeEffect(PotionEffect... effects) {
    return consumeEffect(1, effects);
  }

  /**
   * Effects for who eats or drinks the item.
   *
   * @param chance from 0 to 1
   */
  public ItemBuilder consumeEffect(double chance, PotionEffect... effects) {
    float probability = (float) Math.clamp(chance, 0, 1);
    return consumeEffect(ConsumeEffect.applyStatusEffects(List.of(effects), probability));
  }

  /** What else happens, e.g. {@code ConsumeEffect.clearAllStatusEffects()} as milk does. */
  public ItemBuilder consumeEffect(ConsumeEffect... effects) {
    return edit(
        stack ->
            ItemAbilities.consumable(stack, consumable -> consumable.addEffects(List.of(effects))));
  }

  /** What is left of the item after it was used, like the bowl of a stew. */
  public ItemBuilder remainder(ItemStack left) {
    return edit(
        stack -> stack.setData(DataComponentTypes.USE_REMAINDER, UseRemainder.useRemainder(left)));
  }

  public ItemBuilder remainder(Material left) {
    return remainder(new ItemStack(left));
  }

  // ==========================================
  // Fighting
  // ==========================================

  /** Block attacks with a right click, like a shield. */
  public ItemBuilder blocks() {
    BlocksAttacks shield = Material.SHIELD.getDefaultData(DataComponentTypes.BLOCKS_ATTACKS);
    return edit(stack -> stack.setData(DataComponentTypes.BLOCKS_ATTACKS, shield));
  }

  /**
   * Block a part of the damage with a right click, at once and from the front.
   *
   * @param part from 0 to 1, e.g. 0.5 for half of the damage
   */
  public ItemBuilder blocks(double part) {
    BlocksAttacks shield = Material.SHIELD.getDefaultData(DataComponentTypes.BLOCKS_ATTACKS);
    BlocksAttacks.Builder blocks =
        BlocksAttacks.blocksAttacks()
            .itemDamage(shield.itemDamage())
            .disableCooldownScale(shield.disableCooldownScale())
            .addDamageReduction(
                DamageReduction.damageReduction()
                    .factor((float) Math.clamp(part, 0, 1))
                    .horizontalBlockingAngle(90)
                    .build());
    for (String same : List.of("bypassedBy", "blockSound", "disableSound")) {
      ItemAbilities.copy(shield, BlocksAttacks.class, blocks, BlocksAttacks.Builder.class, same);
    }
    return edit(stack -> stack.setData(DataComponentTypes.BLOCKS_ATTACKS, blocks));
  }

  /** Save who holds the item from death, like a totem of undying. */
  public ItemBuilder totem() {
    DeathProtection totem =
        Material.TOTEM_OF_UNDYING.getDefaultData(DataComponentTypes.DEATH_PROTECTION);
    return edit(stack -> stack.setData(DataComponentTypes.DEATH_PROTECTION, totem));
  }

  /** Save who holds the item from death, with these effects instead of those of a totem. */
  public ItemBuilder totem(PotionEffect... effects) {
    DeathProtection.Builder totem =
        DeathProtection.deathProtection().addEffect(ConsumeEffect.clearAllStatusEffects());
    if (effects.length > 0) {
      totem.addEffect(ConsumeEffect.applyStatusEffects(List.of(effects), 1));
    }
    return edit(stack -> stack.setData(DataComponentTypes.DEATH_PROTECTION, totem));
  }

  /** The damage of a hit in half hearts, as the item shows it. A diamond sword has 7. */
  public ItemBuilder attackDamage(double damage) {
    return hand(Attribute.ATTACK_DAMAGE, "base_attack_damage", damage - 1);
  }

  /** How many hits a second are at full strength. A sword has 1.6, an empty hand 4. */
  public ItemBuilder attackSpeed(double speed) {
    return hand(Attribute.ATTACK_SPEED, "base_attack_speed", speed - 4);
  }

  // The game shows modifiers with these names as "7 Attack Damage" and not as "+6"
  private ItemBuilder hand(Attribute attribute, String name, double amount) {
    AttributeModifier modifier =
        new AttributeModifier(
            NamespacedKey.minecraft(name),
            amount,
            AttributeModifier.Operation.ADD_NUMBER,
            EquipmentSlotGroup.MAINHAND);
    return edit(
        stack -> ItemAbilities.attribute(stack, attribute, modifier, EquipmentSlotGroup.MAINHAND));
  }

  /** What each hit costs the item, and how long it stops a shield it hits. An axe has 2 and 5. */
  public ItemBuilder weapon(int damagePerHit, double disableShieldSeconds) {
    return edit(
        stack ->
            stack.setData(
                DataComponentTypes.WEAPON,
                Weapon.weapon()
                    .itemDamagePerAttack(Math.max(0, damagePerHit))
                    .disableBlockingForSeconds((float) Math.max(0, disableShieldSeconds))));
  }

  /** How the arm moves when the item is swung, and for how many ticks. Usually 6. */
  public ItemBuilder swing(SwingAnimation.Animation animation, int ticks) {
    // Called swing_animation until 1.21.11
    NamespacedKey name = NamespacedKey.minecraft("attack_animation");
    String type =
        Registry.DATA_COMPONENT_TYPE.get(name) != null ? "attack_animation" : "swing_animation";
    String kind = animation.name().toLowerCase(Locale.ROOT);
    return data(type, "{type:" + kind + ",duration:" + Math.max(1, ticks) + "}");
  }

  // ==========================================
  // Wearing & Attributes
  // ==========================================

  /** Let players wear the item, also with a right click. */
  public ItemBuilder wearable(EquipmentSlot slot) {
    return edit(stack -> stack.setData(DataComponentTypes.EQUIPPABLE, Equippable.equippable(slot)));
  }

  /**
   * Let players wear the item with the look of an armor.
   *
   * @param armor the name of the look, e.g. {@code "diamond"} or one of a resource pack
   */
  public ItemBuilder wearable(EquipmentSlot slot, String armor) {
    NamespacedKey look = ItemAbilities.key(armor);
    return edit(
        stack ->
            stack.setData(
                DataComponentTypes.EQUIPPABLE, Equippable.equippable(slot).assetId(look)));
  }

  /** Fly with the item like with an elytra. It goes in the chest slot unless it is wearable. */
  public ItemBuilder glider() {
    return edit(
        stack -> {
          stack.setData(DataComponentTypes.GLIDER);
          if (!stack.hasData(DataComponentTypes.EQUIPPABLE)) {
            stack.setData(
                DataComponentTypes.EQUIPPABLE, Equippable.equippable(EquipmentSlot.CHEST));
          }
        });
  }

  /**
   * Change an attribute of the player while the item is in a slot, e.g. {@code
   * attribute(Attribute.MAX_HEALTH, 4, EquipmentSlotGroup.HEAD)}. Attributes the item already has
   * stay.
   */
  public ItemBuilder attribute(Attribute attribute, double amount, EquipmentSlotGroup slot) {
    return attribute(attribute, amount, AttributeModifier.Operation.ADD_NUMBER, slot);
  }

  public ItemBuilder attribute(
      Attribute attribute,
      double amount,
      AttributeModifier.Operation operation,
      EquipmentSlotGroup slot) {
    return edit(
        stack -> {
          // The same name on another worn item would replace this one
          String name =
              String.join(
                  ".",
                  attribute.getKey().getKey(),
                  slot.toString(),
                  stack.getType().getKey().getKey());
          AttributeModifier modifier =
              new AttributeModifier(
                  new NamespacedKey("javaskript", name.toLowerCase(Locale.ROOT)),
                  amount,
                  operation,
                  slot);
          ItemAbilities.attribute(stack, attribute, modifier, slot);
        });
  }

  // ==========================================
  // Using & Durability
  // ==========================================

  /**
   * How long to wait after the item was eaten, thrown or used. It counts for every item of the same
   * material; use {@link #cooldown(double, String)} to keep others out. 0 removes it.
   */
  public ItemBuilder cooldown(double seconds) {
    return cooldown(seconds, null);
  }

  /** A cooldown shared only by items with the same group. */
  public ItemBuilder cooldown(double seconds, String group) {
    if (!(seconds > 0)) {
      return removeData(DataComponentTypes.USE_COOLDOWN);
    }
    UseCooldown.Builder cooldown = UseCooldown.useCooldown((float) seconds);
    if (group != null) {
      cooldown.cooldownGroup(ItemAbilities.key(group));
    }
    return edit(stack -> stack.setData(DataComponentTypes.USE_COOLDOWN, cooldown));
  }

  /**
   * How many fit in one slot, from 1 to 99. The game has no items that both stack and break, so
   * more than 1 takes the durability away.
   */
  public ItemBuilder maxStack(int size) {
    int allowed = Math.clamp(size, 1, 99);
    return edit(
        stack -> {
          if (allowed > 1) {
            stack.unsetData(DataComponentTypes.MAX_DAMAGE);
            stack.unsetData(DataComponentTypes.DAMAGE);
          }
          stack.setData(DataComponentTypes.MAX_STACK_SIZE, allowed);
        });
  }

  /** How much damage the item takes before it breaks. It no longer stacks then. */
  public ItemBuilder maxDamage(int damage) {
    return edit(
        stack -> {
          stack.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
          stack.setData(DataComponentTypes.MAX_DAMAGE, Math.max(1, damage));
          if (!stack.hasData(DataComponentTypes.DAMAGE)) {
            stack.setData(DataComponentTypes.DAMAGE, 0);
          }
        });
  }

  /** What repairs the item in an anvil. */
  public ItemBuilder repairableWith(Material... materials) {
    Repairable repairable = Repairable.repairable(ItemAbilities.items(materials));
    return edit(stack -> stack.setData(DataComponentTypes.REPAIRABLE, repairable));
  }

  /** How good the enchantments of a table are for this item. Gold has 22, diamond 10. */
  public ItemBuilder enchantable(int value) {
    return edit(
        stack ->
            stack.setData(
                DataComponentTypes.ENCHANTABLE, Enchantable.enchantable(Math.max(1, value))));
  }

  /** The dropped item does not burn, like netherite. */
  public ItemBuilder fireproof() {
    DamageResistant netherite =
        Material.NETHERITE_INGOT.getDefaultData(DataComponentTypes.DAMAGE_RESISTANT);
    return edit(stack -> stack.setData(DataComponentTypes.DAMAGE_RESISTANT, netherite));
  }

  // ==========================================
  // Tools & Adventure Mode
  // ==========================================

  /** Break blocks at this speed, and get their drops. Diamond has 8, a hand 1. */
  public ItemBuilder mines(double speed, Material... blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.mines(stack, set, (float) speed));
  }

  /** The same for a group of blocks, e.g. {@code Tag.MINEABLE_PICKAXE}. */
  public ItemBuilder mines(double speed, Tag<Material> blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.mines(stack, set, (float) speed));
  }

  /** Blocks that the item can break in adventure mode. */
  public ItemBuilder canBreak(Material... blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.allow(stack, DataComponentTypes.CAN_BREAK, set));
  }

  public ItemBuilder canBreak(Tag<Material> blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.allow(stack, DataComponentTypes.CAN_BREAK, set));
  }

  /** Blocks that the item can be placed on in adventure mode. */
  public ItemBuilder canPlaceOn(Material... blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.allow(stack, DataComponentTypes.CAN_PLACE_ON, set));
  }

  public ItemBuilder canPlaceOn(Tag<Material> blocks) {
    RegistryKeySet<BlockType> set = ItemAbilities.blocks(blocks);
    return edit(stack -> ItemAbilities.allow(stack, DataComponentTypes.CAN_PLACE_ON, set));
  }

  // ==========================================
  // Look & Tooltip
  // ==========================================

  /** The model of another item or of a resource pack, e.g. {@code pack.itemModel("ruby")}. */
  public ItemBuilder itemModel(Key model) {
    return edit(stack -> stack.setData(DataComponentTypes.ITEM_MODEL, model));
  }

  public ItemBuilder itemModel(String model) {
    return itemModel(ItemAbilities.key(model));
  }

  /** Shimmer without an enchantment. {@code glint(false)} hides it on enchanted items. */
  public ItemBuilder glint(boolean glint) {
    return edit(stack -> stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, glint));
  }

  /** The color of the name, unless the name has its own. */
  public ItemBuilder rarity(ItemRarity rarity) {
    return edit(stack -> stack.setData(DataComponentTypes.RARITY, rarity));
  }

  /** Show nothing at all when the mouse is over the item. */
  public ItemBuilder hideTooltip() {
    return edit(stack -> ItemAbilities.tooltip(stack, true, List.of()));
  }

  /** Leave parts out of the tooltip, e.g. {@code hideInTooltip("attribute_modifiers")}. */
  public ItemBuilder hideInTooltip(String... components) {
    return edit(stack -> ItemAbilities.tooltip(stack, null, ItemAbilities.find(components)));
  }

  public ItemBuilder hideInTooltip(DataComponentType... components) {
    return edit(stack -> ItemAbilities.tooltip(stack, null, List.of(components)));
  }

  /** A frame and background for the tooltip from a resource pack. */
  public ItemBuilder tooltipStyle(String style) {
    NamespacedKey key = ItemAbilities.key(style);
    return edit(stack -> stack.setData(DataComponentTypes.TOOLTIP_STYLE, key));
  }

  // ==========================================
  // Any Other Data Component
  // ==========================================

  /**
   * Set any component by its name and value as in {@code /give}, e.g. {@code
   * data("jukebox_playable", "'minecraft:pigstep'")}. If this version of the game does not have it,
   * the console says so once and the item goes without it.
   */
  public ItemBuilder data(String component, String value) {
    return edit(stack -> ItemAbilities.set(stack, component, value));
  }

  /** Set a component that has no value, e.g. {@code data("intangible_projectile")}. */
  public ItemBuilder data(String component) {
    return data(component, "{}");
  }

  public <T> ItemBuilder data(DataComponentType.Valued<T> component, T value) {
    return edit(stack -> stack.setData(component, value));
  }

  public <T> ItemBuilder data(
      DataComponentType.Valued<T> component, DataComponentBuilder<T> value) {
    return edit(stack -> stack.setData(component, value));
  }

  public ItemBuilder data(DataComponentType.NonValued component) {
    return edit(stack -> stack.setData(component));
  }

  /** Take components away, also those every item of the material has, e.g. {@code "food"}. */
  public ItemBuilder removeData(String... components) {
    return removeData(ItemAbilities.find(components).toArray(DataComponentType[]::new));
  }

  public ItemBuilder removeData(DataComponentType... components) {
    return edit(
        stack -> {
          for (DataComponentType component : components) {
            stack.unsetData(component);
          }
        });
  }

  // The meta holds changes that the item does not have yet, and must know those made here
  private ItemBuilder edit(Consumer<ItemStack> change) {
    if (meta != null) {
      item.setItemMeta(meta);
    }
    change.accept(item);
    meta = item.getItemMeta();
    return this;
  }

  // ==========================================
  // Generic Open Meta Mutator (Unlimited Extensibility)
  // ==========================================

  /** Mutate raw ItemMeta directly with a lambda for 100% Bukkit flexibility. */
  public ItemBuilder meta(Consumer<ItemMeta> consumer) {
    if (meta != null && consumer != null) {
      consumer.accept(meta);
    }
    return this;
  }

  /**
   * Mutate a specialized subtype of ItemMeta (e.g. BookMeta, BannerMeta, CrossbowMeta, ArmorMeta).
   */
  @SuppressWarnings("unchecked")
  public <M extends ItemMeta> ItemBuilder meta(Class<M> metaClass, Consumer<M> consumer) {
    if (meta != null && metaClass != null && metaClass.isInstance(meta) && consumer != null) {
      consumer.accept((M) meta);
    }
    return this;
  }

  // ==========================================
  // Build, Give & Clone
  // ==========================================

  public ItemStack build() {
    if (meta != null) {
      item.setItemMeta(meta);
    }
    return item.clone();
  }

  /**
   * Convenience method to directly give this item to a player, dropping it if inventory is full.
   */
  public ItemStack give(Player player) {
    ItemStack built = build();
    if (player != null && player.isOnline()) {
      Map<Integer, ItemStack> leftover = player.getInventory().addItem(built);
      for (ItemStack drop : leftover.values()) {
        player.getWorld().dropItemNaturally(player.getLocation(), drop);
      }
    }
    return built;
  }

  @Override
  public ItemBuilder clone() {
    return new ItemBuilder(this.build());
  }

  // ==========================================
  // Helper Utilities
  // ==========================================

  private static Component parseComponent(String input) {
    return TextUtil.parse(input);
  }
}
