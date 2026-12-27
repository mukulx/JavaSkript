package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class BossBarHelperTest {

  private static Player player(UUID uuid) {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(uuid);
    return player;
  }

  @Test
  void aPlayerWhoRejoinedSeesNoBar() {
    BossBarHelper bars = new BossBarHelper(mock(JavaSkriptPlugin.class));
    UUID uuid = UUID.randomUUID();
    Player before = player(uuid);
    bars.show(before, "Welcome");
    assertTrue(bars.isShowing(before));

    Player after = player(uuid); // the server makes a new one for each connection
    assertFalse(bars.isShowing(after));
    bars.show(after, "Welcome");
    assertTrue(bars.isShowing(after));
    bars.hide(after);
    assertFalse(bars.isShowing(after));
  }

  @Test
  void forgetsPlayersWhoLeft() {
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      Player online = player(UUID.randomUUID());
      bukkit.when(() -> Bukkit.getPlayer(any(UUID.class))).thenReturn(null);
      bukkit.when(() -> Bukkit.getPlayer(online.getUniqueId())).thenReturn(online);
      BossBarHelper bars = new BossBarHelper(mock(JavaSkriptPlugin.class));
      bars.show(online, "Welcome");
      for (int i = 0; i < 1000; i++) {
        bars.show(player(UUID.randomUUID()), "Welcome");
      }
      assertTrue(bars.remembered() <= BossBarHelper.PRUNE_THRESHOLD, "" + bars.remembered());
      assertTrue(bars.isShowing(online));
    }
  }
}
