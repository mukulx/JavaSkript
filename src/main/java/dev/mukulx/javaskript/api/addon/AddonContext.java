package dev.mukulx.javaskript.api.addon;

import dev.mukulx.javaskript.api.JavaSkriptAPI;
import dev.mukulx.javaskript.api.resourcepack.ResourcePackBuilder;
import dev.mukulx.javaskript.api.resourcepack.ResourcePackHelper;
import java.util.logging.Logger;

/**
 * What an addon uses to add things to JavaSkript. Everything added here belongs to the addon and is
 * removed when the addon is unregistered or its plugin is disabled.
 *
 * <pre>{@code
 * public void onEnable(AddonContext context) {
 *     context.inject(DiscordService.class, (script, type, name) -> new DiscordService());
 *     context.resourcePack("main").texture("gui/badge", png).register();
 *     context.onDisable(bot::shutdown);
 * }
 * }</pre>
 */
public final class AddonContext {

  private final AddonRegistry registry;
  private final AddonRegistry.Registration registration;
  private final JavaSkriptAPI api;
  private final Logger logger;
  private ResourcePackHelper packs;

  AddonContext(
      AddonRegistry registry,
      AddonRegistry.Registration registration,
      JavaSkriptAPI api,
      Logger logger) {
    this.registry = registry;
    this.registration = registration;
    this.api = api;
    this.logger = logger;
  }

  /** All of JavaSkript's API. */
  public JavaSkriptAPI api() {
    return api;
  }

  public Logger logger() {
    return logger;
  }

  /** Fill in script fields of this type. */
  public <T> AddonContext inject(Class<T> type, FieldInjector<T> injector) {
    registry.addInjector(registration, type, null, injector);
    return this;
  }

  /** Fill in script fields with this name, ignoring case. */
  public AddonContext inject(String fieldName, FieldInjector<?> injector) {
    registry.addInjector(registration, null, fieldName, injector);
    return this;
  }

  /** Start building a resource pack; its default namespace is the addon's name. */
  public synchronized ResourcePackBuilder resourcePack(String name) {
    if (packs == null) {
      packs = new ResourcePackHelper(api.getResourcePackManager(), registration.addon().getName());
      onDisable(packs::close);
    }
    return packs.create(name);
  }

  /** Run something when the addon is disabled. The last one added runs first. */
  public AddonContext onDisable(Runnable cleanup) {
    registration.cleanups().push(cleanup);
    return this;
  }
}
