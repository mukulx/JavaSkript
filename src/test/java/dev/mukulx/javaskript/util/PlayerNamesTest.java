package dev.mukulx.javaskript.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class PlayerNamesTest {

  @Test
  void looksUpAnOfflinePlayerOnlyOnce() {
    UUID uuid = UUID.randomUUID();
    OfflinePlayer offline = mock(OfflinePlayer.class);
    when(offline.getName()).thenReturn("Alex");
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(() -> Bukkit.getOfflinePlayer(uuid)).thenReturn(offline);
      for (int i = 0; i < 10; i++) {
        assertEquals("Alex", PlayerNames.get(uuid));
      }
      verify(offline, times(1)).getName(); // reads the file of the player
    }
  }

  @Test
  void followsPlayersWhoJoinWithANewName() {
    UUID uuid = UUID.randomUUID();
    OfflinePlayer offline = mock(OfflinePlayer.class);
    Player online = mock(Player.class);
    when(offline.getName()).thenReturn("Before", "After");
    when(online.getName()).thenReturn("After");
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(() -> Bukkit.getOfflinePlayer(uuid)).thenReturn(offline);
      assertEquals("Before", PlayerNames.get(uuid));
      bukkit.when(() -> Bukkit.getPlayer(uuid)).thenReturn(online);
      assertEquals("After", PlayerNames.get(uuid));
      bukkit.when(() -> Bukkit.getPlayer(uuid)).thenReturn(null);
      assertEquals("After", PlayerNames.get(uuid));
    }
  }

  @Test
  void hasNoNameForPlayersWhoNeverJoined() {
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      UUID uuid = UUID.randomUUID();
      bukkit.when(() -> Bukkit.getOfflinePlayer(uuid)).thenReturn(mock(OfflinePlayer.class));
      assertNull(PlayerNames.get(uuid));
    }
  }
}
