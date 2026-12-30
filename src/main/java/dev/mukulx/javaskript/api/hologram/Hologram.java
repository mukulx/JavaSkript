package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;

/**
 * Modern, high-performance Hologram built on native Minecraft Display Entities.
 *
 * <p>Supports zero-lag Text Displays, 3D Item Displays, and Block Displays with full customization
 * (billboarding, scaling, transparency, glowing, shadows, dynamic text).
 */
public class Hologram {

  private final JavaSkriptPlugin plugin;
  private final Set<Hologram> active;
  private volatile Location location;
  private double lineSpacing = 0.28;
  private final List<HologramLine> lines = new CopyOnWriteArrayList<>();
  private volatile boolean spawned = false;
  private Consumer<Display> spawnHook = null;

  // Defaults applied to new lines
  private Display.Billboard defaultBillboard = Display.Billboard.CENTER;
  private Color defaultBackgroundColor = Color.fromARGB(0, 0, 0, 0);
  private boolean defaultBackground = false;
  private boolean defaultShadow = true;
  private boolean defaultSeeThrough = false;
  private double defaultScale = 1.0;
  private boolean defaultGlowing = false;
  private Color defaultGlowColor = null;
  private float defaultViewRange = 1.0f;

  // Auto update task
  private BukkitTask bukkitTask = null;
  private Object foliaTask = null;
  private long updateTicks = 0;

  // Only for holograms that move or can be clicked
  private volatile HologramAnimator animator;
  private volatile HologramClicks clicks;

  public Hologram(JavaSkriptPlugin plugin, Location location) {
    this(plugin, location, new HashSet<>());
  }

  /**
   * @param active where it is listed from when it is spawned until it is removed
   */
  public Hologram(JavaSkriptPlugin plugin, Location location, Set<Hologram> active) {
    this.plugin = plugin;
    this.active = active;
    this.location = location != null ? location.clone() : null;
  }

  // ==========================================
  // Line Adders & Setters
  // ==========================================

