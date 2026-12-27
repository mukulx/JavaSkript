package dev.mukulx.javaskript.api;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import dev.mukulx.javaskript.util.ServerUtil;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.scheduler.BukkitTask;

/**
 * Easy-to-use scheduler API for scripts. Automatically detects Paper vs Folia and uses appropriate
 * scheduling. Automatically tracks and cancels tasks when script unloads.
 *
 * <p>Fully compatible with both Paper and Folia!
 */
public class ScriptScheduler {

  private final JavaSkriptPlugin plugin;
  private static final int PRUNE_THRESHOLD = 128;
  private static final int CANCELLED_ON_CLOSE = 200;

  // BukkitTask or Folia ScheduledTask, by identity; one-time tasks leave when they have run
  private final Map<Object, Job> tasks = new ConcurrentHashMap<>();
  private final Map<String, ScriptProfiler.Meter> meters = new ConcurrentHashMap<>();
  private volatile int pruneAt = PRUNE_THRESHOLD;
  private volatile boolean closed = false;
  private final boolean isFolia;
  private final String scriptKey;

  public ScriptScheduler(JavaSkriptPlugin plugin) {
    this(plugin, "unknown");
  }

  public ScriptScheduler(JavaSkriptPlugin plugin, String scriptKey) {
    this.plugin = plugin;
    this.scriptKey = scriptKey != null ? scriptKey : "unknown";
    this.isFolia = ServerUtil.isFolia();
  }

  /** What a task runs: the action of the script, measured and with its errors reported. */
  private final class Job implements Runnable {
    private final String type;
    private final boolean once;
    private final ScriptProfiler.Meter meter;
    private volatile Runnable action;
    private volatile Object task;

    Job(String type, Runnable action, boolean once) {
      this.type = type;
      this.once = once;
      this.action = java.util.Objects.requireNonNull(action, "The task to schedule cannot be null");
      this.meter =
          meters.computeIfAbsent(type, key -> plugin.getProfiler().meter(scriptKey, "TASK", key));
    }

    @Override
    public void run() {
      Runnable current = action;
      if (closed || current == null) return;
      long start = System.nanoTime();
      try {
        current.run();
      } catch (Throwable t) {
        dev.mukulx.javaskript.util.ScriptErrorFormatter.log(
            plugin, scriptKey, "scheduled " + type + " task", t);
      } finally {
        meter.record(System.nanoTime() - start);
        if (once) {
          action = null;
          Object self = task;
          if (self != null) {
            tasks.remove(self);
          }
        }
      }
    }
  }

  /** Remember a task so that unloading the script can cancel it. */
  private void track(Object task, Job job) {
    if (task == null) return;
    job.task = task;
    tasks.put(task, job);
    // Checked after adding, so whatever happened in the meantime is noticed by one side or the
    // other: an async task may be over already, and a task scheduled by a callback that outlived
    // the script must not run unloaded classes.
    if (job.action == null) {
      tasks.remove(task);
    }
    if (closed) {
      cancelTask(task);
      return;
    }
    if (tasks.size() >= pruneAt) {
      // Only tasks that were cancelled without this scheduler are left to clean up
      tasks.keySet().removeIf(ScriptScheduler::isOver);
      pruneAt = Math.max(PRUNE_THRESHOLD, tasks.size() * 2);
    }
  }

  private static boolean isOver(Object task) {
    if (task instanceof ScheduledTask foliaTask) {
      ScheduledTask.ExecutionState state = foliaTask.getExecutionState();
      return state == ScheduledTask.ExecutionState.FINISHED
          || state == ScheduledTask.ExecutionState.CANCELLED;
    }
    return ServerUtil.isCancelled(task);
  }

