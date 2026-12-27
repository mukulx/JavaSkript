package dev.mukulx.javaskript;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.plugin.Plugin;

/** Tasks like those of Folia: their class is private, so nobody may call them by reflection. */
public final class FoliaTasks {

  private FoliaTasks() {}

  public static ScheduledTask create() {
    return new Task();
  }

  private static final class Task implements ScheduledTask {
    private boolean cancelled;

    @Override
    public Plugin getOwningPlugin() {
      return null;
    }

    @Override
    public boolean isRepeatingTask() {
      return true;
    }

    @Override
    public CancelledState cancel() {
      cancelled = true;
      return CancelledState.CANCELLED_BY_CALLER;
    }

    @Override
    public ExecutionState getExecutionState() {
      return cancelled ? ExecutionState.CANCELLED : ExecutionState.IDLE;
    }
  }
}