  public Hologram line(String text) {
    TextHologramLine line = new TextHologramLine(text);
    applyDefaults(line);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram line(Component text) {
    TextHologramLine line = new TextHologramLine(text);
    applyDefaults(line);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram line(Supplier<String> dynamicText) {
    TextHologramLine line = new TextHologramLine(dynamicText);
    applyDefaults(line);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram line(int index, String text) {
    return setLine(index, text);
  }

  public Hologram line(int index, Component text) {
    return setLine(index, text);
  }

  public Hologram item(ItemStack item) {
    ItemHologramLine line = new ItemHologramLine(item);
    line.billboard(defaultBillboard);
    line.scale(defaultScale * 0.6);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram item(ItemStack item, double scale) {
    ItemHologramLine line = new ItemHologramLine(item, scale);
    line.billboard(defaultBillboard);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram item(ItemStack item, ItemDisplay.ItemDisplayTransform transform) {
    ItemHologramLine line = new ItemHologramLine(item);
    line.transform(transform);
    line.billboard(defaultBillboard);
    line.scale(defaultScale * 0.6);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram item(ItemStack item, boolean followCamera) {
    return item(
        item,
        defaultScale * 0.6,
        followCamera ? Display.Billboard.CENTER : Display.Billboard.FIXED);
  }

  public Hologram item(ItemStack item, double scale, boolean followCamera) {
    return item(item, scale, followCamera ? Display.Billboard.CENTER : Display.Billboard.FIXED);
  }

  public Hologram item(ItemStack item, Display.Billboard billboard) {
    return item(item, defaultScale * 0.6, billboard);
  }

  public Hologram item(ItemStack item, double scale, Display.Billboard billboard) {
    ItemHologramLine line = new ItemHologramLine(item, scale);
    line.billboard(billboard);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  /**
   * Add a floating 3D item that stays fixed in world space (does NOT rotate to follow player
   * camera).
   */
  public Hologram itemFixed(ItemStack item) {
    return item(item, defaultScale * 0.6, Display.Billboard.FIXED);
  }

  /** Add a floating 3D item with custom scale that stays fixed in world space. */
  public Hologram itemFixed(ItemStack item, double scale) {
    return item(item, scale, Display.Billboard.FIXED);
  }

  /**
   * Add a block that keeps its direction instead of turning to the player.
   *
   * @param size 1 is as large as a real block
   */
  public Hologram blockFixed(Material material, double size) {
    BlockHologramLine line = new BlockHologramLine(material);
    line.scale(size);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    return addLine(line);
  }

  public Hologram block(Material material) {
    BlockHologramLine line = new BlockHologramLine(material);
    line.billboard(defaultBillboard);
    line.scale(defaultScale * 0.5);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram block(BlockData blockData) {
    BlockHologramLine line = new BlockHologramLine(blockData);
    line.billboard(defaultBillboard);
    line.scale(defaultScale * 0.5);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
    lines.add(line);
    if (spawned) respawn();
    return this;
  }

  public Hologram addLine(HologramLine line) {
    if (line != null) {
      lines.add(line);
      if (spawned) respawn();
    }
    return this;
  }

  public Hologram setLine(int index, String text) {
    if (index >= 0 && index < lines.size()) {
      HologramLine current = lines.get(index);
      if (current instanceof TextHologramLine textLine) {
        textLine.text(text);
        refreshClickArea();
      } else {
        TextHologramLine newLine = new TextHologramLine(text);
        applyDefaults(newLine);
        lines.set(index, newLine);
        if (spawned) respawn();
      }
    }
    return this;
  }

  public Hologram setLine(int index, Component text) {
    if (index >= 0 && index < lines.size()) {
      HologramLine current = lines.get(index);
      if (current instanceof TextHologramLine textLine) {
        textLine.text(text);
        refreshClickArea();
      } else {
        TextHologramLine newLine = new TextHologramLine(text);
        applyDefaults(newLine);
        lines.set(index, newLine);
        if (spawned) respawn();
      }
    }
    return this;
  }

  public Hologram setLine(int index, ItemStack item) {
    if (index >= 0 && index < lines.size()) {
      HologramLine current = lines.get(index);
      if (current instanceof ItemHologramLine itemLine) {
        itemLine.item(item);
        refreshClickArea();
      } else {
        ItemHologramLine newLine = new ItemHologramLine(item);
        lines.set(index, newLine);
        if (spawned) respawn();
      }
    }
    return this;
  }

  public Hologram removeLine(int index) {
    if (index >= 0 && index < lines.size()) {
      HologramLine removed = lines.remove(index);
      removed.despawn();
      if (spawned) reposition();
    }
    return this;
  }

  public Hologram clearLines() {
    despawn();
    lines.clear();
    return this;
  }

  // ==========================================
  // Customization & Properties
  // ==========================================

  public Hologram lineSpacing(double spacing) {
    this.lineSpacing = spacing;
    if (spawned) reposition();
    return this;
  }

  public Hologram billboard(Display.Billboard billboard) {
    this.defaultBillboard = billboard;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) {
        tl.billboard(billboard);
      } else if (line instanceof ItemHologramLine il) {
        if (!il.hasCustomBillboard()) {
          il.billboard(billboard);
        }
      } else if (line instanceof BlockHologramLine bl) {
        // Blocks remain fixed unless explicitly overridden
      }
    }
    return this;
  }

  /** Set billboard mode specifically for text lines (e.g. CENTER so text always faces player). */
  public Hologram textBillboard(Display.Billboard billboard) {
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.billboard(billboard);
    }
    return this;
  }

  /**
   * Set billboard mode specifically for 3D item lines (e.g. FIXED so items do not follow camera).
   */
  public Hologram itemBillboard(Display.Billboard billboard) {
    for (HologramLine line : lines) {
      if (line instanceof ItemHologramLine il) il.billboard(billboard);
    }
    return this;
  }

  public Hologram backgroundColor(Color color) {
    this.defaultBackgroundColor = color;
    this.defaultBackground = false;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.backgroundColor(color);
    }
    return this;
  }

  public Hologram transparentBackground() {
    return backgroundColor(Color.fromARGB(0, 0, 0, 0));
  }

  public Hologram defaultBackground(boolean defaultBackground) {
    this.defaultBackground = defaultBackground;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.defaultBackground(defaultBackground);
    }
    return this;
  }

  public Hologram shadow(boolean shadow) {
    this.defaultShadow = shadow;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.shadow(shadow);
    }
    return this;
  }

  public Hologram seeThrough(boolean seeThrough) {
    this.defaultSeeThrough = seeThrough;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.seeThrough(seeThrough);
    }
    return this;
  }

  public Hologram scale(double scale) {
    this.defaultScale = scale;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.scale(scale);
      else if (line instanceof ItemHologramLine il) il.scale(scale * 0.6);
      else if (line instanceof BlockHologramLine bl) bl.scale(scale * 0.5);
    }
    if (spawned) reposition();
    return this;
  }

