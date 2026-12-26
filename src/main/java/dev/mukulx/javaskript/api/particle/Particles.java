package dev.mukulx.javaskript.api.particle;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.ScriptScheduler;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Particles from anywhere, without a script. For effects that repeat use {@code particle(...)} of
 * {@code Script} or a field of type {@link ParticleHelper}.
 */
public final class Particles {

  private static ParticleHelper shared;
  private static JavaSkriptPlugin owner;

  private Particles() {}

  private static synchronized ParticleHelper shared() {
    JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
    if (shared == null || owner != plugin) {
      owner = plugin;
      shared =
          new ParticleHelper(plugin, "particles", new ScriptScheduler(plugin, "particles"), false);
    }
    return shared;
  }

  /** Show particles once to everyone near, e.g. {@code "flame count:20 spread:0.5"}. */
  public static void spawn(Location location, String particle) {
    shared().create(particle).spawn(location);
  }

  public static void spawn(Entity entity, String particle) {
    shared().create(particle).spawn(entity);
  }

  /** Show particles once at a player, and only to them. */
  public static void show(Player player, String particle) {
    shared().create(particle).viewers(player).spawn(player);
  }

  /** Whether this Minecraft version has the particle. */
  public static boolean exists(String name) {
    ParticleType type = name == null ? null : ParticleType.find(name);
    return type != null && !type.missing();
  }

  /** All particles of this Minecraft version. */
  public static List<String> names() {
    return ParticleType.all().stream().map(ParticleType::name).toList();
  }
}
