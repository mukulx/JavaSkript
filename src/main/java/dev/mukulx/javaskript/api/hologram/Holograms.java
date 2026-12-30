package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.HologramHelper;
import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Static shorthand facade for Paper Display Entity Holograms.
 *
 * <p>Enables 1-line creation of 3D floating text, items, and blocks anywhere:
 *
 * <pre>{@code
 * Holograms.text(loc, "<gradient:#ff5555:#ffaa00><bold>SPAWN</bold></gradient>");
 * Holograms.item(loc, new ItemStack(Material.DIAMOND_SWORD));
 * Holograms.create(loc, "<gold>Line 1", "<yellow>Line 2").spawn();
 * }</pre>
 */
public final class Holograms {

  private static HologramHelper helper;

  // They would stay behind when the script that made them unloads
  private static final Map<ClassLoader, Set<Hologram>> OF_SCRIPTS = new WeakHashMap<>();

  private Holograms() {}

  private static HologramHelper get() {
    if (helper == null) {
      helper = new HologramHelper(JavaSkriptPlugin.getInstance());
    }
    return helper;
  }

  public static void setInstance(HologramHelper h) {
    helper = h;
  }

  private static Hologram own(Hologram hologram) {
    ClassLoader script = ScriptClassLoader.ofCaller();
    if (script != null) {
      synchronized (OF_SCRIPTS) {
        OF_SCRIPTS
            .computeIfAbsent(script, key -> Collections.newSetFromMap(new WeakHashMap<>()))
            .add(hologram);
      }
    }
    return hologram;
  }

  /** Remove the holograms that a script made with this class. */
  public static void removeAllOf(ClassLoader script) {
    Set<Hologram> holograms;
    synchronized (OF_SCRIPTS) {
      holograms = OF_SCRIPTS.remove(script);
    }
    if (holograms != null) {
      holograms.forEach(Hologram::remove);
    }
  }

  /** Create a fluent Hologram builder at the location. */
  public static Hologram create(Location location) {
    return own(get().create(location));
  }

  /** Create a multi-line text hologram builder at the location. */
  public static Hologram create(Location location, String... lines) {
    return own(get().create(location, lines));
  }

  /** Create a multi-line text hologram builder at the location with components. */
  public static Hologram create(Location location, Component... lines) {
    return own(get().create(location, lines));
  }

  /** Create a single-line floating text hologram and spawn it immediately. */
  public static Hologram text(Location location, String text) {
    return create(location).line(text).spawn();
  }

  /** Create a single-line floating text hologram with custom scale and spawn it immediately. */
  public static Hologram text(Location location, String text, double scale) {
    return create(location).line(text).scale(scale).spawn();
  }

  /** Create a single-line floating text hologram with Component and spawn it immediately. */
  public static Hologram text(Location location, Component text) {
    return create(location).line(text).spawn();
  }

  /**
   * Create a single-line floating text hologram with Component and custom scale and spawn it
   * immediately.
   */
  public static Hologram text(Location location, Component text, double scale) {
    return create(location).line(text).scale(scale).spawn();
  }

  /** Create a floating 3D item showcase and spawn it immediately. */
  public static Hologram item(Location location, ItemStack item) {
    return create(location).item(item).spawn();
  }

  /** Create a floating 3D item showcase with custom scale and spawn it immediately. */
  public static Hologram item(Location location, ItemStack item, double scale) {
    return create(location).item(item, scale).spawn();
  }

  /** Create a floating 3D item showcase from Material and spawn it immediately. */
  public static Hologram item(Location location, Material material) {
    return create(location).item(new ItemStack(material)).spawn();
  }

  /**
   * Create a floating 3D item showcase from Material with custom scale and spawn it immediately.
   */
  public static Hologram item(Location location, Material material, double scale) {
    return create(location).item(new ItemStack(material), scale).spawn();
  }

  /** Create a floating 3D block showcase and spawn it immediately. */
  public static Hologram block(Location location, Material material) {
    return create(location).block(material).spawn();
  }

  /** Create a floating 3D block showcase with custom scale and spawn it immediately. */
  public static Hologram block(Location location, Material material, double scale) {
    return create(location).block(material).scale(scale).spawn();
  }

  /** Remove all active holograms spawned via this facade. */
  public static void removeAll() {
    get().removeAll();
  }

  /** Get all active holograms spawned via this facade. */
  public static Collection<Hologram> getAll() {
    return get().getAll();
  }
}
