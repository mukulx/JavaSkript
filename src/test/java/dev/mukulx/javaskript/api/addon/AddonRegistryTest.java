package dev.mukulx.javaskript.api.addon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.TestPlugin;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AddonRegistryTest {

  @TempDir File temp;
  private AddonRegistry registry;
  private final List<String> log = new ArrayList<>();

  @BeforeEach
  void setUp() {
    registry = new AddonRegistry(TestPlugin.create(temp));
  }

  private JavaSkriptAddon addon(
      String name, List<String> dependencies, Consumer<AddonContext> onEnable) {
    return new JavaSkriptAddon() {
      @Override
      public String getName() {
        return name;
      }

      @Override
      public String getVersion() {
        return "1";
      }

      @Override
      public List<String> getDependencies() {
        return dependencies;
      }

      @Override
      public void onEnable(AddonContext context) {
        log.add("+" + name);
        onEnable.accept(context);
      }

      @Override
      public void onDisable(dev.mukulx.javaskript.api.JavaSkriptAPI api) {
        log.add("-" + name);
      }
    };
  }

  private Object resolve(Class<?> type, String name) {
    return registry.resolveInjection(null, type, name);
  }

  @Test
  void injectorsGoAwayWithTheirAddon() {
    JavaSkriptAddon addon =
        addon(
            "a",
            List.of(),
            context -> {
              context.inject(String.class, (s, t, n) -> "context");
              // The old way, called while the addon is enabled
              registry.registerInjector("count", (s, t, n) -> 5);
              context.onDisable(() -> log.add("cleanup"));
            });
    registry.registerAddon(addon);
    assertEquals("context", resolve(String.class, "x"));
    assertEquals(5, resolve(Integer.class, "Count"));

    registry.unregisterAddon(addon);

    assertNull(resolve(String.class, "x"));
    assertNull(resolve(Integer.class, "count"));
    assertEquals(List.of("+a", "-a", "cleanup"), log);
  }

  @Test
  void anAddonThatFailsLeavesNothingBehind() {
    registry.registerAddon(
        addon(
            "broken",
            List.of(),
            context -> {
              context.inject(String.class, (s, t, n) -> "left over");
              throw new IllegalStateException("no");
            }));

    assertTrue(registry.getAddons().isEmpty());
    assertNull(resolve(String.class, "x"));
  }

  @Test
  void aSecondAddonCannotTakeAName() {
    JavaSkriptAddon first = addon("Same", List.of(), c -> {});
    registry.registerAddon(first);
    registry.registerAddon(addon("same", List.of(), c -> {}));

    assertEquals(List.of(first), List.copyOf(registry.getAddons()));
  }

  @Test
  void addonsWaitForTheirDependencies() {
    JavaSkriptAddon base = addon("base", List.of(), c -> {});
    JavaSkriptAddon top = addon("top", List.of("Base"), c -> {});
    registry.registerAddon(top);
    assertEquals(Map.of(top, List.of("Base")), registry.getWaitingAddons());

    registry.registerAddon(base);
    registry.unregisterAddon(base);
    assertEquals(List.of("+base", "+top", "-top", "-base"), log);
    assertEquals(Map.of(top, List.of("Base")), registry.getWaitingAddons());

    registry.registerAddon(base);
    assertEquals(2, registry.getAddons().size());
  }

  @Test
  void aFailingOrWrongInjectorDoesNotStopTheNextOne() {
    registry.registerUniversalInjector((s, t, n) -> "fallback");
    registry.registerInjector("x", (s, t, n) -> 1);
    registry.registerInjector(
        String.class,
        (s, t, n) -> {
          throw new IllegalStateException("no");
        });

    assertEquals("fallback", resolve(String.class, "x"));
  }

  @Test
  void versionsAreComparedByNumber() {
    assertTrue(AddonRegistry.compareVersions("2.10.0", "2.9") > 0);
    assertEquals(0, AddonRegistry.compareVersions("2.2.0-SNAPSHOT", "2.2"));
  }
}
