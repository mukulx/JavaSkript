package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;

/**
 * What players click: an invisible {@link Interaction} around the lines of one hologram, because
 * displays can't be clicked.
 */
final class HologramClicks {

  /** Smaller things are hard to hit. */
  private static final double SMALLEST = 0.5;

  private static final Map<UUID, HologramClicks> AREAS = new ConcurrentHashMap<>();

  /** Heights are seen from the location of the hologram. */
  record Area(double width, double bottom, double top) {

    Area with(Area other) {
      return new Area(
          Math.max(width, other.width), Math.min(bottom, other.bottom), Math.max(top, other.top));
    }

    double height() {
      return top - bottom;
    }

    Area atLeast(double width, double height) {
      double more = Math.max(0, height - height()) / 2;
      return new Area(Math.max(this.width, width), bottom - more, top + more);
    }
  }

  private final JavaSkriptPlugin plugin;
  private final Hologram hologram;
  private final List<Consumer<Player>> left = new CopyOnWriteArrayList<>();
  private final List<Consumer<Player>> right = new CopyOnWriteArrayList<>();
  private volatile double fixedWidth;
  private volatile double fixedHeight;
  private Interaction entity;
  private Area lastArea;

  HologramClicks(JavaSkriptPlugin plugin, Hologram hologram) {
    this.plugin = plugin;
    this.hologram = hologram;
  }

  void onLeft(Consumer<Player> action) {
    left.add(action);
  }

  void onRight(Consumer<Player> action) {
    right.add(action);
  }

  void size(double width, double height) {
    if (!(width > 0 && height > 0)) {
      throw new IllegalArgumentException("A click area needs a width and height above 0");
    }
    fixedWidth = width;
    fixedHeight = height;
  }

  /** Forget what clicks do. */
  void close() {
    left.clear();
    right.clear();
  }

  synchronized void despawn() {
    if (entity != null) {
      AREAS.remove(entity.getUniqueId());
      HologramEntities.remove(entity);
      entity = null;
    }
  }

  void update() {
    update(hologram.position(), hologram.sizeNow());
  }

  /** Fit the area to the lines. */
  synchronized void update(double[] position, double size) {
    if (left.isEmpty() && right.isEmpty()) {
      return;
    }
    Area area = measure(size);
    if (area == null) {
      // Not loaded, or on the way to another region
      area = ServerUtil.isFolia() ? lastArea : null;
    }
    if (area == null) {
      return;
    }
    lastArea = area;
    Area now = area;
    Location place = hologram.getLocation();
    place.set(position[0], position[1] + area.bottom, position[2]);
    place.setRotation(0, 0);
    if (!HologramEntities.tryRun(entity, here -> change(here, now, place))) {
      despawn();
      if (!place.isChunkLoaded()) {
        return;
      }
      if (!ServerUtil.isFolia() || Bukkit.isOwnedByCurrentRegion(place)) {
        spawn(place, now);
      } else {
        Bukkit.getRegionScheduler().run(plugin, place, task -> spawnLater(place, now));
      }
    }
  }

  private static void change(Interaction entity, Area area, Location place) {
    resize(entity, area);
    if (entity.getLocation().distanceSquared(place) > 1e-4) {
      HologramEntities.teleport(entity, place);
    }
  }

  private synchronized void spawnLater(Location place, Area area) {
    if (entity == null && hologram.isSpawned() && !(left.isEmpty() && right.isEmpty())) {
      spawn(place, area);
      update(); // it may have moved on
    }
  }

  private void spawn(Location place, Area area) {
    entity =
        place
            .getWorld()
            .spawn(
                place,
                Interaction.class,
                created -> {
                  created.setPersistent(false);
                  created.setResponsive(true); // the hand of the player moves
                  resize(created, area);
                });
    AREAS.put(entity.getUniqueId(), this);
  }

  private static void resize(Interaction entity, Area area) {
    entity.setInteractionWidth((float) area.width);
    entity.setInteractionHeight((float) area.height());
  }

