package dev.mukulx.javaskript.watcher;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptManager;
import dev.mukulx.javaskript.script.TestScriptManager;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Watches a real folder; the test thread plays the server thread. */
class FileWatcherTest {

  @TempDir Path temp;
  private final BlockingQueue<Runnable> serverTasks = new LinkedBlockingQueue<>();
  private ScriptManager manager;
  private FileWatcher watcher;

  @BeforeEach
  void setUp() {
    JavaSkriptPlugin plugin = mock(JavaSkriptPlugin.class, RETURNS_DEEP_STUBS);
    when(plugin.getDataFolder()).thenReturn(temp.resolve("plugin").toFile());
    when(plugin.getLogger()).thenReturn(Logger.getLogger("JavaSkriptTest"));
    when(plugin.getServer().getPluginManager().getPlugins()).thenReturn(new Plugin[0]);
    when(plugin.getName()).thenReturn("JavaSkript");
    when(plugin.isEnabled()).thenReturn(true);
    when(plugin.getConfig().getLong(anyString(), anyLong())).thenReturn(50L);
    when(plugin.getServer().getScheduler().runTask(any(Plugin.class), any(Runnable.class)))
        .thenAnswer(
            call -> {
              serverTasks.add(call.getArgument(1));
              return null;
            });
    manager = new TestScriptManager(plugin, serverTasks::add);
    when(plugin.getScriptManager()).thenReturn(manager);
    watcher = new FileWatcher(plugin, manager.getScriptsFolder());
  }

  @AfterEach
  void tearDown() {
    watcher.stop();
  }

  private File load(String name) throws Exception {
    File file = new File(manager.getScriptsFolder(), name);
    file.getParentFile().mkdirs();
    String type = file.getName().replace(".java", "");
    Files.writeString(file.toPath(), "public class " + type + " {}");
    assertTrue(manager.loadScript(file));
    return file;
  }

  private boolean runServerUntil(BooleanSupplier condition, long millis) throws Exception {
    long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
    while (!condition.getAsBoolean() && System.nanoTime() < end) {
      Runnable task = serverTasks.poll(20, TimeUnit.MILLISECONDS);
      if (task != null) {
        task.run();
      }
    }
    return condition.getAsBoolean();
  }

  @Test
  void movingAFolderAwayUnloadsItsScripts() throws Exception {
    File script = load("shops/deep/Shop.java");
    load("Other.java");
    watcher.start();

    Files.move(script.getParentFile().getParentFile().toPath(), temp.resolve("moved"));

    assertTrue(runServerUntil(() -> manager.getLoadedScripts().size() == 1, 10_000));
    assertNotNull(manager.getScript("Other"));
  }

  @Test
  void deletingADisabledCopyKeepsTheActiveScriptRunning() throws Exception {
    load("Shop.java");
    File copy = new File(manager.getScriptsFolder(), "-Shop.java");
    Files.writeString(copy.toPath(), "old");
    watcher.start();

    Files.delete(copy.toPath());

    runServerUntil(() -> false, 600);
    assertNotNull(manager.getScript("Shop"));
  }

  @Test
  void newAndDeletedScriptsAreNoticed() throws Exception {
    watcher.start();
    File file = new File(manager.getScriptsFolder(), "fresh/New.java");
    Files.createDirectories(file.getParentFile().toPath());
    Files.writeString(file.toPath(), "public class New {}");
    assertTrue(runServerUntil(() -> !manager.getLoadedScripts().isEmpty(), 10_000));

    Files.delete(file.toPath());
    assertTrue(runServerUntil(() -> manager.getLoadedScripts().isEmpty(), 10_000));
  }
}
