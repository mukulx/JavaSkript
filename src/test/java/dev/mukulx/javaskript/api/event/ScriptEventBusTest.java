package dev.mukulx.javaskript.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptEventBusTest {

  @Test
  void aOneTimeListenerThatFiresItsOwnEventRunsOnce(@TempDir Path temp) {
    ScriptEventBus bus = new ScriptEventBus(TestPlugin.create(temp.toFile()));
    AtomicInteger calls = new AtomicInteger();
    bus.subscribeOnce(
        "A.java",
        "event",
        context -> {
          calls.incrementAndGet();
          bus.fire("event");
        });

    bus.fire("event");
    bus.fire("event");

    assertEquals(1, calls.get());
  }

  @Test
  void unusedEventNamesAreForgotten() throws Exception {
    ScriptEventBus bus = new ScriptEventBus(null);
    var field = ScriptEventBus.class.getDeclaredField("listeners");
    field.setAccessible(true);
    Map<?, ?> listeners = (Map<?, ?>) field.get(bus);
    AtomicInteger calls = new AtomicInteger();
    bus.subscribe("kept.java", "kept", context -> calls.incrementAndGet());
    for (int i = 0; i < 100; i++) {
      var sub = bus.subscribe("A.java", "temporary" + i, context -> {});
      bus.unsubscribe(sub);
      bus.subscribeOnce("A.java", "once" + i, context -> {});
      bus.fire("ONCE" + i);
      bus.subscribe("A.java", "unload" + i, context -> {});
    }
    bus.unregisterAll("a.java");
    assertEquals(1, listeners.size());
    bus.fire("kept");
    assertEquals(1, calls.get());
  }
}