  private Area measure(double size) {
    Area[] text = new Area[1];
    Area[] body = new Area[1];
    double top = hologram.position()[1];
    hologram.forEachPlace(
        size,
        (line, place) -> {
          Display display = line.getEntity();
          if (!HologramEntities.isHere(display)) {
            return;
          }
          Area area = measure(display, hologram.still(line, display), size, place.getY() - top);
          Area[] kind = display instanceof TextDisplay ? text : body;
          kind[0] = kind[0] == null ? area : kind[0].with(area);
        });
    if (text[0] == null && body[0] == null) {
      return null;
    }
    // It is as deep as it is wide, so long text would be in the way of everything around it
    double widest = body[0] != null ? Math.max(1, body[0].width) : 2;
    Area all = body[0] == null ? text[0] : text[0] == null ? body[0] : text[0].with(body[0]);
    double smallest = SMALLEST * Math.min(1, size);
    all = new Area(Math.min(all.width, widest), all.bottom, all.top).atLeast(smallest, smallest);
    if (fixedWidth > 0) {
      double middle = (all.bottom + all.top) / 2;
      double height = fixedHeight * size;
      all = new Area(fixedWidth * size, middle - height / 2, middle + height / 2);
    }
    double bob = hologram.bobHeight();
    return new Area(all.width, all.bottom - bob, all.top + bob);
  }

  /** How much room a display takes, about. The server doesn't know what it looks like. */
  static Area measure(Display display, Transformation still, double size, double y) {
    double wide = Math.max(still.getScale().x, still.getScale().z) * size;
    double high = still.getScale().y * size;
    double bottom = y + still.getTranslation().y * size;
    if (display instanceof TextDisplay text) {
      String plain = PlainTextComponentSerializer.plainText().serialize(text.text());
      int widest = 0;
      int rows = 0;
      for (String row : plain.split("\n", -1)) {
        int pixels = widthOf(row);
        rows += Math.max(1, (int) Math.ceil(pixels / (double) Math.max(1, text.getLineWidth())));
        widest = Math.max(widest, Math.min(pixels, text.getLineWidth()));
      }
      // A pixel of text is 1/40 of a block, a row has 10
      return new Area(widest / 40.0 * wide, bottom, bottom + rows / 4.0 * high);
    }
    if (display instanceof ItemDisplay item) {
      if (item.getItemDisplayTransform() != ItemDisplay.ItemDisplayTransform.GROUND) {
        return new Area(wide, bottom - high / 2, bottom + high / 2);
      }
      // Lying on the ground, items are drawn at half their size and blocks at a quarter
      return item.getItemStack().getType().isSolid()
          ? new Area(wide / 4, bottom + high / 16, bottom + high * 5 / 16)
          : new Area(wide / 2, bottom - high / 8, bottom + high * 3 / 8);
    }
    return display instanceof BlockDisplay
        ? new Area(wide, bottom, bottom + high)
        : new Area(wide, bottom, bottom);
  }

  private static int widthOf(String text) {
    int pixels = 0;
    for (int i = 0; i < text.length(); i++) {
      pixels += "il.,:;'|! ".indexOf(text.charAt(i)) >= 0 ? 3 : 6;
    }
    return pixels;
  }

  // ==========================================
  // Clicks
  // ==========================================

  void leftClick(Player player) {
    click(left, player);
  }

  void rightClick(Player player) {
    click(right, player);
  }

  private void click(List<Consumer<Player>> actions, Player player) {
    if (player.getGameMode() == GameMode.SPECTATOR || !isVisibleTo(player)) {
      return;
    }
    for (Consumer<Player> action : actions) {
      try {
        action.accept(player);
      } catch (Throwable t) {
        ScriptErrorFormatter.log(plugin, "hologram click", t);
      }
    }
  }

  /** Scripts can hide the lines from some players. */
  private boolean isVisibleTo(Player player) {
    for (HologramLine line : hologram.getLines()) {
      if (line.getEntity() != null && player.canSee(line.getEntity())) {
        return true;
      }
    }
    return false;
  }

  static HologramClicks of(Entity entity) {
    return entity instanceof Interaction ? AREAS.get(entity.getUniqueId()) : null;
  }
}
