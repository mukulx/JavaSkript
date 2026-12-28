package dev.mukulx.javaskript.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptLoadResult.Status;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

/** Runs the real pipeline: ECJ compile, class loading, instance creation and unload. */
class ScriptLoadingTest {

  private static final String COUNTER_SCRIPT =
      """
      public class Hello {
        public static int enabled;
        public static int disabled;
        public void onEnable() { enabled++; }
        public void onDisable() { disabled++; }
      }
      """;

  @TempDir Path temp;
  private ScriptManager manager;
  // Stands in for the server thread: tasks queue here until a test runs them
  private final BlockingQueue<Runnable> serverTasks = new LinkedBlockingQueue<>();

  @BeforeEach
  void setUp() {
    manager = newManager();
  }

  /** A manager as it would be after a restart on the same data folder. */
  private ScriptManager newManager() {
    JavaSkriptPlugin plugin = mock(JavaSkriptPlugin.class, RETURNS_DEEP_STUBS);
    when(plugin.getDataFolder()).thenReturn(temp.toFile());
    when(plugin.getLogger()).thenReturn(Logger.getLogger("JavaSkriptTest"));
    when(plugin.getServer().getPluginManager().getPlugins()).thenReturn(new Plugin[0]);
    when(plugin.getName()).thenReturn("JavaSkript");
    when(plugin.isEnabled()).thenReturn(true);
    ScriptManager created = new ScriptManager(plugin, serverTasks::add, serverTasks::add);
    when(plugin.getScriptManager()).thenReturn(created);
    return created;
  }

  private File write(String name, String source) throws Exception {
    File file = new File(manager.getScriptsFolder(), name);
    file.getParentFile().mkdirs();
    Files.writeString(file.toPath(), source);
    return file;
  }

  private static int field(ScriptInstance instance, String name) throws Exception {
    return instance.getScriptClass().getField(name).getInt(null);
  }

