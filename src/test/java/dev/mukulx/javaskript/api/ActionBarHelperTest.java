package dev.mukulx.javaskript.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class ActionBarHelperTest {

  @Test
  void aTimedMessageOnlyClearsItself() {
    List<Runnable> scheduled = new ArrayList<>();
    BukkitScheduler scheduler = mock(BukkitScheduler.class);
    when(scheduler.runTaskLater(any(), any(Runnable.class), anyLong()))
        .then(
            call -> {
              scheduled.add(call.getArgument(1));
              return mock(BukkitTask.class);
            });
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
      ActionBarHelper bars = new ActionBarHelper(mock(Plugin.class));

      bars.send(player, "first", Duration.ofSeconds(1));
      bars.send(player, "second");
      scheduled.get(0).run();
      verify(player, never()).sendActionBar(Component.empty());

      bars.send(player, "third", Duration.ofSeconds(1));
      bars.send(player, "fourth", Duration.ofSeconds(1));
      scheduled.get(1).run();
      verify(player, never()).sendActionBar(Component.empty());
      scheduled.get(2).run();
      verify(player, times(1)).sendActionBar(Component.empty());
    }
  }
}
