package dev.mukulx.javaskript.api.event;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import dev.mukulx.javaskript.util.ServerUtil;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;

/**
 * High-performance, functional event registration engine for JavaSkript.
 *
 * <p>Enables registering event listeners in a single line using modern lambdas, eliminating the
 * boilerplate of separate {@link Listener} classes and {@code @EventHandler} annotations.
 *
 * <p>Features:
 *
 * <ul>
 *   <li>1-line lambda listeners: {@code events.on(PlayerJoinEvent.class, e -> ...)}
 *   <li>Run-once listeners: {@code events.once(PlayerInteractEvent.class, e -> ...)}
 *   <li>Predicate filtering: {@code events.on(BlockBreakEvent.class, e -> e.getBlock().getType() ==
 *       Material.DIAMOND_ORE, e -> ...)}
 *   <li>Auto-expiration via {@link Duration} or server ticks
 *   <li>Built-in execution count limits
 *   <li>Full Folia & Paper multi-threaded safety
 *   <li>Automatic cleanup when the script is unloaded or reloaded
 *   <li>Automatic integration with the JavaSkript performance profiler
 * </ul>
 */
public class EventHelper {

  // Kept with the event class itself, so an event of a script can still be unloaded
  private static final ClassValue<HandlerList> LISTS =
      new ClassValue<>() {
        @Override
        protected HandlerList computeValue(Class<?> type) {
          // The class that Bukkit uses as well: the first one that declares the method
          for (Class<?> each = type;
              each != null && Event.class.isAssignableFrom(each);
              each = each.getSuperclass()) {
            try {
              Method method = each.getDeclaredMethod("getHandlerList");
              method.setAccessible(true);
              return (HandlerList) method.invoke(null);
            } catch (NoSuchMethodException ignored) {
              // Declared by a parent class
            } catch (ReflectiveOperationException | RuntimeException e) {
              return null;
            }
          }
          return null;
        }
      };

  private final JavaSkriptPlugin plugin;
  private final String scriptName;
  private final List<EventSubscriptionImpl<?>> subscriptions = new CopyOnWriteArrayList<>();

  public EventHelper(JavaSkriptPlugin plugin, String scriptName) {
    this.plugin = plugin;
    this.scriptName = scriptName != null ? scriptName : "script";
  }

  // ==========================================
  // Primary Registration Methods
  // ==========================================

  /**
   * Listen to an event at normal priority.
   *
   * @param eventClass The Bukkit event class
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> on(Class<T> eventClass, Consumer<T> handler) {
    return on(eventClass, EventPriority.NORMAL, false, null, handler);
  }

  /**
   * Listen to an event with a specific Bukkit {@link EventPriority}.
   *
   * @param eventClass The Bukkit event class
   * @param priority Event priority
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> on(
      Class<T> eventClass, EventPriority priority, Consumer<T> handler) {
    return on(eventClass, priority, false, null, handler);
  }

  /**
   * Listen to an event only when a predicate filter condition passes.
   *
   * @param eventClass The Bukkit event class
   * @param filter Predicate condition
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> on(
      Class<T> eventClass, Predicate<T> filter, Consumer<T> handler) {
    return on(eventClass, EventPriority.NORMAL, false, filter, handler);
  }

  /**
   * Listen to an event with priority and a predicate filter condition.
   *
   * @param eventClass The Bukkit event class
   * @param priority Event priority
   * @param filter Predicate condition
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> on(
      Class<T> eventClass, EventPriority priority, Predicate<T> filter, Consumer<T> handler) {
    return on(eventClass, priority, false, filter, handler);
  }

  /**
   * Comprehensive event registration method.
   *
   * @param eventClass The Bukkit event class
   * @param priority Event priority
   * @param ignoreCancelled Whether to ignore cancelled events
   * @param filter Optional predicate filter (null for all)
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> on(
      Class<T> eventClass,
      EventPriority priority,
      boolean ignoreCancelled,
      Predicate<T> filter,
      Consumer<T> handler) {
    return register(eventClass, priority, ignoreCancelled, filter, handler, -1);
  }

  private <T extends Event> EventSubscription<T> register(
      Class<T> eventClass,
      EventPriority priority,
      boolean ignoreCancelled,
      Predicate<T> filter,
      Consumer<T> handler,
      int maxExecutions) {
    if (eventClass == null) {
      throw new IllegalArgumentException("eventClass cannot be null");
    }
    if (handler == null) {
      throw new IllegalArgumentException("handler cannot be null");
    }

    EventSubscriptionImpl<T> subscription =
        new EventSubscriptionImpl<>(eventClass, priority, ignoreCancelled, filter, handler);
    subscription.maxExecutions = maxExecutions;
    subscription.register();
    subscriptions.add(subscription);
    // A Folia region can finish a one-time listener before registration returns.
    if (!subscription.isSubscribed()) {
      subscriptions.remove(subscription);
    }
    return subscription;
  }

  // ==========================================
  // Run-Once Listeners
  // ==========================================

  /**
   * Listen to an event exactly once, automatically unregistering afterwards.
   *
   * @param eventClass The Bukkit event class
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> once(Class<T> eventClass, Consumer<T> handler) {
    return register(eventClass, EventPriority.NORMAL, false, null, handler, 1);
  }

  /**
   * Listen to an event exactly once when a predicate filter condition is met.
   *
   * @param eventClass The Bukkit event class
   * @param filter Predicate condition
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> once(
      Class<T> eventClass, Predicate<T> filter, Consumer<T> handler) {
    return register(eventClass, EventPriority.NORMAL, false, filter, handler, 1);
  }

  /**
   * Listen to an event exactly once with priority and a predicate filter condition.
   *
   * @param eventClass The Bukkit event class
   * @param priority Event priority
   * @param filter Predicate condition
   * @param handler The lambda handler consumer
   * @return Active {@link EventSubscription}
   */
  public <T extends Event> EventSubscription<T> once(
      Class<T> eventClass, EventPriority priority, Predicate<T> filter, Consumer<T> handler) {
    return register(eventClass, priority, false, filter, handler, 1);
  }