  public Hologram glowing(boolean glowing) {
    this.defaultGlowing = glowing;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.glowing(glowing);
      else if (line instanceof ItemHologramLine il) il.glowing(glowing);
      else if (line instanceof BlockHologramLine bl) bl.glowing(glowing);
    }
    return this;
  }

  public Hologram glowColor(Color glowColor) {
    this.defaultGlowColor = glowColor;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.glowColor(glowColor);
      else if (line instanceof ItemHologramLine il) il.glowColor(glowColor);
      else if (line instanceof BlockHologramLine bl) bl.glowColor(glowColor);
    }
    return this;
  }

  public Hologram viewRange(float viewRange) {
    this.defaultViewRange = viewRange;
    for (HologramLine line : lines) {
      if (line instanceof TextHologramLine tl) tl.viewRange(viewRange);
      else if (line instanceof ItemHologramLine il) il.viewRange(viewRange);
      else if (line instanceof BlockHologramLine bl) bl.viewRange(viewRange);
    }
    return this;
  }

  /** Configure every display entity of this hologram, each time one is spawned. */
  public Hologram onSpawn(Consumer<Display> hook) {
    this.spawnHook = hook;
    return this;
  }

  /** Auto-update dynamic text lines every {@code ticks}. */
  public Hologram updateInterval(long ticks) {
    stopUpdateTask();
    this.updateTicks = ticks;
    if (ticks > 0) {
      if (ServerUtil.isFolia()) {
        try {
          // Lines are entities owned by the region at the hologram, not the global region
          if (location == null || location.getWorld() == null) {
            plugin.debug("Hologram has no location yet; dynamic lines will not auto-update");
          } else {
            this.foliaTask =
                Bukkit.getRegionScheduler()
                    .runAtFixedRate(
                        plugin,
                        location,
                        task -> {
                          // While it slides, it may already be in another region
                          if (Bukkit.isOwnedByCurrentRegion(this.location)) {
                            update();
                          }
                        },
                        ticks,
                        ticks);
          }
        } catch (Exception e) {
          plugin.debug("Could not schedule Folia hologram update task: " + e.getMessage());
        }
      } else {
        this.bukkitTask =
            Bukkit.getScheduler()
                .runTaskTimer(
                    plugin,
                    () -> {
                      update();
                    },
                    ticks,
                    ticks);
      }
    }
    return this;
  }

  // ==========================================
  // Lifecycle & Spawning
  // ==========================================

  public Hologram spawn() {
    if (location == null || location.getWorld() == null) {
      return this;
    }
    despawn();
    this.spawned = true;
    active.add(this);
    HologramChunkListener.track(this);
    layOut(false);
    return this;
  }

  public void respawn() {
    if (spawned) {
      spawn();
    }
  }

  public void despawn() {
    this.spawned = false;
    HologramChunkListener.untrack(this);
    HologramAnimator moving = animator;
    if (moving != null) {
      moving.pause();
    }
    HologramClicks area = clicks;
    if (area != null) {
      area.despawn();
    }
    for (HologramLine line : lines) {
      line.despawn();
    }
  }

  /** Remove the hologram for good. Safe to call from any thread that may use the server API. */
  public void remove() {
    active.remove(this);
    stopUpdateTask();
    HologramAnimator moving = animator;
    if (moving != null) {
      moving.close();
    }
    HologramClicks area = clicks;
    if (area != null) {
      area.close();
    }
    if (spawned && ServerUtil.isFolia() && !Bukkit.isOwnedByCurrentRegion(location)) {
      // Scripts unload on another thread than the one that owns the entities
      try {
        Bukkit.getRegionScheduler().run(plugin, location, task -> removeLines());
        return;
      } catch (IllegalStateException | org.bukkit.plugin.IllegalPluginAccessException e) {
        plugin.debug("Leaving hologram to the server shutdown: " + e.getMessage());
      }
    }
    removeLines();
  }

  private void removeLines() {
    despawn();
    lines.clear();
    // In case it is used again
    animator = null;
    clicks = null;
  }

  public void delete() {
    remove();
  }

  public void teleport(Location newLocation) {
    if (newLocation == null) return;
    HologramAnimator moving = animator;
    if (moving != null) {
      moving.change(HologramMotion::stopSlide);
    }
    HologramChunkListener.untrack(this);
    this.location = newLocation.clone();
    if (spawned) {
      HologramChunkListener.track(this);
    }
    reposition();
    followRegion();
  }

  /** Update the lines from the region that owns them now. */
  void followRegion() {
    if (foliaTask != null) {
      updateInterval(updateTicks);
    }
  }

  public void update() {
    for (HologramLine line : lines) {
      line.update();
    }
    refreshClickArea();
  }

  /** Run on the thread of its location, with its lines there if the chunk is loaded. */
  void continueAt(Runnable action) {
    if (!location.isWorldLoaded()) {
      return;
    }
    Bukkit.getRegionScheduler()
        .run(
            plugin,
            location,
            task -> {
              if (spawned && location.isWorldLoaded() && location.isChunkLoaded()) {
                reposition(); // a line may still be on its way to somewhere in between
              }
              action.run();
            });
  }

  /** Spawn the lines whose entities went away with their chunk. */
  void restore() {
    layOut(false);
  }

  private void reposition() {
    layOut(true);
  }

  private void layOut(boolean moveSpawned) {
    if (!spawned || location == null) return;
    HologramAnimator moving = animator;
    forEachPlace(
        moving != null ? moving.sizeNow() : 1,
        (line, place) -> {
          if (line.isSpawned() || HologramEntities.exists(line.getEntity())) {
            if (moveSpawned) {
              line.teleport(place);
            }
          } else {
            spawnLine(line, place);
          }
        });
    if (moving != null) {
      moving.spawned();
    }
    refreshClickArea();
  }

  /** Lines are placed downwards from the location. */
  void forEachPlace(double size, BiConsumer<HologramLine, Location> action) {
    double below = 0;
    for (HologramLine line : lines) {
      Location place = location.clone();
      place.setY(place.getY() - below * size);
      action.accept(line, place);
      below += line.getHeight() + lineSpacing;
    }
  }

  private void spawnLine(HologramLine line, Location at) {
    HologramAnimator moving = animator;
    if (moving != null) {
      line.spawn(at, display -> moving.dress(line, display));
    } else {
      line.spawn(at);
    }
    if (spawnHook != null && line.getEntity() != null) {
      spawnHook.accept(line.getEntity());
    }
  }

  // ==========================================
  // Movement
  // ==========================================

  /** Turn items and blocks all the time, one turn in 4 seconds. Text stays readable. */
  public Hologram spin() {
    return spin(4);
  }

  /**
   * Turn items and blocks all the time, clockwise seen from above. Text stays readable. While they
   * turn, they no longer follow the player's camera.
   *
   * @param secondsPerTurn less is faster, a negative number turns the other way
   */
  public Hologram spin(double secondsPerTurn) {
    if (Math.abs(secondsPerTurn) < 0.25) {
      throw new IllegalArgumentException("A turn takes at least 0.25 seconds");
    }
    animator().spin(ticks(secondsPerTurn));
    return this;
  }

  /** Stop {@link #spin()}. It stays the way it points at that moment. */
  public Hologram stopSpin() {
    animator().spin(0);
    return this;
  }

  /** Float gently up and down all the time. */
  public Hologram bob() {
    return bob(0.1, 3);
  }

  /**
   * Float up and down all the time.
   *
   * @param height how far up and how far down, in blocks
   * @param seconds for one time up and down
   */
  public Hologram bob(double height, double seconds) {
    if (!(seconds >= 0.5)) {
      throw new IllegalArgumentException("Going up and down takes at least 0.5 seconds");
    }
    animator().change(motion -> motion.bob(height, ticks(seconds)));
    refreshClickArea();
    return this;
  }

  public Hologram stopBob() {
    animator().change(motion -> motion.bob(0, 0));
    refreshClickArea();
    return this;
  }

  /**
   * Slide by some blocks, once. Several slides add up, also while one is still going on, so {@code
   * slide(0, 3, 0, 1)} and later {@code slide(0, -3, 0, 1)} always leads back to the start.
   */
  public Hologram slide(double x, double y, double z, double seconds) {
    if (location == null) return this;
    if (ticks(seconds) == 0) {
      teleport(getLocation().add(x, y, z));
    } else {
      animator().slide(x, y, z, ticks(seconds));
    }
    return this;
  }

  /** Slide to a place, once. In another world, it is there at once. */
  public Hologram slideTo(Location target, double seconds) {
    if (target == null) return this;
    if (location == null
        || ticks(seconds) == 0
        || !Objects.equals(target.getWorld(), location.getWorld())) {
      teleport(target);
    } else {
      animator()
          .slideTo(new double[] {target.getX(), target.getY(), target.getZ()}, ticks(seconds));
    }
    return this;
  }

  /**
   * Turn once, clockwise seen from above. Text only turns with {@code Display.Billboard.FIXED},
   * because it faces the player otherwise.
   */
  public Hologram turn(double degrees, double seconds) {
    animator().turn(degrees, ticks(seconds));
    return this;
  }

  /**
   * Grow or shrink once.
   *
   * @param size 1 is the normal size and 0 can't be seen
   */
  public Hologram grow(double size, double seconds) {
    if (!(size >= 0)) {
      throw new IllegalArgumentException("Size can't be negative: " + size);
    }
    animator().grow(size, ticks(seconds));
    return this;
  }

  /**
   * Run something once, when every slide, turn and change of size so far is over. Runs right away
   * if nothing is moving. Movements wait while the chunk is not loaded.
   */
  public Hologram then(Runnable action) {
    if (action != null) {
      animator().then(action);
    }
    return this;
  }

  /** Stop every movement where it is now, and forget what {@link #then} was going to run. */
  public Hologram stopMoving() {
    HologramAnimator moving = animator;
    if (moving != null) {
      moving.stop();
      refreshClickArea();
    }
    return this;
  }

  private static double ticks(double seconds) {
    if (!Double.isFinite(seconds)) {
      throw new IllegalArgumentException("Not a time: " + seconds);
    }
    return seconds * 20;
  }

  private synchronized HologramAnimator animator() {
    if (animator == null) {
      animator = new HologramAnimator(plugin, this);
    }
    return animator;
  }

  double[] position() {
    return new double[] {location.getX(), location.getY(), location.getZ()};
  }

  void position(double[] position) {
    Location old = location;
    Location next = old.clone();
    next.set(position[0], position[1], position[2]);
    boolean otherChunk =
        old.getBlockX() >> 4 != next.getBlockX() >> 4
            || old.getBlockZ() >> 4 != next.getBlockZ() >> 4;
    if (otherChunk) {
      HologramChunkListener.untrack(this);
    }
    location = next;
    if (otherChunk && spawned) {
      HologramChunkListener.track(this);
    }
  }

  // ==========================================
  // Clicks
  // ==========================================

  /** Run something when a player clicks it, with either mouse button. */
  public Hologram onClick(Consumer<Player> action) {
    onLeftClick(action);
    return onRightClick(action);
  }

  public Hologram onLeftClick(Consumer<Player> action) {
    if (action != null) {
      clicks().onLeft(action);
      refreshClickArea();
    }
    return this;
  }

  public Hologram onRightClick(Consumer<Player> action) {
    if (action != null) {
      clicks().onRight(action);
      refreshClickArea();
    }
    return this;
  }

  /**
   * Set how large the area is that can be clicked, in blocks. Without this, it fits the lines. It
   * is centered on them, and players can't reach blocks behind it.
   */
  public Hologram clickArea(double width, double height) {
    clicks().size(width, height);
    refreshClickArea();
    return this;
  }

  /** Forget all click actions, so nothing is in the way of players any more. */
  public Hologram clearClicks() {
    HologramClicks cleared = clicks;
    if (cleared != null) {
      cleared.close();
      cleared.despawn();
    }
    return this;
  }

  private synchronized HologramClicks clicks() {
    if (clicks == null) {
      clicks = new HologramClicks(plugin, this);
    }
    return clicks;
  }

  private void refreshClickArea() {
    HologramClicks area = clicks;
    if (area != null && spawned) {
      area.update();
    }
  }

  void moveClickArea(double[] position, double size) {
    HologramClicks area = clicks;
    if (area != null) {
      area.update(position, size);
    }
  }

  /** How a line looks without movement, and how far the hologram floats up and down. */
  Transformation still(HologramLine line, Display display) {
    HologramAnimator moving = animator;
    return moving != null ? moving.still(line, display) : display.getTransformation();
  }

  double bobHeight() {
    HologramAnimator moving = animator;
    return moving != null ? moving.bobHeight() : 0;
  }

  double sizeNow() {
    HologramAnimator moving = animator;
    return moving != null ? moving.sizeNow() : 1;
  }

  private void applyDefaults(TextHologramLine line) {
    line.billboard(defaultBillboard);
    line.defaultBackground(defaultBackground);
    if (!defaultBackground && defaultBackgroundColor != null) {
      line.backgroundColor(defaultBackgroundColor);
    }
    line.shadow(defaultShadow);
    line.seeThrough(defaultSeeThrough);
    line.scale(defaultScale);
    line.glowing(defaultGlowing);
    line.glowColor(defaultGlowColor);
    line.viewRange(defaultViewRange);
  }

  private void stopUpdateTask() {
    if (bukkitTask != null) {
      bukkitTask.cancel();
      bukkitTask = null;
    }
    if (foliaTask != null) {
      try {
        ((io.papermc.paper.threadedregions.scheduler.ScheduledTask) foliaTask).cancel();
      } catch (Exception ignored) {
      }
      foliaTask = null;
    }
  }

  // ==========================================
  // Getters
  // ==========================================

  public boolean isSpawned() {
    return spawned;
  }

  public Location getLocation() {
    return location != null ? location.clone() : null;
  }

  public int getLinesCount() {
    return lines.size();
  }

  public List<HologramLine> getLines() {
    return Collections.unmodifiableList(lines);
  }

  public List<Display> getEntities() {
    List<Display> entities = new ArrayList<>();
    for (HologramLine line : lines) {
      if (line.getEntity() != null && line.getEntity().isValid()) {
        entities.add(line.getEntity());
      }
    }
    return entities;
  }
}
