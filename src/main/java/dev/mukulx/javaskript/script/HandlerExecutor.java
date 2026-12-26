package dev.mukulx.javaskript.script;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;

/**
 * Calls one {@code @EventHandler} method of a script and measures it. It starts out with
 * reflection, which costs nothing to set up, and switches to a direct call once the handler has
 * proven to be busy.
 */
final class HandlerExecutor implements EventExecutor {

  static final int CALLS_BEFORE_DIRECT = 200;

  private final JavaSkriptPlugin plugin;
  private final String scriptKey;
  private final ScriptClassLoader classLoader;
  private final Listener listener;
  private final Method method;
  private final Class<? extends Event> eventClass;
  private final ScriptProfiler.Meter meter;
  private int calls; // a lost update on Folia only delays the switch
  private volatile Consumer<Event> direct;

  HandlerExecutor(
      JavaSkriptPlugin plugin,
      String scriptKey,
      ScriptClassLoader classLoader,
      Listener listener,
      Method method,
      Class<? extends Event> eventClass) {
    this.plugin = plugin;
    this.scriptKey = scriptKey;
    this.classLoader = classLoader;
    this.listener = listener;
    this.method = method;
    this.eventClass = eventClass;
    this.meter = plugin.getProfiler().meter(scriptKey, "EVENT", eventClass.getSimpleName());
  }

  @Override
  public void execute(Listener ignored, Event event) {
    if (!eventClass.isInstance(event)) {
      return;
    }
    Consumer<Event> call = direct;
    long start = meter.start();
    try {
      if (call != null) {
        call.accept(event);
      } else {
        method.invoke(listener, event);
      }
    } catch (InvocationTargetException e) {
      failed(e.getCause() != null ? e.getCause() : e);
    } catch (Throwable t) {
      failed(t);
    } finally {
      meter.stop(start);
    }
    if (call == null && calls <= CALLS_BEFORE_DIRECT && ++calls == CALLS_BEFORE_DIRECT) {
      direct = link();
    }
  }

  boolean isDirect() {
    return direct != null;
  }

  private void failed(Throwable error) {
    ScriptErrorFormatter.log(plugin, scriptKey, "event handler " + method.getName(), error);
  }

  /** The handler as a direct call, or null to stay with reflection. */
  @SuppressWarnings("unchecked")
  private Consumer<Event> link() {
    Class<?> owner = method.getDeclaringClass();
    if (Modifier.isStatic(method.getModifiers()) || owner.getClassLoader() != classLoader) {
      return null;
    }
    try {
      MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, classLoader.lookup());
      MethodHandle handler = lookup.unreflect(method);
      return (Consumer<Event>)
          LambdaMetafactory.metafactory(
                  lookup,
                  "accept",
                  MethodType.methodType(Consumer.class, owner),
                  MethodType.methodType(void.class, Object.class),
                  handler,
                  MethodType.methodType(void.class, eventClass))
              .getTarget()
              .invoke(listener);
    } catch (Throwable t) {
      plugin.debug("Calling " + method + " by reflection: " + t);
      return null;
    }
  }
}