  // ==========================================
  // Inter-Script Custom Events (Pub/Sub)
  // ==========================================

  /**
   * Broadcast a custom event across all scripts.
   *
   * @param eventName Name of the custom event (e.g. "quest_completed", "jackpot_won")
   * @param args Arguments to pass
   * @return The populated context
   */
  public CustomEventContext fire(String eventName, Object... args) {
    if (plugin != null && plugin.getEventBus() != null) {
      return plugin.getEventBus().fire(eventName, args);
    }
    return new CustomEventContext(eventName, args);
  }

  /**
   * Listen for a custom event broadcast by any script or external plugin. Automatically cleaned up
   * when this script unloads or reloads.
   *
   * @param eventName Name of the custom event
   * @param handler Consumer accepting CustomEventContext
   * @return BusSubscription handle
   */
  public ScriptEventBus.BusSubscription onCustom(
      String eventName, Consumer<CustomEventContext> handler) {
    if (plugin != null && plugin.getEventBus() != null) {
      return plugin.getEventBus().subscribe(scriptName, eventName, handler);
    }
    return null;
  }

  /**
   * Listen for a custom event once, then automatically unsubscribe.
   *
   * @param eventName Name of the custom event
   * @param handler Consumer accepting CustomEventContext
   * @return BusSubscription handle
   */
  public ScriptEventBus.BusSubscription onceCustom(
      String eventName, Consumer<CustomEventContext> handler) {
    if (plugin != null && plugin.getEventBus() != null) {
      return plugin.getEventBus().subscribeOnce(scriptName, eventName, handler);
    }
    return null;
  }

  // ==========================================
  // Lifecycle & Cleanup
  // ==========================================

  /** Unregister all active subscriptions registered by this helper. */
  public void unregisterAll() {
    for (EventSubscriptionImpl<?> sub : subscriptions) {
      sub.stop(); // the script goes away, nothing expired
    }
    subscriptions.clear();
    if (plugin != null && plugin.getEventBus() != null) {
      plugin.getEventBus().unregisterAll(scriptName);
    }
  }

  /** Returns the number of currently active subscriptions. */
  public int getActiveSubscriptionCount() {
    return (int) subscriptions.stream().filter(EventSubscription::isSubscribed).count();
  }

  // ==========================================
  // Subscription Implementation
  // ==========================================

  private class EventSubscriptionImpl<T extends Event> implements EventSubscription<T>, Listener {

    private final Class<T> eventClass;
    private final EventPriority priority;
    private final boolean ignoreCancelled;
    private final List<Predicate<T>> filters = new CopyOnWriteArrayList<>();
    private volatile boolean filtered; // most subscriptions have no filter to look through
    private final ScriptProfiler.Meter meter;
    private final Consumer<T> handler;

    private final AtomicBoolean subscribed = new AtomicBoolean(false);
    private final AtomicInteger executionCount = new AtomicInteger(0);
    private volatile int maxExecutions = -1;

    private Runnable onExpireCallback = null;
    private Consumer<Throwable> errorHandler = null;
    private Object scheduledTask = null;

    public EventSubscriptionImpl(
        Class<T> eventClass,
        EventPriority priority,
        boolean ignoreCancelled,
        Predicate<T> filter,
        Consumer<T> handler) {
      this.eventClass = eventClass;
      this.priority = priority != null ? priority : EventPriority.NORMAL;
      this.ignoreCancelled = ignoreCancelled;
      if (filter != null) {
        this.filters.add(filter);
        this.filtered = true;
      }
      this.handler = handler;
      this.meter =
          plugin.getProfiler() != null
              ? plugin.getProfiler().meter(scriptName, "EVENT", eventClass.getSimpleName())
              : null;
    }

