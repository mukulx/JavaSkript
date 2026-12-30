package dev.mukulx.javaskript.api.hologram;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Tells holograms when a player clicks them. */
public final class HologramClickListener implements Listener {

  /** While the right button is held down, the game clicks again every 4 ticks. */
  private static final long HELD_MILLIS = 250;

  private final Map<UUID, Long> lastRightClick = new ConcurrentHashMap<>();

  // Also for cancelled events: protected areas stop players from using things, not from menus
  @EventHandler(priority = EventPriority.HIGH)
  public void onRightClick(PlayerInteractEntityEvent event) {
    HologramClicks clicked = HologramClicks.of(event.getRightClicked());
    if (clicked == null || event.getHand() != EquipmentSlot.HAND) {
      return;
    }
    long now = System.currentTimeMillis();
    Long last = lastRightClick.put(event.getPlayer().getUniqueId(), now);
    if (last == null || now - last >= HELD_MILLIS) {
      clicked.rightClick(event.getPlayer());
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onLeftClick(PrePlayerAttackEntityEvent event) {
    HologramClicks clicked = HologramClicks.of(event.getAttacked());
    if (clicked != null) {
      clicked.leftClick(event.getPlayer());
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onQuit(PlayerQuitEvent event) {
    lastRightClick.remove(event.getPlayer().getUniqueId());
  }
}
