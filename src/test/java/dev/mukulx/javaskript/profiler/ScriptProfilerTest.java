package dev.mukulx.javaskript.profiler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptProfilerTest {

  @Test
  void metersFollowTheCurrentSession(@TempDir Path temp) {
    ScriptProfiler profiler = new ScriptProfiler(TestPlugin.create(temp.toFile()));
    ScriptProfiler.Meter meter = profiler.meter("A.java", "EVENT", "Join");
    meter.record(5); // no session yet

    for (int session = 0; session < 2; session++) {
      profiler.startSession(0, null);
      meter.record(2_000_000);
      meter.record(4_000_000);

      ProfileRecord record = profiler.getAllMetrics().get("A.java").values().iterator().next();
      assertEquals(2, record.getCount());
      assertEquals(4.0, record.getMaxMillis());
      assertEquals(2.0, record.getMinMillis());
    }
  }

  @Test
  void busyHandlersAreSampledUnlessASessionRuns(@TempDir Path temp) {
    ScriptProfiler profiler = new ScriptProfiler(TestPlugin.create(temp.toFile()));
    ScriptProfiler.Meter meter = profiler.meter("A.java", "EVENT", "Move");
    int calls = ScriptProfiler.CALLS_ALWAYS_TIMED + 64 * ScriptProfiler.SAMPLE_EVERY;

    assertEquals(ScriptProfiler.CALLS_ALWAYS_TIMED + 64, timedOf(meter, calls));
    assertEquals(calls, profiler.getTotalRecordedCalls());

    profiler.startSession(0, null);
    assertEquals(calls, timedOf(meter, calls));
    assertEquals(calls, profiler.getTotalRecordedCalls());

    profiler.stopSession(null);
    assertEquals(1, timedOf(meter, ScriptProfiler.SAMPLE_EVERY));
  }

  private static int timedOf(ScriptProfiler.Meter meter, int calls) {
    int timed = 0;
    for (int i = 0; i < calls; i++) {
      long start = meter.start();
      timed += start != 0 ? 1 : 0;
      meter.stop(start);
    }
    return timed;
  }
}
