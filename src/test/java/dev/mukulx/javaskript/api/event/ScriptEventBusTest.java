package dev.mukulx.javaskript.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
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
}