  @Test
  void loadRunsOnEnableAndUnloadRunsOnDisable() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);

    assertTrue(manager.loadScript(script));

    ScriptInstance instance = manager.getScript("Hello");
    assertNotNull(instance);
    assertEquals(1, field(instance, "enabled"));

    assertTrue(manager.unloadScript("Hello"));
    assertEquals(1, field(instance, "disabled"));
    assertNull(manager.getScript("Hello"));
  }

  @Test
  void disabledTextInsideAJavaTextBlockDoesNotDisableTheScript() throws Exception {
    File script =
        write("Hello.java", "public class Hello { String text = \"\"\"\n@Disabled\n\"\"\"; }");
    manager.compileAhead(manager.getScriptsFolder()).get(60, TimeUnit.SECONDS);
    var ahead = ScriptManager.class.getDeclaredField("ahead");
    ahead.setAccessible(true);
    assertTrue(((java.util.Map<?, ?>) ahead.get(manager)).containsKey(script));
    assertTrue(manager.loadScript(script));
    assertNotNull(manager.getScript("Hello"));
  }

  @Test
  void dependencyExamplesInTextBlocksAreNotDownloaded() throws Exception {
    var extract = ScriptManager.class.getDeclaredMethod("extractDependencies", String.class);
    extract.setAccessible(true);
    String source =
        "// @dependency org.example:real:1.0\n"
            + "public class Hello { String text = \"\"\"\n"
            + "@ScriptDependency(\"org.example:fake:1.0\")\n"
            + "// @dependency org.example:fake-comment:1.0\n"
            + "\"\"\"; }";
    assertEquals(List.of("org.example:real:1.0"), extract.invoke(manager, source));
  }

  @Test
  void loadingDisabledCopyKeepsTheActiveScriptRunning() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance running = manager.getScript("Hello");
    File copy = write("-Hello.java", COUNTER_SCRIPT);
    assertFalse(manager.loadScript(copy));
    assertSame(running, manager.getScript("Hello"));
    assertEquals(0, field(running, "disabled"));
  }

  @Test
  void loadingRenamedDisabledScriptUnloadsTheOldInstance() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance running = manager.getScript("Hello");
    File disabled = new File(script.getParentFile(), "-Hello.java");
    Files.move(script.toPath(), disabled.toPath());
    assertFalse(manager.loadScript(disabled));
    assertNull(manager.getScript("Hello"));
    assertEquals(1, field(running, "disabled"));
  }

  @Test
  void reloadReplacesTheRunningInstance() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance first = manager.getScript("Hello");

    Files.writeString(script.toPath(), COUNTER_SCRIPT + "\n// edited\n");
    assertTrue(manager.loadScript(script));

    ScriptInstance second = manager.getScript("Hello");
    assertNotSame(first, second);
    assertEquals(1, field(first, "disabled"), "old instance must be disabled on reload");
    assertEquals(1, field(second, "enabled"));
  }

  @Test
  void reloadOfUnchangedFileStillReinitializes() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance first = manager.getScript("Hello");

    assertTrue(manager.loadScript(script));

    assertNotSame(first, manager.getScript("Hello"));
    assertEquals(1, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void changedContentWithPreservedTimeIsReloaded() throws Exception {
    File script = write("Hello.java", "public class Hello { public int value() { return 1; } }");
    assertTrue(manager.loadScript(script));
    assertTrue(manager.isLoadedAndUnchanged(script));
    var time = Files.getLastModifiedTime(script.toPath());
    Files.writeString(script.toPath(), "public class Hello { public int value() { return 2; } }");
    Files.setLastModifiedTime(script.toPath(), time);

    assertFalse(manager.isLoadedAndUnchanged(script));
    assertTrue(manager.loadScript(script));
    ScriptInstance running = manager.getScript("Hello");
    assertEquals(2, running.getScriptClass().getMethod("value").invoke(running.getInstance()));
    assertTrue(manager.isLoadedAndUnchanged(script));
  }

  @Test
  void brokenEditKeepsTheRunningScript() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance running = manager.getScript("Hello");

    Files.writeString(script.toPath(), "public class Hello { int x = \"not an int\"; }");

    assertFalse(manager.loadScript(script));
    assertSame(running, manager.getScript("Hello"));
    assertEquals(0, field(running, "disabled"), "running script must not have been unloaded");
  }

  @Test
  void packagedScriptNeverPicksANestedClassAsMain() throws Exception {
    File script =
        write(
            "Packaged.java",
            """
            package demo;
            public class Packaged {
              public static class Helper {}
              public static class Other {}
            }
            """);

    assertTrue(manager.loadScript(script));
    assertEquals("demo.Packaged", manager.getScript("Packaged").getScriptClass().getName());
  }

  @Test
  void failingOnEnableFailsTheLoad() throws Exception {
    File script =
        write(
            "Broken.java",
            "public class Broken { public void onEnable() { throw new IllegalStateException(); } }");

    assertFalse(manager.loadScript(script));
    assertNull(manager.getScript("Broken"));
  }

  @Test
  void commandNameComesFromTheAnnotationThenTheClassName() {
    @ScriptCommand("Fly")
    class Named {}
    class HealCommand {}
    class RecommendCommand {}

    assertEquals("fly", ScriptListeners.commandName(Named.class));
    assertEquals("heal", ScriptListeners.commandName(HealCommand.class));
    assertEquals("recommend", ScriptListeners.commandName(RecommendCommand.class));
  }

  @Test
  void failedReloadKeepsThePreviousVersionRunning() throws Exception {
    File script = write("Flaky.java", "public class Flaky { public void onEnable() {} }");
    assertTrue(manager.loadScript(script));

    write(
        "Flaky.java",
        "public class Flaky { public void onEnable() { throw new IllegalStateException(); } }");

    assertFalse(manager.loadScript(script));
    assertNotNull(manager.getScript("Flaky"));
  }

  @Test
  void disabledMarkerSkipsTheScript() throws Exception {
    File script = write("Off.java", "@Disabled\npublic class Off {}\n");

    assertFalse(manager.loadScript(script));
    assertNull(manager.getScript("Off"));
  }

  @Test
  void loadAllLoadsEveryEnabledScript() throws Exception {
    write("A.java", "public class A {}");
    write("sub/B.java", "public class B {}");
    write("-C.java", "public class C {}");

    manager.loadAllScripts();

    assertEquals(2, manager.getLoadedScripts().size());
    assertNotNull(manager.getScript("A"));
    assertNotNull(manager.getScript("sub/B"));
  }

  /** Wait for the background compile to hand back to the "server thread", then run that task. */
  private void runNextServerTask() throws Exception {
    Runnable task = serverTasks.poll(60, TimeUnit.SECONDS);
    assertNotNull(task, "background compile never finished");
    task.run();
  }

  @Test
  void asyncLoadCompilesInTheBackgroundThenActivatesOnTheServerThread() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    AtomicReference<ScriptLoadResult> result = new AtomicReference<>();

    manager.loadScriptAsync(script, result::set);

    assertNull(result.get(), "nothing is reported before the server thread finishes the load");
    assertNull(manager.getScript("Hello"), "nothing is activated before the server thread runs");
    runNextServerTask();
    assertEquals(Status.LOADED, result.get().status());
    assertEquals(1, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void asyncBrokenEditReportsErrorsAndKeepsTheRunningVersion() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    ScriptInstance running = manager.getScript("Hello");
    Files.writeString(script.toPath(), "public class Hello {\n  int x = \"not an int\";\n}\n");
    AtomicReference<ScriptLoadResult> result = new AtomicReference<>();

    manager.loadScriptAsync(script, result::set);
    runNextServerTask();

    assertEquals(Status.FAILED, result.get().status());
    assertEquals(1, result.get().errors().size());
    assertEquals(2, result.get().errors().get(0).line());
    assertTrue(result.get().errors().get(0).message().contains("Type mismatch"));
    assertSame(running, manager.getScript("Hello"));
    assertEquals(0, field(running, "disabled"));
  }

  @Test
  void aNewerLoadSupersedesAnEarlierAsyncLoad() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    AtomicReference<ScriptLoadResult> first = new AtomicReference<>();
    AtomicReference<ScriptLoadResult> second = new AtomicReference<>();

    manager.loadScriptAsync(script, first::set);
    Files.writeString(script.toPath(), COUNTER_SCRIPT + "\n// second edit\n");
    manager.loadScriptAsync(script, second::set);
    runNextServerTask();
    runNextServerTask();

    assertEquals(Status.SUPERSEDED, first.get().status());
    assertEquals(Status.LOADED, second.get().status());
    assertEquals(1, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void unloadingWhileCompilingDropsTheLoad() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    AtomicReference<ScriptLoadResult> result = new AtomicReference<>();

    manager.loadScriptAsync(script, result::set);
    manager.unloadScript("Hello");
    runNextServerTask();

    assertEquals(Status.SUPERSEDED, result.get().status());
    assertNull(manager.getScript("Hello"));
  }

  @Test
  void disablingWhileCompilingSkipsTheLoad() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    AtomicReference<ScriptLoadResult> result = new AtomicReference<>();

    manager.loadScriptAsync(script, result::set);
    assertTrue(manager.disableScript("Hello"));
    runNextServerTask();

    assertEquals(Status.SKIPPED, result.get().status());
    assertNull(manager.getScript("Hello"));
  }

  @Test
  void asyncLoadOfADisabledScriptIsSkippedImmediately() throws Exception {
    File script = write("Off.java", "@Disabled\npublic class Off {}\n");
    AtomicReference<ScriptLoadResult> result = new AtomicReference<>();

    manager.loadScriptAsync(script, result::set);

    assertEquals(Status.SKIPPED, result.get().status());
    assertTrue(serverTasks.isEmpty());
  }

  @Test
  void aScriptThatFailsWithAnErrorDoesNotStopTheOthers() throws Exception {
    write("A.java", "public class A { static int x = 1 / 0; }");
    write(
        "B.java",
        "public class B { public void onEnable() { throw new NoClassDefFoundError(); } }");
    write("C.java", "public class C { public C() { throw new StackOverflowError(); } }");
    write("D.java", "public class D {}");

    manager.loadAllScripts();

    assertEquals(java.util.Set.of("D.java"), manager.getLoadedScripts().keySet());
  }

  @Test
  void aReloadThatDiesInAStaticInitializerRestoresThePreviousVersion() throws Exception {
    File script = write("Flaky.java", "public class Flaky {}");
    assertTrue(manager.loadScript(script));

    write("Flaky.java", "public class Flaky { static int x = 1 / 0; }");

    assertFalse(manager.loadScript(script));
    assertNotNull(manager.getScript("Flaky"));
  }

  @Test
  void disablingByShortNameUnloadsTheScriptInAFolder() throws Exception {
    File script = write("sub/Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));

    assertTrue(manager.disableScript("Hello"));

    assertTrue(manager.getLoadedScripts().isEmpty());
  }

  @Test
  void aNestedPublicClassBeforeTheMainClassCompiles() throws Exception {
    File script =
        write("Main.java", "class Helper { public static class Inner {} }\npublic class Main {}\n");

    assertTrue(manager.loadScript(script));
  }

  @Test
  void bytecodeIsReusedAfterARestartUntilTheSourceChanges() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    assertTrue(manager.loadScript(script));
    File entry = new File(temp.toFile(), "cache/scripts/Hello.bin");
    assertTrue(entry.setLastModified(1_000_000L));

    manager = newManager();
    assertTrue(manager.loadScript(script));
    assertEquals(1_000_000L, entry.lastModified(), "unchanged source must not be compiled again");

    Files.writeString(script.toPath(), COUNTER_SCRIPT.replace("enabled++", "enabled += 5"));
    assertTrue(manager.loadScript(script));
    assertEquals(5, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void aBatchCompilesInTheBackgroundAndStartsOnTheServerThread() throws Exception {
    write("Hello.java", COUNTER_SCRIPT);
    write("Broken.java", "public class Broken { int x = ; }");
    AtomicReference<Thread> loadedOn = new AtomicReference<>();

    manager.whenCompiled(
        manager.getScriptsFolder(),
        () -> {
          loadedOn.set(Thread.currentThread());
          manager.loadAllScripts();
        });

    Runnable load = serverTasks.poll(30, TimeUnit.SECONDS);
    assertNotNull(load);
    assertNull(manager.getScript("Hello"));
    load.run();
    assertSame(Thread.currentThread(), loadedOn.get());
    assertEquals(1, field(manager.getScript("Hello"), "enabled"));
    assertNull(manager.getScript("Broken"));
  }

  private void runServerTasks() {
    for (Runnable task = serverTasks.poll(); task != null; task = serverTasks.poll()) {
      task.run();
    }
  }

  @Test
  void aGradualReloadTakesOneTickPerScriptWhenTheBudgetIsSpent() throws Exception {
    write("A.java", "@LoadAfter(\"B\") public class A {}");
    write("B.java", "public class B {}");
    manager.loadAllScripts();
    ScriptInstance before = manager.getScript("A");
    manager.batchNanosPerTick = 0;
    AtomicReference<Integer> done = new AtomicReference<>();

    manager.reloadAllGradually(() -> done.set(manager.getLoadedScripts().size()));
    runNextServerTask(); // the first unload ran at once, this is the second
    assertTrue(manager.getLoadedScripts().isEmpty());
    runNextServerTask();
    assertNotNull(manager.getScript("B"), "the order of @LoadAfter is kept");
    assertNull(manager.getScript("A"));
    assertNull(done.get());
    assertTrue(manager.isLoadingAll());
    runServerTasks();

    assertEquals(2, done.get());
    assertFalse(manager.isLoadingAll());
    assertNotSame(before, manager.getScript("A"));
  }

  @Test
  void unloadingEverythingStopsAGradualReload() throws Exception {
    write("A.java", "public class A {}");
    write("B.java", "public class B {}");
    manager.loadAllScripts();
    manager.batchNanosPerTick = 0;
    manager.reloadAllGradually(() -> {});

    manager.unloadAllScripts();
    runServerTasks();

    assertTrue(manager.getLoadedScripts().isEmpty());
  }

  @Test
  void aSecondGradualReloadReplacesTheFirst() throws Exception {
    write("Hello.java", COUNTER_SCRIPT);
    write("Other.java", "public class Other {}");
    manager.loadAllScripts();
    manager.batchNanosPerTick = 0;
    AtomicReference<String> done = new AtomicReference<>("");

    manager.reloadAllGradually(() -> done.updateAndGet(text -> text + "1"));
    manager.reloadAllGradually(() -> done.updateAndGet(text -> text + "2"));
    runServerTasks();

    assertEquals("2", done.get());
    assertEquals(2, manager.getLoadedScripts().size());
    assertEquals(1, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void aScriptUnloadedDuringAGradualReloadStaysUnloaded() throws Exception {
    write("A.java", "public class A {}");
    write("B.java", "public class B {}");
    manager.batchNanosPerTick = 0;
    manager.loadAllGradually(() -> {});

    manager.unloadScript("B");
    runServerTasks();

    assertEquals(java.util.Set.of("A.java"), manager.getLoadedScripts().keySet());
  }

  @Test
  void anEditAfterCompilingAheadIsNotMissed() throws Exception {
    File script = write("Hello.java", COUNTER_SCRIPT);
    manager.compileAhead(manager.getScriptsFolder()).get(60, TimeUnit.SECONDS);
    Files.writeString(script.toPath(), COUNTER_SCRIPT.replace("enabled++", "enabled += 5"));

    manager.loadAllScripts();

    assertEquals(5, field(manager.getScript("Hello"), "enabled"));
  }

  @Test
  void scriptsOfABatchDoNotSeeEachOther() throws Exception {
    // Location is Bukkit's in one script and a class of its own in the other
    write(
        "Uses.java",
        "import org.bukkit.*; public class Uses { public static Class<?> type = Location.class; }");
    write("Declares.java", "public class Declares {} class Location {}");
    write("Leaks.java", "public class Leaks { Hidden hidden; }");
    write("Hides.java", "public class Hides {} class Hidden {}");
    write("sub/Uses.java", "public class Uses { public static Class<?> type = null; }");
    write("Plain.java", "public class Plain {}");
    write("Broken.java", "public class Broken { int x = ; }");

    manager.loadAllScripts();

    assertEquals(
        java.util.Set.of("Uses.java", "Declares.java", "Hides.java", "sub/Uses.java", "Plain.java"),
        manager.getLoadedScripts().keySet());
    assertSame(
        org.bukkit.Location.class,
        manager.getScript("Uses").getScriptClass().getField("type").get(null));
  }

  @Test
  void anErrorInOneScriptDoesNotStopAGradualReload() throws Exception {
    write("A.java", "public class A { public void onEnable() { throw new AssertionError(); } }");
    write("B.java", "public class B { public void onDisable() { throw new AssertionError(); } }");
    write("C.java", "public class C {}");
    manager.loadAllScripts();
    AtomicReference<Boolean> done = new AtomicReference<>(false);

    manager.reloadAllGradually(() -> done.set(true));
    runServerTasks();

    assertTrue(done.get());
    assertNotNull(manager.getScript("B"));
    assertNotNull(manager.getScript("C"));
  }

  /** Holds every button like the server does, for up to 12 hours. */
  private static final List<DialogActionCallback> SERVER_BUTTONS = new ArrayList<>();

  @Test
  void unusedDialogButtonsDoNotKeepAnUnloadedScript() throws Exception {
    SERVER_BUTTONS.clear();
    File script =
        write(
            "Buttons.java",
            """
            import dev.mukulx.javaskript.api.dialog.DialogActions;
            import java.lang.ref.WeakReference;
            import java.time.Duration;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Consumer;
            import org.bukkit.entity.Player;

            public class Buttons {
              public static int pressed;
              // One object for each button, which only its function holds on to
              public static List<WeakReference<Object>> held = new ArrayList<>();
              public void onEnable() {
                DialogActions.custom((view, who) -> press(null));
                Object a = hold();
                DialogActions.custom((view, who) -> press(a));
                Object b = hold();
                DialogActions.custom((view, who) -> press(b), 5);
                Object c = hold();
                DialogActions.custom((view, who) -> press(c), 5, Duration.ofHours(1));
                Object d = hold();
                DialogActions.playerCallback((view, player) -> press(d));
                Object e = hold();
                Consumer<Player> press = player -> press(e);
                DialogActions.playerAction(press);
                DialogActions.playerAction(press.andThen(press));
              }
              private static Object hold() {
                Object object = new Object();
                held.add(new WeakReference<>(object));
                return object;
              }
              private static void press(Object object) { pressed++; }
            }
            """);
    try (MockedStatic<DialogAction> actions = mockStatic(DialogAction.class)) {
      actions
          .when(() -> DialogAction.customClick(any(DialogActionCallback.class), any()))
          .thenAnswer(
              call -> {
                SERVER_BUTTONS.add(call.getArgument(0));
                return null;
              });
      assertTrue(manager.loadScript(script));
      assertEquals(7, SERVER_BUTTONS.size());
      actions.clearInvocations(); // Mockito remembers the arguments
    }

    ScriptInstance instance = manager.getScript("Buttons");
    SERVER_BUTTONS.get(0).accept(null, null);
    assertEquals(1, field(instance, "pressed"), "a button in use must work");

    Class<?> scriptClass = instance.getScriptClass();
    assertTrue(manager.unloadScript("Buttons"));
    for (DialogActionCallback button : SERVER_BUTTONS) {
      button.accept(null, null);
    }
    assertEquals(1, scriptClass.getField("pressed").getInt(null), "the script is unloaded");
    for (Object one : (List<?>) scriptClass.getField("held").get(null)) {
      WeakReference<?> held = (WeakReference<?>) one;
      for (int i = 0; i < 100 && held.get() != null; i++) {
        System.gc();
        Thread.sleep(10);
      }
      assertNull(held.get(), "a button still holds on to its script");
    }
  }
}
