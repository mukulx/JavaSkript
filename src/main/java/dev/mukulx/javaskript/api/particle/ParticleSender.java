package dev.mukulx.javaskript.api.particle;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Hands particles to the server, in the way its version wants it, and stops extreme amounts. */
final class ParticleSender {

  /** Since 26.3 the speed has three axes, and the old method is going to be removed. */
  private static final MethodHandle WITH_AXES = findWithAxes();

  /** The usual randomization, or null on versions without a choice. */
  static final Object RANDOMIZATION = randomization("default");

  static final int DEFAULT_LIMIT = 20_000;
  private static final long TICK = 50_000_000L;

  private static long window;
  private static int left;
  private static int limit;
  private static long lastWarning;

  private ParticleSender() {}

  private static MethodHandle findWithAxes() {
    for (Method method : World.class.getMethods()) {
      if (method.getName().equals("spawnParticle") && method.getParameterCount() == 16) {
        try {
          MethodType type =
              MethodHandles.publicLookup()
                  .unreflect(method)
                  .type()
                  .changeParameterType(14, Object.class)
                  .changeParameterType(16, Object.class);
          return MethodHandles.publicLookup().unreflect(method).asType(type);
        } catch (IllegalAccessException e) {
          return null;
        }
      }
    }
    return null;
  }

  /** The randomization of this name, or null on versions without it. */
  static Object randomization(String name) {
    String wanted =
        switch (Check.given("randomization", name).trim().toLowerCase(Locale.ROOT)) {
          case "default" -> "DEFAULT";
          case "alternative" -> "ALTERNATIVE";
          case "alternative_with_speed" -> "ALTERNATIVE_WITH_SPEED";
          default ->
              throw new IllegalArgumentException(
                  "There is no randomization '"
                      + name
                      + "'. Use default, alternative or alternative_with_speed");
        };
    if (WITH_AXES == null) {
      return null;
    }
    for (Class<?> type : Particle.class.getClasses()) {
      if (type.getSimpleName().equals("RandomizationType")) {
        for (Object constant : type.getEnumConstants()) {
          if (((Enum<?>) constant).name().equals(wanted)) {
            return constant;
          }
        }
      }
    }
    return null;
  }

  static void send(
      World world,
      Particle particle,
      List<Player> viewers,
      double x,
      double y,
      double z,
      int count,
      double offsetX,
      double offsetY,
      double offsetZ,
      double speedX,
      double speedY,
      double speedZ,
      Object data,
      boolean force,
      Object randomization) {
    if (WITH_AXES != null) {
      try {
        WITH_AXES.invokeExact(
            world,
            particle,
            viewers,
            (Player) null,
            x,
            y,
            z,
            count,
            offsetX,
            offsetY,
            offsetZ,
            speedX,
            speedY,
            speedZ,
            data,
            force,
            randomization);
        return;
      } catch (RuntimeException | Error e) {
        throw e;
      } catch (Throwable e) {
        throw new IllegalStateException(e);
      }
    }
    // One speed for all directions: the strongest one
    double speed = Math.abs(speedX) >= Math.abs(speedY) ? speedX : speedY;
    speed = Math.abs(speed) >= Math.abs(speedZ) ? speed : speedZ;
    world.spawnParticle(
        particle, viewers, null, x, y, z, count, offsetX, offsetY, offsetZ, speed, data, force);
  }

  /**
   * Ask before sending particles. The limit is for all scripts together and only there for mistakes
   * like a loop that never ends.
   *
   * @return false if this tick already has too many
   */
  static synchronized boolean allow(JavaSkriptPlugin plugin, String script, int amount) {
    long now = System.nanoTime();
    if (window == 0 || now - window >= TICK) {
      window = now;
      limit = plugin.getConfig().getInt("scripts.particle-limit", DEFAULT_LIMIT);
      left = limit;
    }
    if (limit <= 0) {
      return true;
    }
    // One effect larger than the whole limit is shown as well if it is the first
    if (left >= amount || left == limit) {
      left = Math.max(0, left - amount);
      return true;
    }
    if (lastWarning == 0 || now - lastWarning > 60_000_000_000L) {
      lastWarning = now;
      plugin
          .getLogger()
          .warning(
              "["
                  + script
                  + "] More than "
                  + limit
                  + " particles in one tick, some are not shown. Change scripts.particle-limit in"
                  + " config.yml if you need more (0 = no limit)");
    }
    return false;
  }
}