    void register() {
      if (subscribed.compareAndSet(false, true)) {
        EventExecutor executor =
            (listener, event) -> {
              if (eventClass.isInstance(event)) {
                T typed = eventClass.cast(event);
                handleEvent(typed);
              }
            };

        Bukkit.getPluginManager()
            .registerEvent(eventClass, this, priority, executor, plugin, ignoreCancelled);
      }
    }

    private boolean passesFilters(T event) {
      for (Predicate<T> f : filters) {
        try {
          if (!f.test(event)) {
            return false;
          }
        } catch (Throwable t) {
          if (errorHandler != null) {
            errorHandler.accept(t);
          } else {
            plugin
                .getLogger()
                .warning(
                    "["
                        + scriptName
                        + "] Filter error on "
                        + eventClass.getSimpleName()
                        + ": "
                        + t.getMessage());
          }
          return false;
        }
      }
      return true;
    }

    private void handleEvent(T event) {
      if (!subscribed.get()) return;

      if (filtered && !passesFilters(event)) return;

      // Counted before the handler runs: a handler that triggers the same event again, or a second
      // region thread on Folia, must not get past the limit
      int count = executionCount.incrementAndGet();
      if (maxExecutions > 0 && count > maxExecutions) {
        executionCount.decrementAndGet();
        return;
      }

      long start = meter != null ? meter.start() : 0;
      try {
        handler.accept(event);
      } catch (Throwable t) {
        if (errorHandler != null) {
          errorHandler.accept(t);
        } else {
          dev.mukulx.javaskript.util.ScriptErrorFormatter.log(
              plugin, scriptName, "event handler " + eventClass.getSimpleName(), t);
        }
      } finally {
        if (meter != null) {
          meter.stop(start);
        }
      }

      if (maxExecutions > 0 && count >= maxExecutions) {
        unsubscribe();
      }
    }

    @Override
    public void unsubscribe() {
      if (stop() && onExpireCallback != null) {
        try {
          onExpireCallback.run();
        } catch (Throwable t) {
          dev.mukulx.javaskript.util.ScriptErrorFormatter.log(
              plugin, scriptName, "onExpire of " + eventClass.getSimpleName(), t);
        }
      }
    }

    /** Stop listening without telling the script, and return whether it was listening. */
    private boolean stop() {
      if (!subscribed.compareAndSet(true, false)) {
        return false;
      }
      HandlerList list = LISTS.get(eventClass);
      if (list != null) {
        list.unregister(this);
      } else {
        HandlerList.unregisterAll(this); // looks through the listeners of every event
      }
      subscriptions.remove(this);
      cancelScheduledTask();
      return true;
    }

    @Override
    public boolean isSubscribed() {
      return subscribed.get();
    }

    @Override
    public int getExecutionCount() {
      return executionCount.get();
    }

    @Override
    public EventSubscription<T> filter(Predicate<T> filter) {
      if (filter != null) {
        filters.add(filter);
        filtered = true;
      }
      return this;
    }

    @Override
    public EventSubscription<T> maxExecutions(int max) {
      this.maxExecutions = max;
      if (max > 0 && executionCount.get() >= max) {
        unsubscribe();
      }
      return this;
    }

    @Override
    public EventSubscription<T> expireAfter(Duration duration) {
      if (duration != null && !duration.isZero() && !duration.isNegative()) {
        long ticks = Math.max(1L, duration.toMillis() / 50L);
        return expireAfter(ticks);
      }
      return this;
    }

    @Override
    public EventSubscription<T> expireAfter(long ticks) {
      cancelScheduledTask();
      if (ticks <= 0) {
        unsubscribe();
        return this;
      }

      try {
        this.scheduledTask = ServerUtil.runLaterSync(plugin, this::unsubscribe, ticks);
      } catch (Throwable ignored) {
        this.scheduledTask = null;
      }
      return this;
    }

    @Override
    public EventSubscription<T> onExpire(Runnable callback) {
      this.onExpireCallback = callback;
      return this;
    }

    @Override
    public EventSubscription<T> onError(Consumer<Throwable> errorHandler) {
      this.errorHandler = errorHandler;
      return this;
    }

    private void cancelScheduledTask() {
      if (scheduledTask != null) {
        if (scheduledTask instanceof org.bukkit.scheduler.BukkitTask bt) {
          bt.cancel();
        } else {
          try {
            ((io.papermc.paper.threadedregions.scheduler.ScheduledTask) scheduledTask).cancel();
          } catch (Throwable ignored) {
          }
        }
        scheduledTask = null;
      }
    }
  }
}
