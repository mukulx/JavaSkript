package dev.mukulx.javaskript.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import dev.mukulx.javaskript.script.compiler.ScriptCompiler;
import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import org.bukkit.World;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldSaveEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Calls handlers of a really compiled script, in its own class loader. */
class HandlerExecutorTest {

  private static final String SCRIPT =
      """
      import org.bukkit.event.*;
      import org.bukkit.event.world.WorldSaveEvent;
      public class Hot extends Base implements Listener {
        public static int hits;
        public void visible(WorldSaveEvent e) { hits++; }
        private void hidden(WorldSaveEvent e) { hits++; }
        static void shared(WorldSaveEvent e) { hits++; }
        public boolean returning(WorldSaveEvent e) { hits++; return true; }
        public void failing(WorldSaveEvent e) { hits++; throw new IllegalStateException("x"); }
      }
      class Base { void inherited(WorldSaveEvent e) { Hot.hits++; } }
      """;
  private static final int CALLS = HandlerExecutor.CALLS_BEFORE_DIRECT + 50;

  @TempDir Path temp;
  private JavaSkriptPlugin plugin;
  private ScriptProfiler profiler;
  private ScriptClassLoader loader;
  private Class<?> script;
  private final Event event = new WorldSaveEvent(mock(World.class));

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create(temp.toFile());
    profiler = new ScriptProfiler(plugin);
    when(plugin.getProfiler()).thenReturn(profiler);
    Map<String, byte[]> classes = new ScriptCompiler(plugin).compileAll("Hot.java", SCRIPT);
    loader = new ScriptClassLoader(plugin, "Hot.java");
    script = loader.defineClasses(classes).get("Hot");
  }

  private HandlerExecutor run(Class<?> owner, String name) throws Exception {
    Method method = owner.getDeclaredMethod(name, WorldSaveEvent.class);
    method.setAccessible(true);
    var constructor = script.getDeclaredConstructor();
    Listener listener = (Listener) constructor.newInstance();
    HandlerExecutor executor =
        new HandlerExecutor(plugin, "Hot.java", loader, listener, method, WorldSaveEvent.class);
    script.getField("hits").setInt(null, 0);
    for (int i = 0; i < CALLS; i++) {
      executor.execute(listener, event);
    }
    assertEquals(CALLS, script.getField("hits").getInt(null), name);
    return executor;
  }

  @Test
  void busyHandlersAreCalledDirectly() throws Exception {
    for (String name : new String[] {"visible", "hidden", "returning"}) {
      assertTrue(run(script, name).isDirect(), name);
    }
    assertTrue(run(script.getSuperclass(), "inherited").isDirect());
  }

  @Test
  void handlersThatCannotBeLinkedKeepWorking() throws Exception {
    assertFalse(run(script, "shared").isDirect());
  }

  @Test
  void anExceptionNeverLeavesTheExecutor() throws Exception {
    assertTrue(run(script, "failing").isDirect());
  }

  @Test
  void everyCallIsCounted() throws Exception {
    run(script, "visible");
    assertEquals(CALLS, profiler.getTotalRecordedCalls());
  }
}