  /**
   * Run a task after a delay on the global region (Folia) or main thread (Paper).
   *
   * @param runnable The task to run
   * @param delayTicks Delay in ticks (20 ticks = 1 second)
   * @return The scheduled task
   */
  public Object runLater(Runnable runnable, long delayTicks) {
    Job profiled = new Job("runLater", runnable, true);
    if (isFolia) {
      return runLaterFolia(profiled, delayTicks);
    } else {
      BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, profiled, delayTicks);
      track(task, profiled);
      return task;
    }
  }

  /** Run a task after a delay (ticks, runnable order). */
  public Object runLater(long delayTicks, Runnable runnable) {
    return runLater(runnable, delayTicks);
  }

  /**
   * Run a task repeatedly on the global region (Folia) or main thread (Paper).
   *
   * @param runnable The task to run
   * @param delayTicks Initial delay in ticks
   * @param periodTicks Period between runs in ticks
   * @return The scheduled task
   */
  public Object runTimer(Runnable runnable, long delayTicks, long periodTicks) {
    Job profiled = new Job("runTimer", runnable, false);
    if (isFolia) {
      return runTimerFolia(profiled, delayTicks, periodTicks);
    } else {
      BukkitTask task =
          Bukkit.getScheduler().runTaskTimer(plugin, profiled, delayTicks, periodTicks);
      track(task, profiled);
      return task;
    }
  }

  /**
   * Run a task immediately on the global region (Folia) or main thread (Paper).
   *
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object run(Runnable runnable) {
    Job profiled = new Job("run", runnable, true);
    if (isFolia) {
      return runLaterFolia(profiled, 1L);
    } else {
      BukkitTask task = Bukkit.getScheduler().runTask(plugin, profiled);
      track(task, profiled);
      return task;
    }
  }

  /**
   * Run a task asynchronously (works on both Paper and Folia).
   *
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object runAsync(Runnable runnable) {
    Job profiled = new Job("runAsync", runnable, true);
    if (isFolia) {
      return runAsyncFolia(profiled);
    } else {
      BukkitTask task = Bukkit.getScheduler().runTaskAsynchronously(plugin, profiled);
      track(task, profiled);
      return task;
    }
  }

  /**
   * Run a task asynchronously after a delay (works on both Paper and Folia).
   *
   * @param runnable The task to run
   * @param delayTicks Delay in ticks
   * @return The scheduled task
   */
  public Object runLaterAsync(Runnable runnable, long delayTicks) {
    Job profiled = new Job("runLaterAsync", runnable, true);
    if (isFolia) {
      return runLaterAsyncFolia(profiled, delayTicks);
    } else {
      BukkitTask task =
          Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, profiled, delayTicks);
      track(task, profiled);
      return task;
    }
  }

  /**
   * Run a task repeatedly asynchronously (works on both Paper and Folia).
   *
   * @param runnable The task to run
   * @param delayTicks Initial delay in ticks
   * @param periodTicks Period between runs in ticks
   * @return The scheduled task
   */
  public Object runTimerAsync(Runnable runnable, long delayTicks, long periodTicks) {
    Job profiled = new Job("runTimerAsync", runnable, false);
    if (isFolia) {
      return runTimerAsyncFolia(profiled, delayTicks, periodTicks);
    } else {
      BukkitTask task =
          Bukkit.getScheduler()
              .runTaskTimerAsynchronously(plugin, profiled, delayTicks, periodTicks);
      track(task, profiled);
      return task;
    }
  }

  /**
   * Run a task on an entity's region (Folia-specific, falls back to main thread on Paper). Use this
   * when you need to interact with a specific entity.
   *
   * @param entity The entity whose region to run on
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object runAtEntity(Entity entity, Runnable runnable) {
    if (isFolia) {
      return runAtEntityFolia(entity, runnable);
    } else {
      return run(runnable);
    }
  }

  /**
   * Run a task on an entity's region after a delay.
   *
   * @param entity The entity whose region to run on
   * @param runnable The task to run
   * @param delayTicks Delay in ticks
   * @return The scheduled task
   */
  public Object runAtEntityLater(Entity entity, Runnable runnable, long delayTicks) {
    if (isFolia) {
      return runAtEntityLaterFolia(entity, runnable, delayTicks);
    } else {
      return runLater(runnable, delayTicks);
    }
  }

  /** Run a task on the region of a location (Folia) or the main thread (Paper). */
  public Object runAtLocation(Location location, Runnable runnable) {
    if (!isFolia) {
      return run(runnable);
    }
    Job profiled = new Job("runAtLocation", runnable, true);
    Object task = Bukkit.getRegionScheduler().run(plugin, location.clone(), t -> profiled.run());
    track(task, profiled);
    return task;
  }

  /** Run a task repeatedly on the region of a location (Folia) or the main thread (Paper). */
  public TaskHandle runTimerAtLocation(
      Location location, Runnable runnable, long delayTicks, long periodTicks) {
    if (!isFolia) {
      return runTimerHandle(runnable, delayTicks, periodTicks);
    }
    Job profiled = new Job("runTimerAtLocation", runnable, false);
    Object task =
        Bukkit.getRegionScheduler()
            .runAtFixedRate(
                plugin,
                location.clone(),
                t -> profiled.run(),
                Math.max(1L, delayTicks),
                Math.max(1L, periodTicks));
    track(task, profiled);
    return handle(task);
  }

  /**
   * Run a task repeatedly on the region of an entity (Folia) or the main thread (Paper).
   *
   * @param gone Called instead when the entity was removed. Only Folia does this; check the entity
   *     in the task on Paper
   */
  public TaskHandle runTimerAtEntity(
      Entity entity, Runnable runnable, Runnable gone, long delayTicks, long periodTicks) {
    if (!isFolia) {
      return runTimerHandle(runnable, delayTicks, periodTicks);
    }
    Job profiled = new Job("runTimerAtEntity", runnable, false);
    Job retired = new Job("runTimerAtEntity", gone, true);
    Object task =
        entity
            .getScheduler()
            .runAtFixedRate(
                plugin,
                t -> profiled.run(),
                retired,
                Math.max(1L, delayTicks),
                Math.max(1L, periodTicks));
    if (task == null) {
      run(gone); // removed already
      return handle(null);
    }
    track(task, profiled);
    return handle(task);
  }

  /**
   * Run a task and return a CompletableFuture.
   *
   * @param runnable The task to run
   * @return CompletableFuture that completes when task finishes
   */
  public CompletableFuture<Void> runAsyncFuture(Runnable runnable) {
    CompletableFuture<Void> future = new CompletableFuture<>();
    Object task =
        runAsync(
            () -> {
              try {
                runnable.run();
                future.complete(null);
              } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
                throw throwable;
              }
            });
    if (task == null) {
      future.completeExceptionally(new IllegalStateException("Unable to schedule async task"));
    }
    return future;
  }

  /**
   * Run every second.
   *
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object everySecond(Runnable runnable) {
    return runTimer(runnable, 20L, 20L);
  }

  public TaskHandle everySecondHandle(Runnable runnable) {
    return handle(everySecond(runnable));
  }

  public TaskHandle runHandle(Runnable runnable) {
    return handle(run(runnable));
  }

  public TaskHandle runLaterHandle(Runnable runnable, long delayTicks) {
    return handle(runLater(runnable, delayTicks));
  }

  public TaskHandle runTimerHandle(Runnable runnable, long delayTicks, long periodTicks) {
    return handle(runTimer(runnable, delayTicks, periodTicks));
  }

  /**
   * Run every minute.
   *
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object everyMinute(Runnable runnable) {
    return runTimer(runnable, 1200L, 1200L);
  }

  /**
   * Run every hour.
   *
   * @param runnable The task to run
   * @return The scheduled task
   */
  public Object everyHour(Runnable runnable) {
    return runTimer(runnable, 72000L, 72000L);
  }

  /** Cancel all tasks scheduled by this scheduler. */
  public void cancelAll() {
    int cancelled = 0;
    for (Map.Entry<Object, Job> entry : tasks.entrySet()) {
      Job job = entry.getValue();
      job.action = null;
      // Paper searches all tasks of the server to cancel one. With very many, the one-time ones
      // may as well end by themselves: they no longer hold on to the script and do nothing.
      if (!job.once || ++cancelled <= CANCELLED_ON_CLOSE) {
        cancelTask(entry.getKey());
      }
    }
    tasks.clear();
  }

  /** Cancel every task and refuse new ones. Called when the owning script unloads. */
  public void close() {
    closed = true;
    cancelAll();
  }

  /**
   * Get all active tasks.
   *
   * @return List of active tasks
   */
  public List<Object> getActiveTasks() {
    return new ArrayList<>(tasks.keySet());
  }

  // ========== Folia-specific methods ==========

  private Object runLaterFolia(Job profiled, long delayTicks) {
    try {
      Object task =
          Bukkit.getGlobalRegionScheduler()
              .runDelayed(plugin, t -> profiled.run(), Math.max(1L, delayTicks));
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia task: " + e.getMessage());
      return null;
    }
  }

  private Object runTimerFolia(Job profiled, long delayTicks, long periodTicks) {
    try {
      Object task =
          Bukkit.getGlobalRegionScheduler()
              .runAtFixedRate(
                  plugin, t -> profiled.run(), Math.max(1L, delayTicks), Math.max(1L, periodTicks));
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia repeating task: " + e.getMessage());
      return null;
    }
  }

  private Object runAsyncFolia(Job profiled) {
    try {
      Object task = Bukkit.getAsyncScheduler().runNow(plugin, t -> profiled.run());
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia async task: " + e.getMessage());
      return null;
    }
  }

  private Object runLaterAsyncFolia(Job profiled, long delayTicks) {
    try {
      long delayMs = Math.max(0L, delayTicks) * 50; // Convert ticks to milliseconds
      Object task =
          Bukkit.getAsyncScheduler()
              .runDelayed(plugin, t -> profiled.run(), delayMs, TimeUnit.MILLISECONDS);
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia async delayed task: " + e.getMessage());
      return null;
    }
  }

  private Object runTimerAsyncFolia(Job profiled, long delayTicks, long periodTicks) {
    try {
      long delayMs = Math.max(0L, delayTicks) * 50;
      long periodMs = Math.max(1L, periodTicks) * 50;
      Object task =
          Bukkit.getAsyncScheduler()
              .runAtFixedRate(
                  plugin, t -> profiled.run(), delayMs, periodMs, TimeUnit.MILLISECONDS);
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin
          .getLogger()
          .warning("Failed to schedule Folia async repeating task: " + e.getMessage());
      return null;
    }
  }

  private Object runAtEntityFolia(Entity entity, Runnable runnable) {
    try {
      Job profiled = new Job("runAtEntity", runnable, true);
      Object task = entity.getScheduler().run(plugin, t -> profiled.run(), null);
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia entity task: " + e.getMessage());
      return null;
    }
  }

  private Object runAtEntityLaterFolia(Entity entity, Runnable runnable, long delayTicks) {
    try {
      Job profiled = new Job("runAtEntityLater", runnable, true);
      Object task =
          entity
              .getScheduler()
              .runDelayed(plugin, t -> profiled.run(), null, Math.max(1L, delayTicks));
      track(task, profiled);
      return task;
    } catch (Exception e) {
      plugin.getLogger().warning("Failed to schedule Folia entity delayed task: " + e.getMessage());
      return null;
    }
  }

  private void cancelTask(Object task) {
    if (task == null) return;
    Job job = tasks.remove(task);
    if (job != null) {
      job.action = null;
    }
    try {
      if (!ServerUtil.isCancelled(task)) {
        ServerUtil.cancel(task);
      }
    } catch (Exception e) {
      // Task already cancelled or doesn't exist
    }
  }

  private TaskHandle handle(Object task) {
    return new TaskHandle() {
      @Override
      public void cancel() {
        // One that is over already would only be searched for in vain
        if (task != null && tasks.containsKey(task)) {
          cancelTask(task);
        }
      }

      @Override
      public boolean isCancelled() {
        return ServerUtil.isCancelled(task);
      }

      @Override
      public Object unwrap() {
        return task;
      }
    };
  }
}
