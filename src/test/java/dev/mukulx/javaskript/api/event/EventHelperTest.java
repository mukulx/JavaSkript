package dev.mukulx.javaskript.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.plugin.EventExecutor;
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

  @Test
  void onceLimitIsSetBeforeListenerIsPublished() throws Exception {
    var plugin = TestPlugin.create(temp.toFile());
    var manager = mock(PluginManager.class);
    var event = mock(WorldSaveEvent.class);
    doAnswer(
            invocation -> {
              Listener listener = invocation.getArgument(1);
              EventExecutor executor = invocation.getArgument(3);
              // Another region may dispatch immediately after Bukkit publishes the listener.
              executor.execute(listener, event);
              executor.execute(listener, event);
              return null;
            })
        .when(manager)
        .registerEvent(
            eq(WorldSaveEvent.class),
            any(Listener.class),
            any(EventPriority.class),
            any(EventExecutor.class),
            eq(plugin),
            anyBoolean());
    try (var bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(Bukkit::getPluginManager).thenReturn(manager);
      var events = new EventHelper(plugin, "A.java");
      var calls = new AtomicInteger();
      var subscription = events.once(WorldSaveEvent.class, e -> calls.incrementAndGet());
      assertEquals(1, calls.get());
      assertFalse(subscription.isSubscribed());
      var field = EventHelper.class.getDeclaredField("subscriptions");
      field.setAccessible(true);
      assertEquals(0, ((List<?>) field.get(events)).size());
    }
  }
}
