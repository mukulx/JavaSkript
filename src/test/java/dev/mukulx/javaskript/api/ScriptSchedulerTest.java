package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.FoliaTasks;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import dev.mukulx.javaskript.util.ServerUtil;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class ScriptSchedulerTest {

  @TempDir Path temp;
  private final MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
  private final BukkitScheduler server = mock(BukkitScheduler.class);
  private final List<Runnable> scheduled = new ArrayList<>();
  private final List<BukkitTask> tasks = new ArrayList<>();
  private JavaSkriptPlugin plugin;

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create(temp.toFile());
    ScriptProfiler profiler = new ScriptProfiler(plugin);
    when(plugin.getProfiler()).thenReturn(profiler);
    bukkit.when(Bukkit::getScheduler).thenReturn(server);
    when(server.runTaskLater(any(), any(Runnable.class), anyLong()))
        .then(call -> add(call.getArgument(1)));
    when(server.runTaskTimer(any(), any(Runnable.class), anyLong(), anyLong()))
        .then(call -> add(call.getArgument(1)));
  }

  @AfterEach
  void tearDown() {
    bukkit.close();
  }

  private BukkitTask add(Runnable action) {
    BukkitTask task = mock(BukkitTask.class);
    scheduled.add(action);
    tasks.add(task);
    return task;
  }

  @Test
  void cancelsTasksOnFolia() {
    List<ScheduledTask> started = new ArrayList<>();
    GlobalRegionScheduler global = mock(GlobalRegionScheduler.class);
    bukkit.when(Bukkit::getGlobalRegionScheduler).thenReturn(global);
    when(global.runAtFixedRate(any(), any(), anyLong(), anyLong()))
        .then(
            call -> {
              started.add(FoliaTasks.create());
              return started.get(started.size() - 1);
            });
    try (MockedStatic<ServerUtil> type =
        mockStatic(ServerUtil.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
      type.when(ServerUtil::isFolia).thenReturn(true);
      ScriptScheduler scheduler = new ScriptScheduler(plugin, "A.java");

      TaskHandle handle = scheduler.runTimerHandle(() -> {}, 1, 1);
      assertFalse(handle.isCancelled());
      handle.cancel();
      assertTrue(started.get(0).isCancelled());
      assertTrue(handle.isCancelled());

      scheduler.runTimer(() -> {}, 1, 1);
      scheduler.close();
      assertTrue(started.get(1).isCancelled());
    }
  }

  @Test
  void nothingRunsAfterClosing() {
    ScriptScheduler scheduler = new ScriptScheduler(plugin, "A.java");
    List<String> ran = new ArrayList<>();
    for (int i = 0; i < 1000; i++) {
      scheduler.runLater(() -> ran.add("later"), 100);
    }
    scheduler.runTimer(() -> ran.add("timer"), 1, 1);
    scheduler.close();
    scheduler.runLater(() -> ran.add("too late"), 1);

    scheduled.forEach(Runnable::run);

    assertEquals(List.of(), ran);
    assertEquals(List.of(), scheduler.getActiveTasks());
    verify(tasks.get(1000)).cancel(); // a repeating task would never go away by itself
    verify(tasks.get(1001)).cancel();
  }
}
