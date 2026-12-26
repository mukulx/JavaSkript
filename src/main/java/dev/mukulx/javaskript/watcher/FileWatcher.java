package dev.mukulx.javaskript.watcher;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptInstance;
import dev.mukulx.javaskript.script.ScriptManager;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public class FileWatcher implements Runnable {

  private final JavaSkriptPlugin plugin;
  private final File scriptsFolder;
  private WatchService watchService;
  private final Map<WatchKey, Path> watchKeys;
  private final Map<String, ScheduledFuture<?>> pendingReloads;
  private volatile boolean running = false;
  private Thread watchThread;
  private ScheduledExecutorService debounceExecutor;
  private volatile long reloadDelay;

  public FileWatcher(JavaSkriptPlugin plugin, File scriptsFolder) {
    this.plugin = plugin;
    this.scriptsFolder = scriptsFolder;
    this.watchKeys = new ConcurrentHashMap<>();
    this.pendingReloads = new ConcurrentHashMap<>();
    this.reloadDelay = plugin.getConfig().getLong("scripts.hot-reload.delay-ms", 500);
    this.debounceExecutor =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "JavaSkript-Debounce");
              t.setDaemon(true);
              return t;
            });
  }

  /** Start watching for file changes */
  public void start() {
    if (running) {
      return;
    }

    try {
      watchService = FileSystems.getDefault().newWatchService();

      // Register the scripts folder and all subdirectories recursively
      registerTree(scriptsFolder.toPath());

      running = true;
      watchThread = new Thread(this, "JavaSkript-FileWatcher");
      watchThread.setDaemon(true);
      watchThread.start();

    } catch (IOException e) {
      plugin.getLogger().log(Level.SEVERE, "Failed to start file watcher", e);
    }
  }

  private void registerTree(Path start) throws IOException {
    if (!Files.exists(start)) {
      return;
    }
    Files.walkFileTree(
        start,
        EnumSet.of(FileVisitOption.FOLLOW_LINKS),
        Integer.MAX_VALUE,
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult visitFileFailed(Path file, IOException error) {
            // An unreadable folder or a link loop must not stop the rest from being watched
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path dir, IOException error) {
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult preVisitDirectory(
              Path dir, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
            registerDir(dir);
            return FileVisitResult.CONTINUE;
          }
        });
  }

  private void registerDir(Path dir) throws IOException {
    WatchKey key =
        dir.register(
            watchService,
            StandardWatchEventKinds.ENTRY_CREATE,
            StandardWatchEventKinds.ENTRY_MODIFY,
            StandardWatchEventKinds.ENTRY_DELETE);
    watchKeys.put(key, dir);
  }

  public void stop() {
    running = false;

    for (ScheduledFuture<?> task : pendingReloads.values()) {
      if (task != null) {
        task.cancel(false);
      }
    }
    pendingReloads.clear();

    if (debounceExecutor != null && !debounceExecutor.isShutdown()) {
      debounceExecutor.shutdown();
      try {
        debounceExecutor.awaitTermination(1, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        debounceExecutor.shutdownNow();
      }
    }

    if (watchThread != null && watchThread.isAlive()) {
      watchThread.interrupt();
    }

    if (watchService != null) {
      try {
        watchService.close();
      } catch (IOException e) {
        plugin.getLogger().log(Level.WARNING, "Error closing file watcher", e);
      }
    }

    plugin.getLogger().info("File watcher stopped");
  }

  @Override
  public void run() {
    while (running) {
      try {
        WatchKey key = watchService.take();
        Path dir = watchKeys.get(key);

        if (dir == null) {
          continue;
        }

        for (WatchEvent<?> event : key.pollEvents()) {
          WatchEvent.Kind<?> kind = event.kind();

          if (kind == StandardWatchEventKinds.OVERFLOW) {
            // The system dropped events, for example during a large copy. Look at everything again.
            registerTree(dir);
            scheduleExistingScripts(dir);
            scheduleLoadedScripts(dir);
            continue;
          }

          @SuppressWarnings("unchecked")
          WatchEvent<Path> ev = (WatchEvent<Path>) event;
          Path filename = ev.context();
          Path fullPath = dir.resolve(filename);

          // If a new subdirectory is created, register it for watching
          if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(fullPath)) {
            try {
              registerTree(fullPath);
              plugin.debug("Registered new subfolder in watcher: " + fullPath);
              // Files copied, moved or extracted in with the folder never raise their own events
              scheduleExistingScripts(fullPath);
            } catch (IOException e) {
              plugin.getLogger().warning("Failed to watch new folder: " + fullPath);
            }
            continue;
          }

          // Only process .java files
          String fileNameStr = filename.toString();
          if (!fileNameStr.endsWith(".java")) {
            // A folder that was renamed or removed leaves watch keys pointing at its old path
            if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
              forgetDirectory(fullPath);
              // Moving a folder away raises no events for the scripts inside it
              scheduleLoadedScripts(fullPath);
            }
            continue;
          }

          scheduleReload(kind, fullPath.toFile());
        }

        boolean valid = key.reset();
        if (!valid) {
          watchKeys.remove(key);
          if (watchKeys.isEmpty()) {
            break;
          }
        }

      } catch (ClosedWatchServiceException e) {
        // Watch service was closed, exit gracefully
        break;
      } catch (InterruptedException e) {
        // Thread was interrupted, exit gracefully
        break;
      } catch (Exception e) {
        if (running) {
          plugin.getLogger().log(Level.SEVERE, "Error in file watcher", e);
        }
      }
    }
  }

  /**
   * Drop watch keys registered under a path that no longer exists. Their events would resolve
   * against the old path, so edits inside a renamed folder looked like deleted scripts. If the
   * folder reappears under a new name, its create event registers it again.
   */
  private void forgetDirectory(Path dir) {
    watchKeys
        .entrySet()
        .removeIf(
            entry -> {
              if (entry.getValue().startsWith(dir)) {
                entry.getKey().cancel();
                return true;
              }
              return false;
            });
  }

  private void scheduleExistingScripts(Path dir) {
    for (File file : plugin.getScriptManager().findScripts(dir.toFile())) {
      scheduleReload(StandardWatchEventKinds.ENTRY_CREATE, file);
    }
  }

  /** Check the running scripts that were loaded from below this folder; it may be gone. */
  private void scheduleLoadedScripts(Path dir) {
    for (ScriptInstance script : plugin.getScriptManager().getLoadedScripts().values()) {
      File file = script.getScriptFile();
      if (file.toPath().startsWith(dir) && !file.exists()) {
        scheduleReload(StandardWatchEventKinds.ENTRY_DELETE, file);
      }
    }
  }

  private void scheduleReload(WatchEvent.Kind<?> kind, File file) {
    // Use the script key (relative path) for deduplicating events.
    String scriptKey = plugin.getScriptManager().getScriptKey(file);

    // Cancel any previous pending task for this script so burst OS events
    // (such as ENTRY_CREATE immediately followed by ENTRY_MODIFY, or multi-part writes)
    // collapse cleanly into a single reload once changes settle.
    pendingReloads.compute(
        scriptKey,
        (key, previous) -> {
          if (previous != null) {
            previous.cancel(false);
          }
          return debounceExecutor.schedule(
              () -> {
                pendingReloads.remove(key);
                handleFileEvent(file, key);
              },
              Math.max(0, reloadDelay),
              TimeUnit.MILLISECONDS);
        });
  }

  private void handleFileEvent(File file, String scriptKey) {
    // WatchService and the debounce executor are not server threads. Script lifecycle operations
    // register Bukkit state, so always hand them back to the appropriate server scheduler.
    Runnable operation = () -> handleFileEventOnServerThread(file, scriptKey);
    if (dev.mukulx.javaskript.util.ServerUtil.isFolia()) {
      plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> operation.run());
    } else {
      plugin.getServer().getScheduler().runTask(plugin, operation);
    }
  }

  private void handleFileEventOnServerThread(File file, String scriptKey) {
    try {
      if (!file.exists()) {
        plugin.getScriptManager().getAlerts().forget(scriptKey);
        ScriptInstance running = plugin.getScriptManager().getScript(scriptKey);
        if (running == null || running.getScriptFile().exists()) {
          // Nothing was running from it, e.g. "-Shop.java" was deleted next to an active
          // "Shop.java"
          return;
        }
        plugin.getLogger().info("Script deleted: " + scriptKey);
        plugin.getScriptManager().unloadScript(scriptKey);
      } else if (plugin.getScriptManager().getScript(scriptKey) != null) {
        if (plugin.getScriptManager().isLoadedAndUnchanged(file)) {
          plugin.debug("Script already loaded and unchanged, skipping: " + scriptKey);
          return;
        }
        plugin.getLogger().info("Script modified: " + scriptKey);
        reloadInBackground(file);
      } else {
        plugin.getLogger().info("New script detected: " + scriptKey);
        reloadInBackground(file);
      }
    } catch (Exception e) {
      plugin.getLogger().log(Level.SEVERE, "Error handling file event for: " + scriptKey, e);
    }
  }

  /**
   * Compile off the server thread so saving a big script never stalls the tick. Compile errors are
   * already logged with line numbers, and a running version is only replaced once the edit
   * compiles.
   */
  private void reloadInBackground(File file) {
    ScriptManager scripts = plugin.getScriptManager();
    String scriptKey = scripts.getScriptKey(file);
    scripts.loadScriptAsync(file, result -> scripts.getAlerts().hotReloaded(scriptKey, result));
  }

  public boolean isRunning() {
    return running;
  }

  /** Refresh the debounce delay from config.yml without restarting the watcher thread. */
  public void refreshSettings() {
    this.reloadDelay = plugin.getConfig().getLong("scripts.hot-reload.delay-ms", 500);
    plugin.debug("File watcher settings refreshed (reload-delay=" + reloadDelay + "ms)");
  }
}
