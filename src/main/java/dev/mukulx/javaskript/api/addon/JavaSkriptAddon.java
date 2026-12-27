package dev.mukulx.javaskript.api.addon;

import dev.mukulx.javaskript.api.JavaSkriptAPI;
import java.util.List;

/** Interface implemented by external plugins or addons extending JavaSkript. */
public interface JavaSkriptAddon {

  /**
   * The display name of this addon.
   *
   * @return Addon name (e.g. "JavaSkript-Discord", "WorldGuard-Bridge")
   */
  String getName();

  /**
   * The version string of this addon.
   *
   * @return Version string (e.g. "1.0.0")
   */
  String getVersion();

  /**
   * The author(s) of this addon.
   *
   * @return Author name
   */
  default String getAuthor() {
    return "Unknown";
  }

  /**
   * A short description of this addon.
   *
   * @return Description text
   */
  default String getDescription() {
    return "";
  }

  /** Names of addons that must be enabled first. This addon waits until they are. */
  default List<String> getDependencies() {
    return List.of();
  }

  /** The oldest JavaSkript version this addon works with, e.g. {@code 2.3.0}. Empty means any. */
  default String getMinimumVersion() {
    return "";
  }

  /**
   * Called when the addon is enabled. What it adds through the context is removed for it. By
   * default this calls {@link #onEnable(JavaSkriptAPI)}.
   */
  default void onEnable(AddonContext context) {
    onEnable(context.api());
  }

  /**
   * Called when the addon is enabled, unless it has {@link #onEnable(AddonContext)}.
   *
   * @param api The JavaSkript public API instance
   */
  default void onEnable(JavaSkriptAPI api) {}

  /**
   * Called when the addon is unregistered, its plugin is disabled or JavaSkript shuts down.
   *
   * @param api The JavaSkript public API instance
   */
  default void onDisable(JavaSkriptAPI api) {}
}
