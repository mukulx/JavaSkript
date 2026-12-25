package dev.mukulx.javaskript.api.mannequin;

import com.destroystokyo.paper.SkinParts;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.MannequinHelper;
import dev.mukulx.javaskript.api.hologram.Hologram;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MainHand;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

/**
 * Fluent builder and active controller for Paper 1.21.11+ Mannequin entities.
 *
 * <p>Enables full control over player statues, NPCs, and mannequins with custom skins, poses,
 * descriptions, equipment, and interactive click callbacks:
 *
 * <pre>{@code
 * mannequins.create(location)
 *     .name("<gold><bold>Shopkeeper</bold></gold>")
 *     .description("<gray>Click to open market</gray>")
 *     .skin("Steve")
 *     .helmet(Material.DIAMOND_HELMET)
 *     .mainHandItem(Material.EMERALD)
 *     .standing()
 *     .immovable()
 *     .onClick((player, mannequin) -> player.sendMessage("Welcome!"))
 *     .spawn();
 * }</pre>
 */
public class CustomMannequin {

  private final JavaSkriptPlugin plugin;
  private final MannequinHelper helper;
  private Location location;
  private volatile Mannequin entity;
  private volatile boolean spawned = false;
  // Spawned, but the entity went away with its chunk
  private volatile boolean missing = false;

  // Visuals & Display
  private Component customName = null;
  private boolean customNameVisible = true;
  private Component description = null;
  private ResolvableProfile profile = null;
  private String skinName = null;
  private UUID skinUuid = null;
  private String textureBase64 = null;
  private String textureSignature = null;
  private Pose pose = Pose.STANDING;
  private MainHand mainHand = MainHand.RIGHT;

  // Physics & Behavior
  private boolean immovable = true;
  private boolean invulnerable = true;
  private boolean gravity = false;
  private boolean silent = true;
  private boolean collidable = false;
  private boolean glowing = false;
  private boolean invisible = false;
  private boolean persistent = false;
  private boolean equipmentLocked = true;

  // Equipment cache
  private ItemStack helmet = null;
  private ItemStack chestplate = null;
  private ItemStack leggings = null;
  private ItemStack boots = null;
  private ItemStack mainHandItem = null;
  private ItemStack offHandItem = null;

  // Skin parts cache (all enabled by default)
  private boolean cape = true;
  private boolean jacket = true;
  private boolean leftSleeve = true;
  private boolean rightSleeve = true;
  private boolean leftPants = true;
  private boolean rightPants = true;
  private boolean hats = true;

  // Callbacks
  private final List<MannequinClickCallback> clickCallbacks = new CopyOnWriteArrayList<>();
  private final List<MannequinAttackCallback> attackCallbacks = new CopyOnWriteArrayList<>();
  private final List<MannequinInteractCallback> interactCallbacks = new CopyOnWriteArrayList<>();

  // Scoreboard Tags
  private final Set<String> tags = new HashSet<>();

  // PDC values set through pdc(), applied when the entity spawns
  private final Map<NamespacedKey, Object> data = new LinkedHashMap<>();

  // Behavior
  private final MannequinMotion motion = new MannequinMotion(this);
  private final MannequinVisibility visibility = new MannequinVisibility();
  private final Map<UUID, Long> clickableAgain = new ConcurrentHashMap<>();
  private volatile long clickCooldownMillis = 0;
  private volatile ConversationRunner conversation;
  private volatile Hologram hologram;
  private String[] hologramLines = {};
  private ScheduledTask motionTask;

  public CustomMannequin(JavaSkriptPlugin plugin, MannequinHelper helper, Location location) {
    this.plugin = plugin;
    this.helper = helper;
    this.location = location != null ? location.clone() : null;
  }

  public CustomMannequin(
      JavaSkriptPlugin plugin, MannequinHelper helper, Mannequin existingEntity) {
    this.plugin = plugin;
    this.helper = helper;
    this.entity = existingEntity;
    this.location = existingEntity.getLocation().clone();
    this.spawned = true;
    readFromEntity(existingEntity);
  }

  private void readFromEntity(Mannequin m) {
    this.customName = m.customName();
    this.customNameVisible = m.isCustomNameVisible();
    this.description = m.getDescription();
    this.profile = m.getProfile();
    this.pose = m.getPose();
    this.mainHand = m.getMainHand();
    this.immovable = m.isImmovable();
    this.invulnerable = m.isInvulnerable();
    this.gravity = m.hasGravity();
    this.silent = m.isSilent();
    this.collidable = m.isCollidable();
    this.glowing = m.isGlowing();
    this.invisible = m.isInvisible();
    this.persistent = m.isPersistent();

    SkinParts parts = m.getSkinParts();
    if (parts != null) {
      this.cape = parts.hasCapeEnabled();
      this.jacket = parts.hasJacketEnabled();
      this.leftSleeve = parts.hasLeftSleeveEnabled();
      this.rightSleeve = parts.hasRightSleeveEnabled();
      this.leftPants = parts.hasLeftPantsEnabled();
      this.rightPants = parts.hasRightPantsEnabled();
      this.hats = parts.hasHatsEnabled();
    }

    EntityEquipment eq = m.getEquipment();
    if (eq != null) {
      this.helmet = eq.getHelmet();
      this.chestplate = eq.getChestplate();
      this.leggings = eq.getLeggings();
      this.boots = eq.getBoots();
      this.mainHandItem = eq.getItemInMainHand();
      this.offHandItem = eq.getItemInOffHand();
    }
    this.tags.clear();
    this.tags.addAll(m.getScoreboardTags());
  }

  // ==========================================
  // Display & Name
  // ==========================================

  /** Set custom name using MiniMessage, legacy formatting, or plain text. */
  public CustomMannequin name(String name) {
    return name(name != null ? TextUtil.parse(name) : null);
  }

  /** Set custom name using Adventure Component. */
  public CustomMannequin name(Component name) {
    this.customName = name;
    if (spawned && entity != null) {
      entity.customName(name);
      entity.setCustomNameVisible(customNameVisible && name != null);
    }
    return this;
  }

  /** Get the current custom name component. */
  public Component name() {
    return spawned && entity != null ? entity.customName() : customName;
  }

