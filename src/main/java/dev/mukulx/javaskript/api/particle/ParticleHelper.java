package dev.mukulx.javaskript.api.particle;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.ScriptScheduler;
import dev.mukulx.javaskript.api.TaskHandle;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;

/** The particle effects of a script. They end when the script unloads. */
public final class ParticleHelper {

  private final JavaSkriptPlugin plugin;
  private final String scriptKey;
  private final ScriptScheduler scheduler;
  private final boolean repeat;

  private final Set<ParticleEffect> running = ConcurrentHashMap.newKeySet();
  private final Map<String, ParticleEffect> named = new ConcurrentHashMap<>();
  private final Set<String> warned = ConcurrentHashMap.newKeySet();
  private volatile boolean closed;

  public ParticleHelper(JavaSkriptPlugin plugin, String scriptKey, ScriptScheduler scheduler) {
    this(plugin, scriptKey, scheduler, true);
  }

  ParticleHelper(
      JavaSkriptPlugin plugin, String scriptKey, ScriptScheduler scheduler, boolean repeat) {
    this.plugin = plugin;
    this.scriptKey = scriptKey;
    this.scheduler = scheduler;
    this.repeat = repeat;
  }

  /**
   * An effect from its short form: the name and any options.
   *
   * @param text e.g. {@code flame} or {@code dust red size:2 count:20 circle:2}
   */
  public ParticleEffect create(String text) {
    return ParticleText.parse(this, text);
  }

  public ParticleEffect create(Particle particle) {
    return new ParticleEffect(this, ParticleType.of(particle));
  }

  /** The running effect with this name, or null. */
  public ParticleEffect get(String name) {
    return name == null ? null : named.get(name);
  }

  /** All running effects of this script. */
  public List<ParticleEffect> list() {
    return List.copyOf(running);
  }

  /** Remove the effect with this name, if there is one. */
  public boolean remove(String name) {
    ParticleEffect effect = get(name);
    if (effect == null) {
      return false;
    }
    effect.remove();
    return true;
  }

  /** Remove all effects at this entity or player. */
  public void removeAll(Entity entity) {
    for (ParticleEffect effect : running) {
      if (entity != null && entity.equals(effect.entity())) {
        effect.remove();
      }
    }
  }

  /** Remove all effects of this script. */
  public void removeAll() {
    for (ParticleEffect effect : running) {
      effect.remove();
    }
  }

  /** Called when the script unloads: ends everything without telling the script. */
  public void close() {
    closed = true;
    for (ParticleEffect effect : running) {
      effect.end(false);
    }
  }

  // ==========================================
  // For the effects
  // ==========================================

  boolean canRepeat() {
    return repeat;
  }

  boolean started(ParticleEffect effect, String name) {
    if (closed) {
      return false;
    }
    running.add(effect);
    if (name != null) {
      replace(effect, name);
    }
    if (closed) {
      ended(effect);
      return false;
    }
    return true;
  }

  void renamed(ParticleEffect effect, String old, String name) {
    if (old != null) {
      named.remove(old, effect);
    }
    replace(effect, name);
  }

  private void replace(ParticleEffect effect, String name) {
    ParticleEffect before = named.put(name, effect);
    if (before != null && before != effect) {
      running.remove(before);
      before.replace();
    }
  }

  void ended(ParticleEffect effect) {
    running.remove(effect);
    named.values().remove(effect);
  }

  void failed(Throwable error) {
    ScriptErrorFormatter.log(plugin, scriptKey, "particle effect", error);
  }

  void warnMissing(String particle) {
    if (warned.add(particle)) {
      plugin
          .getLogger()
          .warning(
              "["
                  + scriptKey
                  + "] Minecraft "
                  + Bukkit.getMinecraftVersion()
                  + " has no particle '"
                  + particle
                  + "', so it is not shown. Use orElse(\"flame\") to show another one instead");
    }
  }

  boolean allow(int amount) {
    return ParticleSender.allow(plugin, scriptKey, amount);
  }

  /** Now if this thread may use the place, else on the one that may. */
  void runAt(Object target, Runnable action) {
    if (target instanceof Entity entity) {
      if (Bukkit.isOwnedByCurrentRegion(entity)) {
        action.run();
      } else {
        scheduler.runAtEntity(entity, action);
      }
    } else if (Bukkit.isOwnedByCurrentRegion((Location) target)) {
      action.run();
    } else {
      scheduler.runAtLocation((Location) target, action);
    }
  }

  TaskHandle repeatAt(Object target, Runnable action, Runnable gone, long delay, long period) {
    return target instanceof Entity entity
        ? scheduler.runTimerAtEntity(entity, action, gone, delay, period)
        : scheduler.runTimerAtLocation((Location) target, action, delay, period);
  }
}
