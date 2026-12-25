package dev.mukulx.javaskript.api.mannequin;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Event listener managing player interactions and attacks on custom JavaSkript mannequins. */
public class MannequinListener implements Listener {

  private final JavaSkriptPlugin plugin;
  private static final Map<UUID, CustomMannequin> REGISTRY = new ConcurrentHashMap<>();
  private static final Map<UUID, Long> LAST_CLICK = new ConcurrentHashMap<>();
  // Mannequins whose entity was dropped with its chunk
  private static final Map<ChunkKey, Set<CustomMannequin>> AWAITING = new ConcurrentHashMap<>();
  // Saved entities of mannequins that were removed while their chunk was unloaded
  private static final Set<UUID> DISCARDED = ConcurrentHashMap.newKeySet();

  private record ChunkKey(UUID world, int x, int z) {
    static ChunkKey of(Location location) {
      return new ChunkKey(
          location.getWorld().getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }
  }

  public MannequinListener(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
  }

  public static void register(CustomMannequin mannequin) {
    if (mannequin != null && mannequin.getUniqueId() != null) {
      REGISTRY.put(mannequin.getUniqueId(), mannequin);
    }
  }

  /** Register a wrapped entity, unless a mannequin with its own handlers already controls it. */
  public static void registerWrapped(CustomMannequin mannequin) {
    if (mannequin.getUniqueId() != null) {
      REGISTRY.putIfAbsent(mannequin.getUniqueId(), mannequin);
    }
  }

  public static void unregister(CustomMannequin mannequin) {
    if (mannequin != null && mannequin.getUniqueId() != null) {
      REGISTRY.remove(mannequin.getUniqueId(), mannequin);
    }
  }

  /** Spawn the mannequin again as soon as the chunk at its location loads. */
  static void awaitChunk(CustomMannequin mannequin) {
    Location location = mannequin.location();
    if (location == null || !location.isWorldLoaded()) {
      return;
    }
    AWAITING.compute(
        ChunkKey.of(location),
        (key, waiting) -> {
          Set<CustomMannequin> set = waiting != null ? waiting : ConcurrentHashMap.newKeySet();
          set.add(mannequin);
          return set;
        });
  }

  static void stopAwaiting(CustomMannequin mannequin) {
    for (ChunkKey key : AWAITING.keySet()) {
      AWAITING.computeIfPresent(
          key,
          (k, waiting) -> {
            waiting.remove(mannequin);
            return waiting.isEmpty() ? null : waiting;
          });
    }
  }

  /** Remove a saved entity the next time its chunk loads it. */
  static void discardWhenLoaded(UUID uuid) {
    if (uuid != null) {
      DISCARDED.add(uuid);
    }
  }

  static void restoreIfLoaded(JavaSkriptPlugin plugin, CustomMannequin mannequin) {
    Location location = mannequin.location();
    if (location != null && location.isWorldLoaded() && location.isChunkLoaded()) {
      restoreLater(plugin, mannequin, location.getWorld());
    }
  }

  private static void restoreLater(
      JavaSkriptPlugin plugin, CustomMannequin mannequin, World world) {
    Location location = mannequin.location();
    location.setWorld(world);
    // One tick later, when the chunk is completely available
    Bukkit.getRegionScheduler()
        .runDelayed(
            plugin,
            location,
            task -> {
              // If the chunk is gone again, the mannequin keeps waiting for the next load
              if (location.isChunkLoaded()) {
                stopAwaiting(mannequin);
                mannequin.restore(world);
              }
            },
            1L);
  }

  public static CustomMannequin get(UUID uuid) {
    return uuid != null ? REGISTRY.get(uuid) : null;
  }

  public static void clearRegistry() {
    REGISTRY.clear();
    LAST_CLICK.clear();
    AWAITING.clear();
    DISCARDED.clear();
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
  public void onPlayerInteract(PlayerInteractEntityEvent event) {
    Entity clicked = event.getRightClicked();
    if (!(clicked instanceof Mannequin)) {
      return;
    }

    CustomMannequin custom = REGISTRY.get(clicked.getUniqueId());
    if (custom == null) {
      return;
    }

    // Cancel default equipment manipulation if locked
    if (custom.isEquipmentLocked()) {
      event.setCancelled(true);
    }

    Player player = event.getPlayer();
    EquipmentSlot hand = event.getHand();

    // Debounce duplicate interaction packets (client sends main-hand and off-hand sequentially)
    long now = System.currentTimeMillis();
    Long last = LAST_CLICK.put(player.getUniqueId(), now);
    boolean debounced = (last != null && (now - last) < 200);

    // Call hand-specific interact callback
    custom.handleInteract(player, hand);

    // Trigger main click action once per click
    if (hand == EquipmentSlot.HAND && !debounced) {
      custom.handleClick(player);
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
  public void onPlayerAttack(PrePlayerAttackEntityEvent event) {
    Entity entity = event.getAttacked();
    if (!(entity instanceof Mannequin)) {
      return;
    }

    CustomMannequin custom = REGISTRY.get(entity.getUniqueId());
    if (custom == null) {
      return;
    }

    if (custom.isInvulnerable()) {
      event.setCancelled(true);
    }

    custom.handleAttack(event.getPlayer());
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
  public void onEntityDamage(EntityDamageByEntityEvent event) {
    Entity entity = event.getEntity();
    if (!(entity instanceof Mannequin)) {
      return;
    }

    CustomMannequin custom = REGISTRY.get(entity.getUniqueId());
    if (custom == null) {
      return;
    }

    if (custom.isInvulnerable()) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onEntityRemove(EntityRemoveEvent event) {
    if (event.getCause() != EntityRemoveEvent.Cause.UNLOAD) {
      CustomMannequin custom = REGISTRY.get(event.getEntity().getUniqueId());
      if (custom != null) {
        custom.release();
      }
    }
  }

  // Also called for removed entities, but those were released by the event above
  @EventHandler(priority = EventPriority.MONITOR)
  public void onEntityLeave(EntityRemoveFromWorldEvent event) {
    CustomMannequin custom = REGISTRY.get(event.getEntity().getUniqueId());
    if (custom != null) {
      custom.entityLeft();
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onEntityReturn(EntityAddToWorldEvent event) {
    if (!(event.getEntity() instanceof Mannequin entity)) {
      return;
    }
    if (DISCARDED.remove(entity.getUniqueId())) {
      // An entity must not be removed while it is still being added
      entity.getScheduler().run(plugin, task -> entity.remove(), null);
      return;
    }
    CustomMannequin custom = REGISTRY.get(entity.getUniqueId());
    if (custom != null) {
      custom.entityReturned(entity);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onChunkLoad(ChunkLoadEvent event) {
    if (AWAITING.isEmpty()) {
      return;
    }
    Set<CustomMannequin> waiting =
        AWAITING.get(
            new ChunkKey(
                event.getWorld().getUID(), event.getChunk().getX(), event.getChunk().getZ()));
    if (waiting != null) {
      for (CustomMannequin custom : waiting) {
        restoreLater(plugin, custom, event.getWorld());
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onJoin(PlayerJoinEvent event) {
    for (CustomMannequin custom : REGISTRY.values()) {
      custom.playerJoined(event.getPlayer());
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onQuit(PlayerQuitEvent event) {
    UUID player = event.getPlayer().getUniqueId();
    LAST_CLICK.remove(player);
    for (CustomMannequin custom : REGISTRY.values()) {
      custom.playerLeft(player);
    }
  }
}