  /** Set whether the custom name is visible above the mannequin. */
  public CustomMannequin nameVisible(boolean visible) {
    this.customNameVisible = visible;
    if (spawned && entity != null) {
      entity.setCustomNameVisible(visible);
    }
    return this;
  }

  /** Check if the custom name is set to visible. */
  public boolean nameVisible() {
    return spawned && entity != null ? entity.isCustomNameVisible() : customNameVisible;
  }

  // ==========================================
  // Description (Paper 1.21.11+ feature)
  // ==========================================

  /**
   * Set the description text appearing directly below the mannequin's name. Supports MiniMessage
   * and legacy formatting.
   */
  public CustomMannequin description(String text) {
    return description(text != null ? TextUtil.parse(text) : null);
  }

  /** Set the description Component appearing directly below the mannequin's name. */
  public CustomMannequin description(Component text) {
    this.description = text;
    if (spawned && entity != null) {
      entity.setDescription(text);
      moveHologram();
    }
    return this;
  }

  /** Get the current description component. */
  public Component description() {
    return spawned && entity != null ? entity.getDescription() : description;
  }

  /** Reset description to Paper's default mannequin description. */
  public CustomMannequin defaultDescription() {
    try {
      return description(Mannequin.defaultDescription());
    } catch (Throwable t) {
      return description((Component) null);
    }
  }

  // ==========================================
  // Profile & Skin
  // ==========================================

  /** Set skin by player name (e.g. "Notch", "Mukulx"). */
  public CustomMannequin skin(String playerNameOrUuid) {
    if (playerNameOrUuid == null || playerNameOrUuid.isBlank()) {
      return defaultSkin();
    }
    this.profile = null;
    this.textureBase64 = null;
    this.textureSignature = null;
    try {
      this.skinUuid = UUID.fromString(playerNameOrUuid);
      this.skinName = null;
    } catch (IllegalArgumentException notUuid) {
      this.skinName = playerNameOrUuid;
      this.skinUuid = null;
    }
    if (spawned && entity != null) {
      applyResolvedProfile();
    }
    return this;
  }

  /** Set skin by player UUID. */
  public CustomMannequin skin(UUID uuid) {
    if (uuid == null) {
      return defaultSkin();
    }
    this.profile = null;
    this.skinUuid = uuid;
    this.skinName = null;
    this.textureBase64 = null;
    this.textureSignature = null;
    if (spawned && entity != null) {
      applyResolvedProfile();
    }
    return this;
  }

  /** Set skin directly from an online Player's current profile. */
  public CustomMannequin skin(Player player) {
    if (player == null) {
      return defaultSkin();
    }
    try {
      return skin(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
    } catch (Throwable t) {
      return skin(player.getName());
    }
  }

  /** Set skin from a Paper PlayerProfile. */
  public CustomMannequin skin(PlayerProfile playerProfile) {
    if (playerProfile == null) {
      return defaultSkin();
    }
    try {
      return skin(ResolvableProfile.resolvableProfile(playerProfile));
    } catch (Throwable t) {
      return skin(playerProfile.getName());
    }
  }

  /** Set skin directly from a ResolvableProfile. */
  public CustomMannequin skin(ResolvableProfile resolvableProfile) {
    this.profile = resolvableProfile;
    this.skinName = null;
    this.skinUuid = null;
    this.textureBase64 = null;
    this.textureSignature = null;
    if (spawned && entity != null && resolvableProfile != null) {
      entity.setProfile(resolvableProfile);
    }
    return this;
  }

  /** Set skin with raw base64 texture value and optional signature. */
  public CustomMannequin skin(String textureBase64, String signature) {
    this.profile = null;
    this.skinName = null;
    this.skinUuid = null;
    this.textureBase64 = textureBase64;
    this.textureSignature = signature;
    if (spawned && entity != null) {
      applyResolvedProfile();
    }
    return this;
  }

  /** Reset skin to default mannequin skin profile. */
  public CustomMannequin defaultSkin() {
    this.skinName = null;
    this.skinUuid = null;
    this.textureBase64 = null;
    this.textureSignature = null;
    try {
      this.profile = Mannequin.defaultProfile();
    } catch (Throwable ignored) {
      this.profile = null;
    }
    if (spawned && entity != null && profile != null) {
      entity.setProfile(profile);
    }
    return this;
  }

  /** Get current ResolvableProfile. Resolves on-demand if built via skin(name/uuid). */
  public ResolvableProfile profile() {
    if (spawned && entity != null) {
      return entity.getProfile();
    }
    return resolveProfile();
  }

  /** Resolves the profile based on the configured skin properties. */
  public ResolvableProfile resolveProfile() {
    if (profile != null) return profile;
    try {
      if (skinUuid != null) {
        return ResolvableProfile.resolvableProfile().uuid(skinUuid).build();
      }
      if (skinName != null) {
        return ResolvableProfile.resolvableProfile().name(skinName).build();
      }
      if (textureBase64 != null) {
        var builder =
            ResolvableProfile.resolvableProfile()
                .name(customName != null ? "Mannequin" : "CustomMannequin");
        ProfileProperty prop =
            (textureSignature != null && !textureSignature.isBlank())
                ? new ProfileProperty("textures", textureBase64, textureSignature)
                : new ProfileProperty("textures", textureBase64);
        builder.addProperty(prop);
        return builder.build();
      }
    } catch (Throwable t) {
      // Handled gracefully in mock / test environments
    }
    return null;
  }

  private void applyResolvedProfile() {
    ResolvableProfile resolved = resolveProfile();
    if (resolved != null && entity != null) {
      entity.setProfile(resolved);
    }
  }

  // ==========================================
  // Pose
  // ==========================================

  /** Set the mannequin pose. Locks the pose automatically so gravity/physics will not reset it. */
  public CustomMannequin pose(Pose pose) {
    this.pose = pose != null ? pose : Pose.STANDING;
    if (spawned && entity != null) {
      entity.setPose(this.pose, true);
      moveHologram();
    }
    return this;
  }

  /** Get current pose. */
  public Pose pose() {
    return spawned && entity != null ? entity.getPose() : pose;
  }

  public CustomMannequin standing() {
    return pose(Pose.STANDING);
  }

  public CustomMannequin sneaking() {
    return pose(Pose.SNEAKING);
  }

  public CustomMannequin crouching() {
    return pose(Pose.SNEAKING);
  }

  public CustomMannequin swimming() {
    return pose(Pose.SWIMMING);
  }

  public CustomMannequin fallFlying() {
    return pose(Pose.FALL_FLYING);
  }

  public CustomMannequin gliding() {
    return pose(Pose.FALL_FLYING);
  }

  public CustomMannequin sleeping() {
    return pose(Pose.SLEEPING);
  }

  /** Returns all valid poses supported by Mannequins in Paper 1.21.11. */
  public static Set<Pose> validPoses() {
    try {
      return Mannequin.validPoses();
    } catch (Throwable t) {
      return Set.of(Pose.STANDING, Pose.SNEAKING, Pose.SWIMMING, Pose.FALL_FLYING, Pose.SLEEPING);
    }
  }

  // ==========================================
  // Hand & Handedness
  // ==========================================

  public CustomMannequin mainHand(MainHand hand) {
    this.mainHand = hand != null ? hand : MainHand.RIGHT;
    if (spawned && entity != null) {
      entity.setMainHand(this.mainHand);
    }
    return this;
  }

  public MainHand mainHand() {
    return spawned && entity != null ? entity.getMainHand() : mainHand;
  }

  public CustomMannequin rightHanded() {
    return mainHand(MainHand.RIGHT);
  }

  public CustomMannequin leftHanded() {
    return mainHand(MainHand.LEFT);
  }

  public boolean isRightHanded() {
    return mainHand() == MainHand.RIGHT;
  }

  public boolean isLeftHanded() {
    return mainHand() == MainHand.LEFT;
  }

  // ==========================================
  // Equipment
  // ==========================================

  public CustomMannequin helmet(ItemStack item) {
    this.helmet = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setHelmet(this.helmet);
    }
    return this;
  }

