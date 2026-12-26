package dev.mukulx.javaskript.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class EventHelperTest {

  @TempDir Path temp;

  @Test
  void onExpireRunsWhenCancelledButNotWhenTheScriptUnloads() {
    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(Bukkit::getPluginManager).thenReturn(mock(PluginManager.class));
      EventHelper events = new EventHelper(TestPlugin.create(temp.toFile()), "A.java");
      AtomicInteger expired = new AtomicInteger();

      events.on(WorldSaveEvent.class, e -> {}).onExpire(expired::incrementAndGet).cancel();
      assertEquals(1, expired.get());

      EventSubscription<WorldSaveEvent> running =
          events.on(WorldSaveEvent.class, e -> {}).onExpire(expired::incrementAndGet);
      events.unregisterAll();
      assertFalse(running.isSubscribed());
      assertEquals(1, expired.get());
    }
  }
}