  public CustomMannequin helmet(Material material) {
    return helmet(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin chestplate(ItemStack item) {
    this.chestplate = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setChestplate(this.chestplate);
    }
    return this;
  }

  public CustomMannequin chestplate(Material material) {
    return chestplate(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin leggings(ItemStack item) {
    this.leggings = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setLeggings(this.leggings);
    }
    return this;
  }

  public CustomMannequin leggings(Material material) {
    return leggings(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin boots(ItemStack item) {
    this.boots = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setBoots(this.boots);
    }
    return this;
  }

  public CustomMannequin boots(Material material) {
    return boots(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin armor(ItemStack h, ItemStack c, ItemStack l, ItemStack b) {
    helmet(h);
    chestplate(c);
    leggings(l);
    boots(b);
    return this;
  }

  public CustomMannequin armor(Material h, Material c, Material l, Material b) {
    helmet(h);
    chestplate(c);
    leggings(l);
    boots(b);
    return this;
  }

  public CustomMannequin mainHandItem(ItemStack item) {
    this.mainHandItem = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setItemInMainHand(this.mainHandItem);
    }
    return this;
  }

  public CustomMannequin mainHandItem(Material material) {
    return mainHandItem(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin item(ItemStack item) {
    return mainHandItem(item);
  }

  public CustomMannequin item(Material material) {
    return mainHandItem(material);
  }

  public CustomMannequin offHandItem(ItemStack item) {
    this.offHandItem = item != null ? item.clone() : null;
    if (spawned && entity != null && entity.getEquipment() != null) {
      entity.getEquipment().setItemInOffHand(this.offHandItem);
    }
    return this;
  }

  public CustomMannequin offHandItem(Material material) {
    return offHandItem(material != null ? new ItemStack(material) : null);
  }

  public CustomMannequin clearEquipment() {
    helmet((ItemStack) null);
    chestplate((ItemStack) null);
    leggings((ItemStack) null);
    boots((ItemStack) null);
    mainHandItem((ItemStack) null);
    offHandItem((ItemStack) null);
    return this;
  }

  /** Lock equipment so players cannot equip/swap items when interacting. Default is true. */
  public CustomMannequin lockEquipment(boolean lock) {
    this.equipmentLocked = lock;
    return this;
  }

  public boolean isEquipmentLocked() {
    return equipmentLocked;
  }

  public EntityEquipment equipment() {
    return spawned && entity != null ? entity.getEquipment() : null;
  }

  public ItemStack getHelmet() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getHelmet()
        : helmet;
  }

  public ItemStack getChestplate() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getChestplate()
        : chestplate;
  }

  public ItemStack getLeggings() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getLeggings()
        : leggings;
  }

  public ItemStack getBoots() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getBoots()
        : boots;
  }

  public ItemStack getMainHandItem() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getItemInMainHand()
        : mainHandItem;
  }

  public ItemStack getOffHandItem() {
    return spawned && entity != null && entity.getEquipment() != null
        ? entity.getEquipment().getItemInOffHand()
        : offHandItem;
  }

  // ==========================================
  // Skin Parts / Layers
  // ==========================================

  public CustomMannequin cape(boolean enabled) {
    this.cape = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasCape() {
    return cape;
  }

  public CustomMannequin jacket(boolean enabled) {
    this.jacket = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasJacket() {
    return jacket;
  }

  public CustomMannequin leftSleeve(boolean enabled) {
    this.leftSleeve = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasLeftSleeve() {
    return leftSleeve;
  }

  public CustomMannequin rightSleeve(boolean enabled) {
    this.rightSleeve = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasRightSleeve() {
    return rightSleeve;
  }

  public CustomMannequin sleeves(boolean enabled) {
    this.leftSleeve = enabled;
    this.rightSleeve = enabled;
    applySkinParts();
    return this;
  }

  public CustomMannequin leftPants(boolean enabled) {
    this.leftPants = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasLeftPants() {
    return leftPants;
  }

  public CustomMannequin rightPants(boolean enabled) {
    this.rightPants = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasRightPants() {
    return rightPants;
  }

  public CustomMannequin pants(boolean enabled) {
    this.leftPants = enabled;
    this.rightPants = enabled;
    applySkinParts();
    return this;
  }

  public CustomMannequin hat(boolean enabled) {
    this.hats = enabled;
    applySkinParts();
    return this;
  }

  public boolean hasHat() {
    return hats;
  }

  public CustomMannequin allSkinParts() {
    this.cape = true;
    this.jacket = true;
    this.leftSleeve = true;
    this.rightSleeve = true;
    this.leftPants = true;
    this.rightPants = true;
    this.hats = true;
    applySkinParts();
    return this;
  }

  public CustomMannequin noSkinParts() {
    this.cape = false;
    this.jacket = false;
    this.leftSleeve = false;
    this.rightSleeve = false;
    this.leftPants = false;
    this.rightPants = false;
    this.hats = false;
    applySkinParts();
    return this;
  }

  public CustomMannequin skinParts(Consumer<SkinParts.Mutable> consumer) {
    if (spawned && entity != null) {
      SkinParts.Mutable parts = entity.getSkinParts();
      if (parts != null) {
        consumer.accept(parts);
        entity.setSkinParts(parts);
        readSkinParts(parts);
      }
    } else {
      SkinParts.Mutable dummy = SkinParts.allParts();
      dummy.setCapeEnabled(cape);
      dummy.setJacketEnabled(jacket);
      dummy.setLeftSleeveEnabled(leftSleeve);
      dummy.setRightSleeveEnabled(rightSleeve);
      dummy.setLeftPantsEnabled(leftPants);
      dummy.setRightPantsEnabled(rightPants);
      dummy.setHatsEnabled(hats);
      consumer.accept(dummy);
      readSkinParts(dummy);
    }
    return this;
  }

  public CustomMannequin skinParts(SkinParts parts) {
    if (parts != null) {
      readSkinParts(parts);
      if (spawned && entity != null) {
        entity.setSkinParts(parts);
      }
    }
    return this;
  }

  public SkinParts skinParts() {
    return spawned && entity != null ? entity.getSkinParts() : null;
  }

  private void readSkinParts(SkinParts parts) {
    this.cape = parts.hasCapeEnabled();
    this.jacket = parts.hasJacketEnabled();
    this.leftSleeve = parts.hasLeftSleeveEnabled();
    this.rightSleeve = parts.hasRightSleeveEnabled();
    this.leftPants = parts.hasLeftPantsEnabled();
    this.rightPants = parts.hasRightPantsEnabled();
    this.hats = parts.hasHatsEnabled();
  }

  private void applySkinParts() {
    if (spawned && entity != null) {
      SkinParts.Mutable parts = entity.getSkinParts();
      if (parts != null) {
        parts.setCapeEnabled(cape);
        parts.setJacketEnabled(jacket);
        parts.setLeftSleeveEnabled(leftSleeve);
        parts.setRightSleeveEnabled(rightSleeve);
        parts.setLeftPantsEnabled(leftPants);
        parts.setRightPantsEnabled(rightPants);
        parts.setHatsEnabled(hats);
        entity.setSkinParts(parts);
      }
    }
  }

  // ==========================================
  // Physics, Safety & Movement
  // ==========================================

  public CustomMannequin immovable(boolean immovable) {
    this.immovable = immovable;
    if (spawned && entity != null) {
      entity.setImmovable(immovable);
    }
    return this;
  }

  public CustomMannequin immovable() {
    return immovable(true);
  }

  public boolean isImmovable() {
    return spawned && entity != null ? entity.isImmovable() : immovable;
  }

  public CustomMannequin invulnerable(boolean invulnerable) {
    this.invulnerable = invulnerable;
    if (spawned && entity != null) {
      entity.setInvulnerable(invulnerable);
    }
    return this;
  }

  public CustomMannequin invulnerable() {
    return invulnerable(true);
  }

  public boolean isInvulnerable() {
    return spawned && entity != null ? entity.isInvulnerable() : invulnerable;
  }

  public CustomMannequin gravity(boolean gravity) {
    this.gravity = gravity;
    if (spawned && entity != null) {
      entity.setGravity(gravity);
    }
    return this;
  }

  public CustomMannequin gravity() {
    return gravity(true);
  }

  public boolean hasGravity() {
    return spawned && entity != null ? entity.hasGravity() : gravity;
  }

  public CustomMannequin silent(boolean silent) {
    this.silent = silent;
    if (spawned && entity != null) {
      entity.setSilent(silent);
    }
    return this;
  }

  public CustomMannequin silent() {
    return silent(true);
  }

  public boolean isSilent() {
    return spawned && entity != null ? entity.isSilent() : silent;
  }

  public CustomMannequin collidable(boolean collidable) {
    this.collidable = collidable;
    if (spawned && entity != null) {
      entity.setCollidable(collidable);
    }
    return this;
  }

  public boolean isCollidable() {
    return spawned && entity != null ? entity.isCollidable() : collidable;
  }

  public CustomMannequin glowing(boolean glowing) {
    this.glowing = glowing;
    if (spawned && entity != null) {
      entity.setGlowing(glowing);
    }
    return this;
  }

  public boolean isGlowing() {
    return spawned && entity != null ? entity.isGlowing() : glowing;
  }

  public CustomMannequin invisible(boolean invisible) {
    this.invisible = invisible;
    if (spawned && entity != null) {
      entity.setInvisible(invisible);
    }
    return this;
  }

  public CustomMannequin visible(boolean visible) {
    return invisible(!visible);
  }

  public boolean isInvisible() {
    return spawned && entity != null ? entity.isInvisible() : invisible;
  }

  public CustomMannequin persistent(boolean persistent) {
    this.persistent = persistent;
    if (spawned && entity != null) {
      entity.setPersistent(persistent);
    }
    return this;
  }

  public boolean isPersistent() {
    return spawned && entity != null ? entity.isPersistent() : persistent;
  }

  // ==========================================
  // Rotation & Looking
  // ==========================================

  public CustomMannequin rotation(float yaw, float pitch) {
    if (spawned && !missing && entity != null) {
      entity.setRotation(yaw, pitch);
      this.location = entity.getLocation();
    } else if (location != null) {
      location.setYaw(yaw);
      location.setPitch(pitch);
    }
    return this;
  }

  public CustomMannequin yaw(float yaw) {
    return rotation(yaw, location != null ? location.getPitch() : 0.0f);
  }

  public CustomMannequin pitch(float pitch) {
    return rotation(location != null ? location.getYaw() : 0.0f, pitch);
  }

  public CustomMannequin lookAt(Location target) {
    if (target == null) return this;
    Location eyes = location();
    if (eyes == null || eyes.getWorld() == null || !eyes.getWorld().equals(target.getWorld())) {
      return this;
    }
    eyes.add(0, eyeHeight(), 0);
    Vector direction = target.toVector().subtract(eyes.toVector());
    if (direction.lengthSquared() < 0.0001) return this;
    eyes.setDirection(direction);
    return rotation(eyes.getYaw(), eyes.getPitch());
  }

  public CustomMannequin lookAt(Player player) {
    return lookAt((Entity) player);
  }

  /** Look at the eyes of a living entity, or at the middle of any other entity. */
  public CustomMannequin lookAt(Entity target) {
    if (target == null) return this;
    return lookAt(
        target instanceof LivingEntity living
            ? living.getEyeLocation()
            : target.getLocation().add(0, target.getHeight() / 2, 0));
  }

  private double eyeHeight() {
    if (isSpawned()) return entity.getEyeHeight();
    return switch (pose) {
      case SNEAKING -> 1.27;
      case SWIMMING, FALL_FLYING -> 0.4;
      case SLEEPING -> 0.2;
      default -> 1.62;
    };
  }

  public CustomMannequin lookAt(double x, double y, double z) {
    Location cur = location();
    if (cur != null && cur.getWorld() != null) {
      return lookAt(new Location(cur.getWorld(), x, y, z));
    }
    return this;
  }

  // ==========================================
  // Interactions & Actions
  // ==========================================

  public CustomMannequin onClick(MannequinClickCallback callback) {
    if (callback != null) {
      clickCallbacks.add(callback);
    }
    return this;
  }

  public CustomMannequin onAttack(MannequinAttackCallback callback) {
    if (callback != null) {
      attackCallbacks.add(callback);
    }
    return this;
  }

  public CustomMannequin onInteract(MannequinInteractCallback callback) {
    if (callback != null) {
      interactCallbacks.add(callback);
    }
    return this;
  }

  public CustomMannequin clearClickActions() {
    clickCallbacks.clear();
    attackCallbacks.clear();
    interactCallbacks.clear();
    return this;
  }

  /** Seconds a player has to wait between two right-clicks. Clicks in between are ignored. */
  public CustomMannequin clickCooldown(double seconds) {
    this.clickCooldownMillis = Math.max(0, Math.round(seconds * 1000));
    clickableAgain.clear();
    return this;
  }

  /** Let the player who clicks run a command. {@code {player}} becomes their name. */
  public CustomMannequin command(String command) {
    String line = withoutSlash(command);
    return onClick((player, npc) -> player.performCommand(fillIn(line, player)));
  }

  /** Run a command as the console on click. {@code {player}} becomes the player's name. */
  public CustomMannequin consoleCommand(String command) {
    String line = withoutSlash(command);
    return onClick(
        (player, npc) -> {
          String filled = fillIn(line, player);
          ServerUtil.runSync(
              plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), filled));
        });
  }

  private static String withoutSlash(String command) {
    if (command == null || command.isBlank()) {
      throw new IllegalArgumentException("Command cannot be empty");
    }
    return command.startsWith("/") ? command.substring(1) : command;
  }

  private static String fillIn(String command, Player player) {
    return command.replace("{player}", player.getName());
  }

  public void handleClick(Player player) {
    if (isCoolingDown(player.getUniqueId())) {
      return;
    }
    for (MannequinClickCallback callback : clickCallbacks) {
      guard("mannequin click callback", () -> callback.onClick(player, this));
    }
    ConversationRunner talking = conversation;
    if (talking != null) {
      guard("mannequin conversation", () -> talking.click(player));
    }
  }

  private boolean isCoolingDown(UUID player) {
    long cooldown = clickCooldownMillis;
    if (cooldown == 0) {
      return false;
    }
    long now = System.currentTimeMillis();
    Long until = clickableAgain.get(player);
    if (until != null && now < until) {
      return true;
    }
    clickableAgain.put(player, now + cooldown);
    return false;
  }

  public void handleAttack(Player player) {
    for (MannequinAttackCallback callback : attackCallbacks) {
      guard("mannequin attack callback", () -> callback.onAttack(player, this));
    }
  }

  public void handleInteract(Player player, EquipmentSlot hand) {
    for (MannequinInteractCallback callback : interactCallbacks) {
      guard("mannequin interact callback", () -> callback.onInteract(player, this, hand));
    }
  }

  /** Run script code so that an error is reported instead of reaching the server. */
  void guard(String context, Runnable action) {
    try {
      action.run();
    } catch (Throwable t) {
      ScriptErrorFormatter.log(plugin, helper != null ? helper.getScriptKey() : "api", context, t);
    }
  }

  // ==========================================
  // Conversations
  // ==========================================

  /** Say these lines one after another when clicked. */
  public CustomMannequin talk(String... lines) {
    return talk(Conversation.say(lines));
  }

  /** Hold a conversation when clicked. Pass null to stop talking. */
  public CustomMannequin talk(Conversation conversation) {
    ConversationRunner previous = this.conversation;
    this.conversation =
        conversation == null ? null : new ConversationRunner(this, helper.getChat(), conversation);
    if (previous != null) {
      previous.endAll();
    }
    return this;
  }

  /** Check if at least one player is in a conversation with this mannequin. */
  public boolean isTalking() {
    ConversationRunner talking = conversation;
    return talking != null && talking.isActive();
  }

  // ==========================================
  // Looking & Walking
  // ==========================================

  /**
   * Keep facing the nearest player within a radius, and turn back once nobody is around. A
   * patrolling mannequin also stops while somebody is that close. 0 turns it off.
   */
  public CustomMannequin lookAtPlayers(double radius) {
    motion.lookRadius(radius);
    startMotion();
    return this;
  }

  /**
   * Patrol between points until {@link #stopWalking()}. With a single point, the mannequin walks
   * back and forth between it and where it stands now.
   *
   * <p>Mannequins walk in straight lines and step up or down blocks, but do not look for a way
   * around walls. Add a point at every corner.
   */
  public CustomMannequin walk(Location... points) {
    List<Location> path = copyPath(points);
    if (path.size() == 1) {
      path.add(0, location());
    }
    motion.follow(List.copyOf(path), true, null);
    startMotion();
    return this;
  }

  /** Walk to a point once and stay there. */
  public CustomMannequin walkTo(Location target) {
    return walkTo(target, null);
  }

  /** Walk to a point once, then run an action. Unlike a patrol, this never waits for players. */
  public CustomMannequin walkTo(Location target, Consumer<CustomMannequin> onArrive) {
    motion.follow(
        copyPath(target),
        false,
        () -> {
          if (onArrive != null) {
            guard("mannequin walk callback", () -> onArrive.accept(this));
          }
        });
    startMotion();
    return this;
  }

  private List<Location> copyPath(Location... points) {
    if (points == null || points.length == 0) {
      throw new IllegalArgumentException("Walking needs at least one point");
    }
    List<Location> copies = new ArrayList<>();
    for (Location point : points) {
      if (point == null || point.getWorld() == null) {
        throw new IllegalArgumentException("Every point to walk to needs a world");
      }
      copies.add(point.clone());
    }
    return copies;
  }

  /** Walking speed in blocks per second. Default is 2.5; players walk at about 4.3. */
  public CustomMannequin walkSpeed(double blocksPerSecond) {
    motion.speed(blocksPerSecond);
    return this;
  }

  public CustomMannequin stopWalking() {
    motion.stop();
    return this;
  }

  public boolean isWalking() {
    return motion.isWalking();
  }

  /** Where the mannequin stands and faces when it is not looking at anybody. */
  Location home() {
    return location;
  }

  void moveTo(Mannequin target, Location next) {
    location = next;
    if (ServerUtil.isFolia()) {
      target.teleportAsync(next);
    } else {
      target.teleport(next);
    }
    moveHologram();
  }

  private synchronized void startMotion() {
    Mannequin ticked = entity;
    if (motionTask != null || !spawned || missing || ticked == null || !motion.isActive()) {
      return;
    }
    // Follows the entity between regions on Folia, and ends by itself when the entity is gone
    motionTask =
        ticked
            .getScheduler()
            .runAtFixedRate(plugin, task -> tickMotion(ticked), this::forgetMotionTask, 1L, 1L);
  }

  private void tickMotion(Mannequin ticked) {
    if (ticked != entity || !motion.isActive()) {
      stopMotion();
      startMotion();
      return;
    }
    try {
      motion.tick(ticked);
    } catch (Throwable t) {
      // Would fail again every tick
      motion.stop();
      motion.lookRadius(0);
      stopMotion();
      guard(
          "mannequin movement",
          () -> {
            throw t;
          });
    }
  }

  private synchronized void stopMotion() {
    if (motionTask != null) {
      motionTask.cancel();
      motionTask = null;
    }
  }

  private synchronized void forgetMotionTask() {
    motionTask = null;
  }

  // ==========================================
  // Hologram
  // ==========================================

  /** Show lines of text above the name. They follow the mannequin. No lines remove the text. */
  public CustomMannequin hologram(String... lines) {
    removeHologram();
    hologramLines = lines != null ? lines.clone() : new String[0];
    if (spawned && !missing) {
      spawnHologram();
    }
    return this;
  }

  /** The hologram above the name for further styling, or null without one. */
  public Hologram getHologram() {
    return hologram;
  }

  private void spawnHologram() {
    if (hologramLines.length == 0) return;
    Hologram created = new Hologram(plugin, location()).lineSpacing(0);
    for (String line : hologramLines) {
      created.line(line);
    }
    created.onSpawn(
        display -> {
          display.setTeleportDuration(2);
          visibility.applyTo(plugin, display);
        });
    hologram = created;
    created.teleport(aboveName(created));
    created.spawn();
  }

  private void removeHologram() {
    Hologram removed = hologram;
    hologram = null;
    if (removed != null) {
      removed.remove();
    }
  }

  private void moveHologram() {
    Hologram moved = hologram;
    if (moved == null) return;
    Location target = aboveName(moved);
    Location current = moved.getLocation();
    // On Folia a teleport takes the entities out of the world for a moment, even on the spot
    if (current.getWorld() != target.getWorld() || current.distanceSquared(target) > 0.0001) {
      moved.teleport(target);
    }
  }

  private Location aboveName(Hologram text) {
    // The name floats half a block above the head, and the description pushes it up
    double y = (isSpawned() ? entity.getHeight() : 1.8) + 0.8 + (description != null ? 0.27 : 0);
    // Lines are placed downwards from the hologram's location
    for (int i = 1; i < text.getLines().size(); i++) {
      y += text.getLines().get(i).getHeight();
    }
    Location above = location();
    above.setRotation(0, 0);
    return above.add(0, y, 0);
  }

  // ==========================================
  // Visibility per Player
  // ==========================================

  /** Show the mannequin only to these players, plus any added by calling this again. */
  public CustomMannequin visibleTo(Player... players) {
    visibility.hideByDefault(true);
    for (Player player : players) {
      visibility.show(player.getUniqueId());
    }
    applyVisibility();
    return this;
  }

  /** Hide the mannequin from these players. */
  public CustomMannequin hideFrom(Player... players) {
    for (Player player : players) {
      visibility.hide(player.getUniqueId());
      refreshVisibility(player);
    }
    return this;
  }

  /** Show the mannequin to everyone again. */
  public CustomMannequin visibleToAll() {
    List<Player> hidden = new ArrayList<>();
    for (Player player : Bukkit.getOnlinePlayers()) {
      if (!visibility.canSee(player.getUniqueId())) {
        hidden.add(player);
      }
    }
    // Passing through "hidden" forgets every single exception
    visibility.hideByDefault(true);
    visibility.hideByDefault(false);
    applyVisibility();
    hidden.forEach(this::refreshVisibility);
    return this;
  }

  public boolean isVisibleTo(Player player) {
    return player != null && visibility.canSee(player.getUniqueId());
  }

  private void applyVisibility() {
    for (Entity part : parts()) {
      visibility.applyTo(plugin, part);
    }
  }

  private void refreshVisibility(Player player) {
    for (Entity part : parts()) {
      visibility.applyTo(plugin, part, player);
    }
  }

  private List<Entity> parts() {
    List<Entity> parts = new ArrayList<>();
    if (spawned && !missing && entity != null) {
      parts.add(entity);
      Hologram text = hologram;
      if (text != null) {
        parts.addAll(text.getEntities());
      }
    }
    return parts;
  }

  /** The server forgets who sees what when a player leaves. */
  void playerJoined(Player player) {
    if (visibility.isException(player.getUniqueId())) {
      refreshVisibility(player);
    }
  }

  void playerLeft(UUID player) {
    clickableAgain.remove(player);
    ConversationRunner talking = conversation;
    if (talking != null) {
      talking.end(player);
    }
  }

  // ==========================================
  // Visual Effects & Animations
  // ==========================================

  public CustomMannequin swingMainHand() {
    if (spawned && entity != null) {
      entity.swingMainHand();
    }
    return this;
  }

  public CustomMannequin swingOffHand() {
    if (spawned && entity != null) {
      entity.swingOffHand();
    }
    return this;
  }

  public CustomMannequin playEffect(EntityEffect effect) {
    if (spawned && entity != null && effect != null) {
      entity.playEffect(effect);
    }
    return this;
  }

  // ==========================================
  // Tags & Persistent Data Container (PDC)
  // ==========================================

  public CustomMannequin tag(String tag) {
    if (tag != null && !tag.isBlank()) {
      tags.add(tag);
      if (spawned && entity != null) {
        entity.addScoreboardTag(tag);
      }
    }
    return this;
  }

  public CustomMannequin removeTag(String tag) {
    if (tag != null) {
      tags.remove(tag);
      if (spawned && entity != null) {
        entity.removeScoreboardTag(tag);
      }
    }
    return this;
  }

  public boolean hasTag(String tag) {
    return spawned && entity != null
        ? entity.getScoreboardTags().contains(tag)
        : tags.contains(tag);
  }

  public Set<String> tags() {
    return spawned && entity != null
        ? entity.getScoreboardTags()
        : Collections.unmodifiableSet(tags);
  }

  /** Store a value on the mannequin. Works before and after {@link #spawn()}. */
  public CustomMannequin pdc(String key, String value) {
    return putData(key, value);
  }

  /** Store a value on the mannequin. Works before and after {@link #spawn()}. */
  public CustomMannequin pdc(String key, int value) {
    return putData(key, value);
  }

  private CustomMannequin putData(String key, Object value) {
    if (key != null && value != null) {
      NamespacedKey nsKey = new NamespacedKey(plugin, key.toLowerCase(Locale.ROOT));
      data.put(nsKey, value);
      if (spawned && entity != null) {
        writeData(entity, nsKey, value);
      }
    }
    return this;
  }

  private static void writeData(Mannequin target, NamespacedKey key, Object value) {
    if (value instanceof Integer number) {
      target.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, number);
    } else {
      target.getPersistentDataContainer().set(key, PersistentDataType.STRING, (String) value);
    }
  }

  public String getPdcString(String key) {
    if (key == null) return null;
    NamespacedKey nsKey = new NamespacedKey(plugin, key.toLowerCase(Locale.ROOT));
    if (spawned && entity != null) {
      return entity.getPersistentDataContainer().get(nsKey, PersistentDataType.STRING);
    }
    return data.get(nsKey) instanceof String text ? text : null;
  }

  // ==========================================
  // Location & Teleport
  // ==========================================

  public Location location() {
    return spawned && !missing && entity != null
        ? entity.getLocation()
        : (location != null ? location.clone() : null);
  }

  public CustomMannequin location(Location loc) {
    this.location = loc != null ? loc.clone() : null;
    if (spawned && entity != null && location != null) {
      teleport(location);
    }
    return this;
  }

  public boolean teleport(Location targetLocation) {
    if (targetLocation == null) return false;
    this.location = targetLocation.clone();
    if (missing) {
      relocateMissing();
      return true;
    }
    if (spawned && entity != null) {
      if (ServerUtil.isFolia()) {
        // Folia rejects sync teleports; the outcome is only known later, use teleportAsync for it
        teleportAsync(targetLocation);
        return true;
      }
      boolean teleported = entity.teleport(targetLocation);
      moveHologram();
      return teleported;
    }
    return true;
  }

  public CompletableFuture<Boolean> teleportAsync(Location targetLocation) {
    if (targetLocation == null) return CompletableFuture.completedFuture(false);
    this.location = targetLocation.clone();
    if (missing) {
      relocateMissing();
      return CompletableFuture.completedFuture(true);
    }
    if (spawned && entity != null) {
      Hologram text = hologram;
      if (text != null) {
        runAt(targetLocation, () -> text.teleport(aboveName(text)));
      }
      return entity.teleportAsync(targetLocation);
    }
    return CompletableFuture.completedFuture(true);
  }

  // ==========================================
  // Lifecycle: Spawn & Remove
  // ==========================================

  /** Spawn this mannequin into the world. */
  public CustomMannequin spawn() {
    if (isSpawned()) {
      return this;
    }

    if (location == null || location.getWorld() == null) {
      plugin.getLogger().warning("Cannot spawn mannequin: location or world is null!");
      return this;
    }

    if (missing) {
      abandonMissing();
    }
    spawnEntity();
    return this;
  }

  private void spawnEntity() {
    // Set when the entity is replaced after its chunk was unloaded
    Mannequin previous = entity;
    try {
      this.entity =
          location
              .getWorld()
              .spawn(
                  location,
                  Mannequin.class,
                  m -> {
                    // Name & Visibility
                    if (customName != null) {
                      m.customName(customName);
                      m.setCustomNameVisible(customNameVisible);
                    }

                    // Description
                    if (description != null) {
                      m.setDescription(description);
                    }

                    // Profile / Skin
                    ResolvableProfile resolved = resolveProfile();
                    if (resolved != null) {
                      m.setProfile(resolved);
                    }

                    // Pose
                    m.setPose(pose, true);

                    // Hand
                    m.setMainHand(mainHand);

                    // Physics & AI
                    m.setImmovable(immovable);
                    m.setInvulnerable(invulnerable);
                    m.setGravity(gravity);
                    m.setSilent(silent);
                    m.setCollidable(collidable);
                    m.setGlowing(glowing);
                    m.setInvisible(invisible);
                    m.setPersistent(persistent);

                    // Skin parts
                    SkinParts.Mutable parts = m.getSkinParts();
                    if (parts != null) {
                      parts.setCapeEnabled(cape);
                      parts.setJacketEnabled(jacket);
                      parts.setLeftSleeveEnabled(leftSleeve);
                      parts.setRightSleeveEnabled(rightSleeve);
                      parts.setLeftPantsEnabled(leftPants);
                      parts.setRightPantsEnabled(rightPants);
                      parts.setHatsEnabled(hats);
                      m.setSkinParts(parts);
                    }

                    // Equipment
                    EntityEquipment eq = m.getEquipment();
                    if (eq != null) {
                      if (helmet != null) eq.setHelmet(helmet);
                      if (chestplate != null) eq.setChestplate(chestplate);
                      if (leggings != null) eq.setLeggings(leggings);
                      if (boots != null) eq.setBoots(boots);
                      if (mainHandItem != null) eq.setItemInMainHand(mainHandItem);
                      if (offHandItem != null) eq.setItemInOffHand(offHandItem);
                    }

                    visibility.applyTo(plugin, m);

                    // Scoreboard tags
                    for (String tag : tags) {
                      m.addScoreboardTag(tag);
                    }

                    if (previous != null) {
                      previous
                          .getPersistentDataContainer()
                          .copyTo(m.getPersistentDataContainer(), true);
                    } else {
                      data.forEach((key, value) -> writeData(m, key, value));
                    }
                  });

      this.spawned = true;
      this.missing = false;
      MannequinListener.register(this);
      if (helper != null) {
        helper.track(this);
      }
      startMotion();
      // Kept while the chunk was unloaded, where it takes care of itself
      if (hologram == null) {
        spawnHologram();
      } else {
        moveHologram();
      }
    } catch (Throwable t) {
      plugin.getLogger().severe("Failed to spawn Mannequin at " + location + ": " + t.getMessage());
    }
  }

  /** Remove and despawn the mannequin from the world. */
  public void remove() {
    Mannequin removed = entity;
    if (missing) {
      abandonMissing();
      removed = null;
    }
    release();
    if (removed != null) {
      removeEntity(removed);
    }
  }

  private void runAt(Location at, Runnable action) {
    if (ServerUtil.isFolia() && at != null && !Bukkit.isOwnedByCurrentRegion(at)) {
      Bukkit.getRegionScheduler().run(plugin, at, task -> action.run());
    } else {
      action.run();
    }
  }

  private void removeEntity(Mannequin target) {
    try {
      if (ServerUtil.isFolia() && !Bukkit.isOwnedByCurrentRegion(target)) {
        // Scripts unload on another thread than the one that owns the entity
        target.getScheduler().run(plugin, task -> target.remove(), null);
      } else {
        target.remove();
      }
    } catch (Throwable t) {
      plugin.debug("Could not remove mannequin entity: " + t.getMessage());
    }
  }

  /** Forget the entity without touching it, because it was removed or died. */
  void release() {
    spawned = false;
    missing = false;
    stopMotion();
    removeHologram();
    ConversationRunner talking = conversation;
    if (talking != null) {
      talking.endAll();
    }
    MannequinListener.unregister(this);
    if (helper != null) {
      helper.untrack(this);
    }
    entity = null;
  }

  // ==========================================
  // Chunk Unloading
  // ==========================================

  /**
   * The entity left the world without being removed for good. A persistent one is saved with its
   * chunk and returns by itself; any other is gone and has to be spawned again.
   */
  void entityLeft() {
    if (!spawned || entity == null) return;
    if (entity.getHealth() <= 0) {
      // Its chunk unloaded during the death animation
      release();
      return;
    }
    missing = true;
    stopMotion();
    updatePosition(entity.getLocation());
    readFromEntity(entity);
    if (!persistent) {
      MannequinListener.awaitChunk(this);
    }
  }

  /** The entity is back, possibly as a new object: its chunk loaded or it changed worlds. */
  void entityReturned(Mannequin returned) {
    if (!spawned) return;
    MannequinListener.stopAwaiting(this);
    entity = returned;
    updatePosition(returned.getLocation());
    missing = false;
    visibility.applyTo(plugin, returned);
    stopMotion();
    startMotion();
  }

  /** Take over a position but keep the direction the mannequin was set to face. */
  private void updatePosition(Location current) {
    if (location != null) {
      current.setYaw(location.getYaw());
      current.setPitch(location.getPitch());
    }
    location = current;
  }

  /** Spawn the mannequin again now that its chunk is loaded. */
  void restore(World world) {
    if (!spawned || !missing) return;
    location.setWorld(world);
    MannequinListener.unregister(this);
    spawnEntity();
  }

  private void abandonMissing() {
    MannequinListener.stopAwaiting(this);
    if (persistent) {
      // Its entity is still saved in the unloaded chunk and has to go when that loads
      MannequinListener.discardWhenLoaded(getUniqueId());
    }
    MannequinListener.unregister(this);
  }

  private void relocateMissing() {
    abandonMissing();
    MannequinListener.awaitChunk(this);
    MannequinListener.restoreIfLoaded(plugin, this);
  }

  /** Alias for {@link #remove()}. */
  public void destroy() {
    remove();
  }

  public boolean isSpawned() {
    return spawned && !missing && entity != null && entity.isValid();
  }

  public boolean isValid() {
    return isSpawned();
  }

  public Mannequin getEntity() {
    return entity;
  }

  public Mannequin getBukkitEntity() {
    return entity;
  }

  public Mannequin entity() {
    return entity;
  }

  public Mannequin get() {
    return entity;
  }

  public UUID getUniqueId() {
    return entity != null ? entity.getUniqueId() : null;
  }

  public UUID getId() {
    return getUniqueId();
  }
}
