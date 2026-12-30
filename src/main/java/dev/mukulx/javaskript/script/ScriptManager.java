package dev.mukulx.javaskript.script;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.compiler.CompilationCache;
import dev.mukulx.javaskript.script.compiler.CompileResult;
import dev.mukulx.javaskript.script.compiler.ScriptCompiler;
import dev.mukulx.javaskript.script.compiler.SourceScanner;
import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ScriptManager {

  private static final Pattern DEPENDENCY_ANNOTATION_PATTERN =
      Pattern.compile("@ScriptDependenc(?:y|ies)\\s*\\(([^)]+)\\)");
  // Only a real marker counts: an annotation (optionally after other annotations) or a comment
  // that starts its line. A mention of "@Disabled" inside prose or a string must not skip a script.
  private static final Pattern DISABLED_MARKER_PATTERN =
      Pattern.compile("(?m)^\\s*(?:(?:@\\w+(?:\\([^)]*\\))?\\s+)*@Disabled\\b)");
  private static final Pattern DISABLED_COMMENT_PATTERN =
      Pattern.compile("(?://\\s*|/\\*\\s*)@disabled\\b");
  private static final Pattern DEPENDENCY_QUOTE_PATTERN = Pattern.compile("\"([^\"]+)\"");
  private static final Pattern DEPENDENCY_COMMENT_PATTERN =
      Pattern.compile("//\\s*@dependency\\s+([^\\s]+)");

  private static final int LARGEST_GROUP = 50;

  private static final com.google.gson.Gson GSON = new com.google.gson.Gson();

  private final JavaSkriptPlugin plugin;
  private final File scriptsFolder;
  private final Map<String, ScriptInstance> loadedScripts;
  private final Set<String> disabledScripts;
  private final ScriptCompiler compiler;
  private final ScriptAlerts alerts;
  private final File disabledFile;
  // Dependencies resolved off-thread, handed to the follow-up load of the same script
  private final Map<String, ResolvedDependencies> pendingDependencies;
  private final CompilationCache compilationCache;
  // Bytecode compiled ahead of a batch load, by fingerprint; dropped when the batch is done
  private final Map<String, Map<String, byte[]>> precompiled = new ConcurrentHashMap<>();
  // Bumped on every load and unload so an async load can tell its result is outdated
  private final Map<String, AtomicInteger> loadGenerations = new ConcurrentHashMap<>();
  // What each running script was started from, to bring it back if a reload fails to enable
  private final Map<String, ActiveVersion> activeVersions = new ConcurrentHashMap<>();
  private final ExecutorService compileExecutor;
  private final Consumer<Runnable> serverThread;
  private final Consumer<Runnable> nextTick;
  // What compiling ahead learned about each file, so loading it does not repeat the work
  private final Map<File, Ahead> ahead = new ConcurrentHashMap<>();
  // How long one tick may spend on a batch; the rest of the 50 ms belongs to the server
  long batchNanosPerTick = 20_000_000L;
  private volatile Batch batch; // changed only while this is locked
  // Above 0 while scripts that should be running may not be, as they are being replaced
  private final AtomicInteger replacing = new AtomicInteger();
  private volatile boolean starting;

  private record Ahead(
      long lastModified, long length, String source, String base, String fingerprint) {
    boolean isCurrent(File file) {
      return file.lastModified() == lastModified && file.length() == length;
    }
  }

  /** Scripts that are being replaced a few per tick. */
  private static final class Batch {
    final Deque<String> unload = new ArrayDeque<>();
    final Deque<File> load = new ArrayDeque<>();
    final boolean replacesAll;
    final Runnable done;

    Batch(boolean replacesAll, Runnable done) {
      this.replacesAll = replacesAll;
      this.done = done;
    }
  }

  private record ResolvedDependencies(List<String> coordinates, List<File> files) {}

  public ScriptManager(JavaSkriptPlugin plugin) {
    this(
        plugin,
        task -> dev.mukulx.javaskript.util.ServerUtil.runSync(plugin, task),
        task -> dev.mukulx.javaskript.util.ServerUtil.runLaterSync(plugin, task, 1L));
  }

  /**
   * @param serverThread runs a task on the server thread; replaced by tests
   * @param nextTick runs a task on the server thread, but not in this tick anymore
   */
  ScriptManager(
      JavaSkriptPlugin plugin, Consumer<Runnable> serverThread, Consumer<Runnable> nextTick) {
    this.plugin = plugin;
    this.serverThread = serverThread;
    this.nextTick = nextTick;
    // One thread: compiles never overlap, and queued edits are compiled in the order they arrived
    this.compileExecutor =
        Executors.newSingleThreadExecutor(
            task -> {
              Thread thread = new Thread(task, "JavaSkript-Compiler");
              thread.setDaemon(true);
              return thread;
            });
    this.scriptsFolder = new File(plugin.getDataFolder(), "scripts");
    this.loadedScripts = new ConcurrentHashMap<>();
    this.disabledScripts = ConcurrentHashMap.newKeySet();
    this.compiler = new ScriptCompiler(plugin);
    this.alerts = new ScriptAlerts(plugin);
    this.disabledFile = new File(plugin.getDataFolder(), "disabled-scripts.json");
    this.pendingDependencies = new ConcurrentHashMap<>();
    this.compilationCache = new CompilationCache(plugin);

    if (!scriptsFolder.exists()) {
      scriptsFolder.mkdirs();
      createExampleScripts();
    }

    loadDisabledScripts();
    migrateLegacyDisabledScripts();
  }

  // ==========================================
  // Path Utilities
  // ==========================================

  /**
   * Get the relative path of a script file from the scripts folder. Uses forward slashes for
   * consistency across platforms.
   */
  public String getRelativePath(File scriptFile) {
    Path base = scriptsFolder.toPath().normalize();
    Path target = scriptFile.toPath().normalize();
    String relative = base.relativize(target).toString();
    return relative.replace('\\', '/');
  }

  /**
   * Get the script key used for tracking. For dash-disabled files or folders, the key is the path
   * without leading dashes on folder/file names (e.g., "-examples/-Example.java" ->
   * "examples/Example.java").
   */
  public String getScriptKey(File scriptFile) {
    String relative = getRelativePath(scriptFile);
    String[] parts = relative.split("/");
    for (int i = 0; i < parts.length; i++) {
      while (parts[i].startsWith("-")) {
        parts[i] = parts[i].substring(1);
      }
    }
    return String.join("/", parts);
  }

  /**
   * Check if a script file is dash-disabled. Returns true if the file name starts with '-', or if
   * any parent directory up to the scripts folder starts with '-', or if it ends with '.disabled'.
   */
  public boolean isDashDisabled(File scriptFile) {
    if (scriptFile == null) return false;
    Path base = scriptsFolder.toPath().normalize();
    Path current = scriptFile.toPath().normalize();
    while (current != null && current.startsWith(base) && !current.equals(base)) {
      String name = current.getFileName().toString();
      if (name.startsWith("-") || name.endsWith(".disabled")) {
        return true;
      }
      current = current.getParent();
    }
    return false;
  }

  /** Reject keys that could point outside the scripts folder. */
  private boolean isSafeKey(String key) {
    if (key == null || key.isEmpty() || key.indexOf('\0') >= 0) {
      return false;
    }
    String normalized = key.replace('\\', '/');
    if (normalized.startsWith("/")
        || normalized.matches("^[A-Za-z]:.*")
        || new File(normalized).isAbsolute()) {
      return false;
    }
    for (String part : normalized.split("/")) {
      if (part.equals("..")) {
        return false;
      }
    }
    return true;
  }

  /**
   * Resolve a script key (relative path or simple name) to a File. Checks exact path, dash-prefixed
   * variants, and recursively searches subfolders.
   */
  public File resolveScriptFile(String scriptKey) {
    if (!isSafeKey(scriptKey)) {
      // Nothing outside scripts/ may be resolved; callers treat a missing file as "not found"
      return new File(scriptsFolder, "invalid-script-key");
    }
    if (!scriptKey.endsWith(".java")) {
      scriptKey += ".java";
    }
    scriptKey = scriptKey.replace('\\', '/');

    // 1. Direct match
    File normal = new File(scriptsFolder, scriptKey);
    if (normal.exists()) {
      return normal;
    }

    // 2. Direct dash-prefixed filename match
    int lastSlash = scriptKey.lastIndexOf('/');
    String dashName =
        (lastSlash >= 0)
            ? scriptKey.substring(0, lastSlash + 1) + "-" + scriptKey.substring(lastSlash + 1)
            : "-" + scriptKey;
    File dashed = new File(scriptsFolder, dashName);
    if (dashed.exists()) {
      return dashed;
    }

    // 3. Dash-prefixed directory match (e.g. -examples/Script.java)
    String dashedDir = "-" + scriptKey;
    File dashedDirFile = new File(scriptsFolder, dashedDir);
    if (dashedDirFile.exists()) {
      return dashedDirFile;
    }

    // 4. Recursive search: match by filename or script key suffix
    String simpleName = (lastSlash >= 0) ? scriptKey.substring(lastSlash + 1) : scriptKey;
    final String targetKey = scriptKey;
    final String targetName = simpleName;
    for (File file : ScriptFiles.scripts(scriptsFolder)) {
      String fileName = file.getName();
      if (fileName.equalsIgnoreCase(targetName)
          || fileName.equalsIgnoreCase("-" + targetName)
          || getRelativePath(file).equalsIgnoreCase(targetKey)
          || getScriptKey(file).equalsIgnoreCase(targetKey)) {
        return file;
      }
    }

    return normal;
  }

  /** Every script file below a folder, enabled or not. */
  public List<File> findScripts(File directory) {
    return ScriptFiles.scripts(directory);
  }

  /**
   * The key of the script a user means by a possibly shortened name, so "Shop" finds
   * "economy/Shop.java". Loaded scripts match by exact key first; an unknown name is returned
   * normalized.
   */
  public String resolveScriptKey(String name) {
    String key = normalizeKey(name);
    if (loadedScripts.containsKey(key)) {
      return key;
    }
    File file = resolveScriptFile(key);
    return file.exists() ? getScriptKey(file) : key;
  }

  /** Check if a path refers to a directory inside the scripts folder. */
  public boolean isDirectory(String path) {
    File dir = resolveDirectory(path);
    return dir != null && dir.isDirectory();
  }

  /** Resolve a directory name or path (supporting dash prefixes). */
  public File resolveDirectory(String path) {
    if (path == null || path.isEmpty() || !isSafeKey(path)) return null;
    path = path.replace('\\', '/');
    if (path.endsWith("/")) {
      path = path.substring(0, path.length() - 1);
    }

    File normal = new File(scriptsFolder, path);
    if (normal.exists() && normal.isDirectory()) return normal;

    // Check with leading dash on the folder (e.g. -examples)
    int lastSlash = path.lastIndexOf('/');
    String dashPath =
        (lastSlash >= 0)
            ? path.substring(0, lastSlash + 1) + "-" + path.substring(lastSlash + 1)
            : "-" + path;
    File dashed = new File(scriptsFolder, dashPath);
    if (dashed.exists() && dashed.isDirectory()) return dashed;

    return null;
  }

  /** Load all scripts in a directory recursively. */
  public int loadDirectory(File dir) {
    if (dir == null || !dir.isDirectory()) return 0;
    List<File> files = orderForLoading(ScriptFiles.scripts(dir));
    precompile(files);
    int count = 0;
    for (File file : files) {
      if (!isDashDisabled(file)
          && !disabledScripts.contains(getScriptKey(file))
          && loadScript(file)) {
        count++;
      }
    }
    forgetAhead();
    return count;
  }

  /** Unload all loaded scripts in a directory. */
  public int unloadDirectory(String dirKey) {
    dirKey = dirKey.replace('\\', '/');
    while (dirKey.startsWith("/")) dirKey = dirKey.substring(1);
    while (dirKey.endsWith("/")) dirKey = dirKey.substring(0, dirKey.length() - 1);
    String[] parts = dirKey.split("/");
    for (int i = 0; i < parts.length; i++) {
      while (parts[i].startsWith("-")) {
        parts[i] = parts[i].substring(1);
      }
    }
    dirKey = String.join("/", parts);

    String prefix = dirKey.isEmpty() ? "" : dirKey + "/";
    List<String> toUnload = new ArrayList<>();
    for (String key : loadedScripts.keySet()) {
      if (key.startsWith(prefix) || key.equals(dirKey)) {
        toUnload.add(key);
      }
    }

    for (String key : toUnload) {
      unloadScript(key);
    }
    return toUnload.size();
  }

  /** Reload all scripts in a directory. */
  public int reloadDirectory(File dir) {
    String dirKey = getRelativePath(dir);
    unloadDirectory(dirKey);
    return loadDirectory(dir);
  }

  /** Disable an entire directory by renaming it with a leading dash. */
  public boolean disableDirectory(File dir) {
    if (dir == null || !dir.isDirectory()) return false;
    String name = dir.getName();
    if (name.startsWith("-")) return false; // Already disabled

    // Renamed first: if that fails, the scripts keep running instead of being half disabled
    String dirKey = getRelativePath(dir);
    if (!rename(dir, new File(dir.getParentFile(), "-" + name))) {
      return false;
    }
    unloadDirectory(dirKey);
    return true;
  }

  /** Enable an entire directory by un-dashing it (if dashed) and enabling all scripts inside. */
  public int enableDirectory(File dir) {
    if (dir == null || !dir.isDirectory()) return -1;
    File targetDir = dir;
    String name = dir.getName();
    if (name.startsWith("-")) {
      File newDir = new File(dir.getParentFile(), name.substring(1));
      if (!rename(dir, newDir)) {
        return -1;
      }
      targetDir = newDir;
    }

    final File finalTargetDir = targetDir;
    enableFilesIn(finalTargetDir);

    // Remove any script keys in targetDir from disabledScripts
    String dirKey = getScriptKey(finalTargetDir);
    String prefix = dirKey.isEmpty() ? "" : dirKey + "/";
    boolean changed = disabledScripts.removeIf(key -> key.startsWith(prefix) || key.equals(dirKey));
    if (changed) {
      saveDisabledScripts();
    }

    return loadDirectory(finalTargetDir);
  }

  /** Remove the leading dash of every script and folder below the given folder. */
  private void enableFilesIn(File directory) {
    // Scripts first, then folders from the deepest up, so no path changes before it is used
    List<File> entries = new ArrayList<>(ScriptFiles.scripts(directory));
    List<File> folders = ScriptFiles.directories(directory);
    folders.sort(
        Comparator.comparingInt((File folder) -> folder.toPath().getNameCount()).reversed());
    entries.addAll(folders);
    for (File entry : entries) {
      String name = entry.getName();
      String enabledName = name.replaceFirst("^-+", "");
      if (!enabledName.equals(name) && !enabledName.isEmpty()) {
        rename(entry, new File(entry.getParentFile(), enabledName));
      }
    }
  }

  /** Rename without ever replacing another file; a failure is logged and reported as false. */
  private boolean rename(File from, File to) {
    try {
      ScriptFiles.rename(from, to);
      return true;
    } catch (java.nio.file.FileAlreadyExistsException e) {
      plugin
          .getLogger()
          .warning(
              "Not renaming "
                  + getRelativePath(from)
                  + ": "
                  + getRelativePath(to)
                  + " already exists. Delete or rename one of them.");
    } catch (IOException e) {
      plugin
          .getLogger()
          .warning("Renaming " + getRelativePath(from) + " to " + to.getName() + " failed: " + e);
    }
    return false;
  }

  /**
   * Enable all scripts across all directories: un-dashes all files and folders, clears
   * disabled-scripts.json, and loads all scripts.
   */
  public int enableAllScripts() {
    if (!scriptsFolder.exists() || !scriptsFolder.isDirectory()) {
      return 0;
    }

    enableFilesIn(scriptsFolder);

    disabledScripts.clear();
    saveDisabledScripts();

    loadAllScripts();
    return loadedScripts.size();
  }

  /**
   * Disable all scripts: renames all non-dashed .java files to have a '-' prefix, and unloads all
   * scripts.
   */
  public int disableAllScripts() {
    if (!scriptsFolder.exists() || !scriptsFolder.isDirectory()) {
      return 0;
    }

    int disabledCount = 0;
    for (File file : ScriptFiles.scripts(scriptsFolder)) {
      if (!file.getName().startsWith("-")
          && rename(file, new File(file.getParentFile(), "-" + file.getName()))) {
        disabledCount++;
      }
    }

    int unloaded = loadedScripts.size();
    unloadAllScripts();
    return Math.max(disabledCount, unloaded);
  }

  // ==========================================
  // Loading
  // ==========================================

  /**
   * Whether scripts are being loaded or replaced, so that some may be missing for a moment. May be
   * called from any thread.
   */
  public boolean isLoadingAll() {
    return batch != null || starting || replacing.get() > 0;
  }

  /** Scripts will be loaded soon with {@link #loadAllScripts}, when the server starts. */
  public void expectScripts() {
    starting = true;
  }

  public void loadAllScripts() {
    replacing.incrementAndGet();
    try {
      loadAllScriptsNow();
    } finally {
      starting = false;
      replacing.decrementAndGet();
    }
  }

  private void loadAllScriptsNow() {
    cancelBatch(); // this loads everything the batch had left
    if (!scriptsFolder.exists() || !scriptsFolder.isDirectory()) {
      plugin.getLogger().warning("Scripts folder does not exist!");
      return;
    }

    List<File> files = orderForLoading(ScriptFiles.scripts(scriptsFolder));
    precompile(files);
    for (File file : files) {
      loadScript(file);
    }
    finishLoadingAll(files);
  }

  private void finishLoadingAll(List<File> files) {
    forgetAhead();
    compilationCache.retainOnly(files.stream().map(this::getScriptKey).toList());
  }

  private void forgetAhead() {
    precompiled.clear();
    ahead.clear();
  }

  /**
   * Unload every script and load all of them again, a few per tick, so that the server keeps
   * ticking meanwhile. Call on the server thread, best from {@link #whenCompiled}.
   *
   * @param done runs on the server thread when the last script was loaded
   */
  public void reloadAllGradually(Runnable done) {
    startBatch(true, done);
  }

  /** Like {@link #loadAllScripts}, but only a few scripts per tick. */
  public void loadAllGradually(Runnable done) {
    startBatch(false, done);
  }

  private synchronized void startBatch(boolean replacesAll, Runnable done) {
    cancelBatch(); // both cover every script, so the new one includes what was left
    List<File> files = orderForLoading(ScriptFiles.scripts(scriptsFolder));
    precompile(files);
    Batch started =
        new Batch(
            replacesAll,
            () -> {
              finishLoadingAll(files);
              done.run();
            });
    if (replacesAll) {
      started.unload.addAll(loadedScripts.keySet());
      pendingDependencies.clear();
    }
    started.load.addAll(files);
    batch = started;
    plugin.getCommandRegistry().holdSync();
    continueBatch(started);
  }

  private void continueBatch(Batch current) {
    synchronized (this) {
      if (batch != current) {
        return;
      }
      long end = System.nanoTime() + batchNanosPerTick;
      do {
        try {
          if (!current.unload.isEmpty()) {
            unloadScript(current.unload.poll(), false);
          } else if (!current.load.isEmpty()) {
            File file = current.load.poll();
            // Gone, or already started again by the file watcher or a command
            if (file.exists() && !(current.replacesAll && isLoadedAndUnchanged(file))) {
              loadScript(file);
            }
          }
        } catch (Throwable t) {
          // One bad script must not leave the others unloaded
          plugin.getLogger().log(Level.SEVERE, "Error while reloading scripts", t);
        }
        if (batch != current) {
          return; // a script started another batch
        }
      } while (!(current.unload.isEmpty() && current.load.isEmpty()) && System.nanoTime() < end);
      if (!(current.unload.isEmpty() && current.load.isEmpty())) {
        nextTick.accept(() -> continueBatch(current));
        return;
      }
      cancelBatch();
    }
    current.done.run();
  }

  private synchronized void cancelBatch() {
    if (batch != null) {
      batch = null;
      plugin.getCommandRegistry().releaseSync();
    }
  }

  /**
   * Compile every script in a folder in the background, so that loading it afterwards only has to
   * start the scripts. Call on the server thread.
   */
  public CompletableFuture<Void> compileAhead(File directory) {
    compiler.warmUp();
    return CompletableFuture.runAsync(
        () -> precompile(ScriptFiles.scripts(directory)), compileExecutor);
  }

  /**
   * Compile a folder in the background, then run an action on the server thread. The action also
   * runs if compiling ahead failed; the scripts are then compiled as they load.
   */
  public void whenCompiled(File directory, Runnable action) {
    compileAhead(directory)
        .exceptionally(
            t -> {
              plugin.debug("Compiling ahead failed: " + t);
              return null;
            })
        .thenRun(() -> serverThread.accept(action))
        .exceptionally(
            t -> {
              // The plugin was disabled while compiling
              plugin.debug("Dropped a batch load: " + t);
              return null;
            });
  }

  /**
   * Compile the scripts of a batch load that are not cached yet, several at a time. This only
   * prepares bytecode: each script is still loaded one by one in order, and one whose source an
   * event handler rewrites, or which fails here, is compiled again by its own load.
   */
  private void precompile(List<File> files) {
    List<Job> jobs = new ArrayList<>();
    for (File file : files) {
      String key = getScriptKey(file);
      Ahead known = ahead.get(file);
      if (isDashDisabled(file) || disabledScripts.contains(key)) {
        continue;
      }
      try {
        // Stamp first: a save in between then looks different from what was read
        long lastModified = file.lastModified();
        long length = file.length();
        String source = Files.readString(file.toPath());
        if (known != null
            && known.isCurrent(file)
            && known.source().equals(source)
            && known.base().equals(compiler.baseFingerprint())) {
          continue;
        }
        if (markedDisabled(source)) {
          continue;
        }
        List<File> dependencies = cachedDependencies(extractDependencies(source));
        if (dependencies == null) {
          continue; // has to be downloaded first
        }
        String base = compiler.baseFingerprint();
        String fingerprint = compiler.fingerprint(key, source, dependencies);
        Map<String, byte[]> cached = cachedClasses(key, fingerprint);
        if (cached == null) {
          jobs.add(new Job(key, source, dependencies, fingerprint));
        } else {
          precompiled.put(fingerprint, cached);
        }
        ahead.put(file, new Ahead(lastModified, length, source, base, fingerprint));
      } catch (Exception e) {
        plugin.debug("Not compiling " + key + " ahead: " + e.getMessage());
      }
    }
    int threads = Math.min(Math.min(4, Runtime.getRuntime().availableProcessors()), jobs.size());
    if (threads < 1) {
      return;
    }

    ExecutorService pool =
        Executors.newFixedThreadPool(
            threads,
            task -> {
              Thread thread = new Thread(task, "JavaSkript-BatchCompiler");
              thread.setDaemon(true);
              return thread;
            });
    try {
      List<Callable<List<Job>>> groups = new ArrayList<>();
      for (List<Job> group : groupsToCompileTogether(jobs, threads)) {
        groups.add(() -> compileTogether(group));
      }
      List<Callable<List<Job>>> single = new ArrayList<>();
      for (Job job : await(pool.invokeAll(groups))) {
        single.add(
            () -> {
              CompileResult result =
                  compiler.compileQuietly(job.key(), job.source(), job.dependencies());
              if (result.success()) {
                keep(job, result.classes());
              }
              return List.of();
            });
      }
      await(pool.invokeAll(single));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      pool.shutdownNow();
    }
  }

  /** A script that has to be compiled for a batch load. */
  private record Job(String key, String source, List<File> dependencies, String fingerprint) {}

  private void keep(Job job, Map<String, byte[]> classes) {
    precompiled.put(job.fingerprint(), classes);
    compilationCache.put(job.key(), job.fingerprint(), classes);
  }

  private List<Job> await(List<java.util.concurrent.Future<List<Job>>> results)
      throws InterruptedException {
    List<Job> left = new ArrayList<>();
    for (java.util.concurrent.Future<List<Job>> result : results) {
      try {
        left.addAll(result.get());
      } catch (java.util.concurrent.ExecutionException e) {
        plugin.debug("Compiling ahead failed: " + e.getCause());
      }
    }
    return left;
  }

  /** Scripts with the same dependencies that do not mention each other; the rest go alone. */
  private static List<List<Job>> groupsToCompileTogether(List<Job> jobs, int threads) {
    Map<List<File>, Map<ScriptCompiler.Source, Job>> byDependencies = new LinkedHashMap<>();
    for (Job job : jobs) {
      byDependencies
          .computeIfAbsent(job.dependencies(), key -> new LinkedHashMap<>())
          .put(new ScriptCompiler.Source(job.key(), job.source()), job);
    }
    // One group per thread, but small enough that a broken script does not hold up too many others
    int size = Math.max(1, Math.min(LARGEST_GROUP, Math.ceilDiv(jobs.size(), threads)));
    List<List<Job>> groups = new ArrayList<>();
    for (Map<ScriptCompiler.Source, Job> candidates : byDependencies.values()) {
      Set<ScriptCompiler.Source> together = ScriptCompiler.independent(candidates.keySet());
      List<Job> group = new ArrayList<>();
      for (Map.Entry<ScriptCompiler.Source, Job> candidate : candidates.entrySet()) {
        if (!together.contains(candidate.getKey())) {
          groups.add(List.of(candidate.getValue()));
          continue;
        }
        group.add(candidate.getValue());
        if (group.size() == size) {
          groups.add(group);
          group = new ArrayList<>();
        }
      }
      if (!group.isEmpty()) {
        groups.add(group);
      }
    }
    return groups;
  }

  /** Compile a group at once and return the scripts that still have to be compiled alone. */
  private List<Job> compileTogether(List<Job> group) {
    if (group.size() == 1) {
      return group;
    }
    Map<String, Map<String, byte[]>> compiled =
        compiler.compileTogether(
            group.stream().map(job -> new ScriptCompiler.Source(job.key(), job.source())).toList(),
            group.get(0).dependencies());
    if (compiled == null) {
      return group;
    }
    group.forEach(job -> keep(job, compiled.get(job.key())));
    return List.of();
  }

  /** Bytecode for this exact fingerprint from the running version, this batch or the disk. */
  private Map<String, byte[]> cachedClasses(String scriptKey, String fingerprint) {
    ActiveVersion active = activeVersions.get(scriptKey);
    if (active != null && active.fingerprint().equals(fingerprint)) {
      return active.classes();
    }
    Map<String, byte[]> ahead = precompiled.get(fingerprint);
    return ahead != null ? ahead : compilationCache.get(scriptKey, fingerprint);
  }

  /**
   * Order a batch of script files so every script comes after the ones it names in {@link
   * LoadAfter}. Disabled scripts are not part of the ordering; they stay at the end so loadScript
   * still unloads any of them that are running.
   */
  private List<File> orderForLoading(List<File> files) {
    List<ScriptLoadOrder.Entry> entries = new ArrayList<>();
    List<File> disabled = new ArrayList<>();
    for (File file : files) {
      String key = getScriptKey(file);
      if (isDashDisabled(file) || disabledScripts.contains(key)) {
        disabled.add(file);
        continue;
      }
      List<String> after = Collections.emptyList();
      try {
        after = ScriptLoadOrder.parseLoadAfter(read(file));
      } catch (IOException e) {
        plugin.debug("Could not read " + key + " for load ordering: " + e.getMessage());
      }
      entries.add(new ScriptLoadOrder.Entry(file, key, after));
    }

    List<File> ordered = ScriptLoadOrder.sort(entries, plugin.getLogger()::warning);
    ordered.addAll(disabled);
    return ordered;
  }

  /** Read the actual source and reuse its prepared copy if the bytes are unchanged. */
  private String read(File file) throws IOException {
    String source = Files.readString(file.toPath());
    Ahead known = ahead.get(file);
    return known != null && known.source().equals(source) ? known.source() : source;
  }

  /** What the main-thread checks learned about a script before it is compiled. */
  private record Prepared(
      String key,
      File file,
      String source,
      String rawSource,
      long lastModified,
      List<String> dependencies) {}

  /** The inputs a running script was activated from. */
  private record ActiveVersion(
      Prepared prepared,
      String fingerprint,
      Map<String, byte[]> classes,
      List<File> dependencies) {}

  /** Bytecode ready to activate, or the compile errors. */
  private record Compiled(CompileResult result, String fingerprint) {
    static Compiled failure() {
      return new Compiled(CompileResult.failure(List.of()), "");
    }
  }

  /**
   * Load or reload a script on the calling (server) thread, blocking while it compiles. Returns
   * whether the script is now running. Use {@link #loadScriptAsync} where a compile should not
   * stall the tick.
   */
  public synchronized boolean loadScript(File scriptFile) {
    String scriptKey = scriptFile != null ? getScriptKey(scriptFile) : "unknown";
    try {
      Prepared prepared = prepare(scriptFile);
      if (prepared == null) {
        return false;
      }

      List<File> dependencyFiles = dependenciesForBlockingLoad(prepared);
      if (dependencyFiles == null) {
        // Resolving in the background; the follow-up pass finishes the load
        return false;
      }

      Compiled compiled = compile(prepared, dependencyFiles);
      if (!compiled.result().success()) {
        return false;
      }
      return activate(prepared, compiled, dependencyFiles);
    } catch (Exception | LinkageError | StackOverflowError e) {
      plugin.getLogger().log(Level.SEVERE, "Error loading script: " + scriptKey, e);
      return false;
    }
  }

  /**
   * Load or reload a script without blocking the server thread on compilation. Must be called on
   * the server thread: it runs the disabled checks and the pre-compile event there, compiles on a
   * background thread, then defines the classes and starts the script back on the server thread.
   * Dependency downloads happen on the background thread as well.
   *
   * <p>A running version of the script is only replaced once the new one has compiled, so a broken
   * edit leaves it untouched. If the script is loaded again, unloaded or disabled while this one is
   * compiling, this result is dropped and reported as {@link ScriptLoadResult.Status#SUPERSEDED}.
   *
   * @param callback receives the outcome on the server thread
   */
  public void loadScriptAsync(File scriptFile, Consumer<ScriptLoadResult> callback) {
    Prepared prepared;
    try {
      prepared = prepare(scriptFile);
    } catch (Exception e) {
      plugin.getLogger().log(Level.SEVERE, "Error loading script: " + scriptFile, e);
      callback.accept(ScriptLoadResult.failed(List.of()));
      return;
    }
    if (prepared == null) {
      callback.accept(ScriptLoadResult.skipped());
      return;
    }

    // Resolve the classpath here so the background thread never reads server state
    compiler.warmUp();
    int generation = currentGeneration(prepared.key());

    compileExecutor.execute(
        () -> {
          List<File> dependencyFiles = new ArrayList<>();
          Compiled compiled;
          try {
            if (!prepared.dependencies().isEmpty()) {
              dependencyFiles =
                  resolveDependenciesBlocking(prepared.dependencies(), prepared.key());
            }
            compiled = compile(prepared, dependencyFiles);
          } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Error compiling script: " + prepared.key(), t);
            compiled = Compiled.failure();
          }

          Compiled finalCompiled = compiled;
          List<File> finalDependencies = dependencyFiles;
          try {
            serverThread.accept(
                () ->
                    finishAsyncLoad(
                        prepared, generation, finalCompiled, finalDependencies, callback));
          } catch (Throwable t) {
            // The plugin was disabled while compiling; there is nothing left to load into
            plugin.debug("Dropped async load of " + prepared.key() + ": " + t.getMessage());
          }
        });
  }

  /** Server-thread half of an async load. */
  private void finishAsyncLoad(
      Prepared prepared,
      int generation,
      Compiled compiled,
      List<File> dependencyFiles,
      Consumer<ScriptLoadResult> callback) {
    ScriptLoadResult outcome;
    synchronized (this) {
      if (currentGeneration(prepared.key()) != generation) {
        plugin.debug("Dropping stale async load of " + prepared.key());
        outcome = ScriptLoadResult.superseded();
      } else if (!isStillLoadable(prepared)) {
        plugin.debug("Script was disabled or removed while compiling: " + prepared.key());
        outcome = ScriptLoadResult.skipped();
      } else if (!compiled.result().success()) {
        outcome = ScriptLoadResult.failed(compiled.result().errors());
      } else {
        try {
          outcome =
              activate(prepared, compiled, dependencyFiles)
                  ? ScriptLoadResult.loaded()
                  : ScriptLoadResult.failed(List.of());
        } catch (Exception | LinkageError | StackOverflowError e) {
          plugin.getLogger().log(Level.SEVERE, "Error loading script: " + prepared.key(), e);
          outcome = ScriptLoadResult.failed(List.of());
        }
      }
    }

    try {
      callback.accept(outcome);
    } catch (Throwable t) {
      plugin.getLogger().warning("Error in load callback for " + prepared.key() + ": " + t);
    }
  }

  private boolean isStillLoadable(Prepared prepared) {
    return prepared.file().exists()
        && !isDashDisabled(prepared.file())
        && !disabledScripts.contains(prepared.key());
  }

  private int currentGeneration(String scriptKey) {
    return loadGenerations.computeIfAbsent(scriptKey, k -> new AtomicInteger()).get();
  }

  /** Mark every in-flight async load of this script as outdated. */
  private void bumpGeneration(String scriptKey) {
    loadGenerations.computeIfAbsent(scriptKey, k -> new AtomicInteger()).incrementAndGet();
  }

  /**
   * Server-thread checks before a script is compiled: whether it is disabled, the pre-compile
   * event, the @Disabled marker and its dependency list. Returns null when there is nothing to
   * load.
   */
  private synchronized Prepared prepare(File scriptFile) throws IOException {
    if (scriptFile == null || !scriptFile.exists()) {
      plugin.getLogger().warning("Script file does not exist: " + scriptFile);
      return null;
    }

    String scriptKey = getScriptKey(scriptFile);

    // A dashed backup may share a key with a separate, still-active script. Only unload
    // when the running file itself was disabled or moved to the dashed path.
    if (isDashDisabled(scriptFile)) {
      plugin.debug("Script is dash-disabled, skipping: " + scriptKey);
      ScriptInstance running = loadedScripts.get(scriptKey);
      if (running == null) {
        alerts.forget(scriptKey);
      } else if (!running.getScriptFile().exists() || isDashDisabled(running.getScriptFile())) {
        alerts.forget(scriptKey);
        unloadScript(scriptKey);
      }
      return null;
    }

    alerts.forget(scriptKey);

    // Check if disabled via disabled-scripts.json
    if (disabledScripts.contains(scriptKey)) {
      plugin.debug("Script is disabled, skipping: " + scriptKey);
      if (loadedScripts.containsKey(scriptKey)) {
        unloadScript(scriptKey);
      }
      return null;
    }

    boolean isReload = loadedScripts.containsKey(scriptKey);
    bumpGeneration(scriptKey);

    plugin.debug("Loading script: " + scriptKey);

    // Time first: a save in between then looks newer than what was read and is picked up again
    long lastModified = scriptFile.lastModified();
    String rawSource = read(scriptFile);
    String scriptContent = rawSource;

    // Fire pre-compile event allowing external plugins/addons to preprocess or cancel
    dev.mukulx.javaskript.event.ScriptPreCompileEvent preCompileEvent =
        new dev.mukulx.javaskript.event.ScriptPreCompileEvent(scriptKey, scriptContent);
    try {
      org.bukkit.Bukkit.getPluginManager().callEvent(preCompileEvent);
    } catch (Throwable t) {
      plugin.getLogger().warning("Error in ScriptPreCompileEvent handler: " + t.getMessage());
    }
    if (preCompileEvent.isCancelled()) {
      plugin.debug("Script compilation cancelled by external plugin event: " + scriptKey);
      return null;
    }
    scriptContent = preCompileEvent.getSourceCode();

    // Early check for @Disabled annotation or // @disabled comment before compiling/resolving
    if (markedDisabled(scriptContent)) {
      plugin.debug("Script marked as disabled in file, skipping: " + scriptKey);
      if (isReload) {
        unloadScript(scriptKey);
      }
      return null;
    }

    return new Prepared(
        scriptKey,
        scriptFile,
        scriptContent,
        rawSource,
        lastModified,
        extractDependencies(scriptContent));
  }

  /**
   * Maven files for a script that is loading on the calling thread. Returns null when the
   * resolution was handed to a background thread because the caller is the game thread, which must
   * never wait on downloads; that thread loads the script again once the files are ready.
   */
  private List<File> dependenciesForBlockingLoad(Prepared prepared) {
    List<String> dependencies = prepared.dependencies();
    if (dependencies.isEmpty()) {
      return new ArrayList<>();
    }

    // A background resolve for this exact dependency set already finished; use its result
    ResolvedDependencies handoff = pendingDependencies.remove(prepared.key());
    if (handoff != null && handoff.coordinates().equals(dependencies)) {
      return handoff.files();
    }

    // Everything is on disk after the first start, so scripts load in order without waiting
    List<File> cached = cachedDependencies(dependencies);
    if (cached != null) {
      return cached;
    }

    boolean onGameThread = false;
    try {
      onGameThread = org.bukkit.Bukkit.isPrimaryThread();
    } catch (Throwable ignored) {
      onGameThread = false;
    }
    if (onGameThread) {
      final String queuedKey = prepared.key();
      final File queuedFile = prepared.file();
      plugin
          .getLogger()
          .info(
              "Resolving "
                  + dependencies.size()
                  + " dependencies for "
                  + queuedKey
                  + " in the background");
      CompletableFuture.supplyAsync(() -> resolveDependenciesBlocking(dependencies, queuedKey))
          .thenAccept(
              resolved -> {
                pendingDependencies.put(
                    queuedKey, new ResolvedDependencies(dependencies, resolved));
                dev.mukulx.javaskript.util.ServerUtil.runSync(
                    plugin,
                    () -> {
                      try {
                        loadScript(queuedFile);
                      } catch (Throwable t) {
                        plugin
                            .getLogger()
                            .warning(
                                "Background dependency load failed for "
                                    + queuedKey
                                    + ": "
                                    + t.getMessage());
                      }
                    });
              });
      return null;
    }

    plugin
        .getLogger()
        .info("Resolving " + dependencies.size() + " dependencies for " + prepared.key());
    return resolveDependenciesBlocking(dependencies, prepared.key());
  }

  /**
   * Compile a prepared script, or reuse bytecode when nothing it was compiled from has changed.
   * Safe to call off the server thread.
   */
  private Compiled compile(Prepared prepared, List<File> dependencyFiles) {
    Ahead known = ahead.get(prepared.file());
    // The same text object: nobody rewrote the script since it was compiled ahead
    String fingerprint =
        known != null
                && known.source() == prepared.source()
                && known.base().equals(compiler.baseFingerprint())
            ? known.fingerprint()
            : compiler.fingerprint(prepared.key(), prepared.source(), dependencyFiles);
    Map<String, byte[]> cached = cachedClasses(prepared.key(), fingerprint);
    if (cached != null) {
      plugin.debug("Using cached compilation for: " + prepared.key());
      return new Compiled(new CompileResult(cached, List.of()), fingerprint);
    }

    CompileResult result =
        compiler.compileWithDiagnostics(prepared.key(), prepared.source(), dependencyFiles);
    if (result.success()) {
      compilationCache.put(prepared.key(), fingerprint, result.classes());
      plugin.debug("Compiled and cached: " + prepared.key());
    } else {
      plugin.getLogger().severe("Failed to compile script: " + prepared.key());
      alerts.failed(prepared.key(), result.errors());
      if (loadedScripts.containsKey(prepared.key())) {
        plugin
            .getLogger()
            .warning("Keeping the previously loaded version of " + prepared.key() + " running");
      }
    }
    return new Compiled(result, fingerprint);
  }

  /**
   * Define the compiled classes, replace any running version and start the script. Server thread
   * only.
   */
  private boolean activate(Prepared prepared, Compiled compiled, List<File> dependencyFiles)
      throws Exception {
    replacing.incrementAndGet();
    try {
      return activateNow(prepared, compiled, dependencyFiles);
    } finally {
      replacing.decrementAndGet();
    }
  }

  private boolean activateNow(Prepared prepared, Compiled compiled, List<File> dependencyFiles)
      throws Exception {
    Map<String, byte[]> compiledClasses = compiled.result().classes();
    String scriptKey = prepared.key();
    File scriptFile = prepared.file();
    boolean isReload = loadedScripts.containsKey(scriptKey);

    // Instantiate isolated classloader mapping to assign the raw byte array data into real
    // classes
    ScriptClassLoader classLoader = new ScriptClassLoader(plugin, scriptKey, dependencyFiles);
    try {
      Map<String, Class<?>> loadedClasses = classLoader.defineClasses(compiledClasses);

      if (loadedClasses.isEmpty()) {
        plugin.getLogger().severe("Failed to load any classes for script: " + scriptKey);
        classLoader.unloadAll();
        return false;
      }

      // Reflective search setup to locate valid public runtime entry points
      String expectedClassName = compiler.getClassName(scriptKey);
      Class<?> scriptClass = loadedClasses.get(expectedClassName);

      // A script with a package declaration compiles to "pkg.Name", so compare the simple name of
      // top-level classes. Nested classes ("Outer$Inner") must never become the main class.
      if (scriptClass == null) {
        for (Map.Entry<String, Class<?>> entry : loadedClasses.entrySet()) {
          String name = entry.getKey();
          String simpleName = name.substring(name.lastIndexOf('.') + 1);
          if (!simpleName.contains("$") && simpleName.equalsIgnoreCase(expectedClassName)) {
            scriptClass = entry.getValue();
            if (!simpleName.equals(expectedClassName)) {
              plugin.getLogger().info("Found main class with different case: " + name);
            }
            break;
          }
        }
      }

      if (scriptClass == null) {
        for (Map.Entry<String, Class<?>> entry : loadedClasses.entrySet()) {
          Class<?> clazz = entry.getValue();
          if (!entry.getKey().contains("$")
              && java.lang.reflect.Modifier.isPublic(clazz.getModifiers())) {
            scriptClass = clazz;
            plugin
                .getLogger()
                .info(
                    "Using public class '"
                        + entry.getKey()
                        + "' as main class (filename was: "
                        + scriptKey
                        + ")");
            break;
          }
        }
      }

      if (scriptClass == null) {
        plugin.getLogger().severe("No suitable main class found for: " + scriptKey);
        plugin.getLogger().severe("Available classes: " + loadedClasses.keySet());
        classLoader.unloadAll();
        return false;
      }

      // Check for @Disabled annotation on the compiled class
      if (scriptClass.isAnnotationPresent(Disabled.class)) {
        Disabled disabled = scriptClass.getAnnotation(Disabled.class);
        String reason = disabled.value();
        if (reason != null && !reason.isEmpty()) {
          plugin.debug("Script has @Disabled annotation (" + reason + "), skipping: " + scriptKey);
        } else {
          plugin.debug("Script has @Disabled annotation, skipping: " + scriptKey);
        }
        if (isReload) {
          unloadScript(scriptKey);
        }
        classLoader.unloadAll();
        return false;
      }

      // Do not take a running script down for a bad edit. Compilation and class validation have
      // completed successfully; only now is it safe to replace the active instance.
      ActiveVersion previous = isReload ? activeVersions.get(scriptKey) : null;
      if (isReload) {
        unloadScript(scriptKey, true);
      }

      ScriptInstance instance = new ScriptInstance(plugin, scriptFile, scriptClass, classLoader);

      if (!instance.initialize()) {
        plugin.getLogger().severe("Failed to initialize script: " + scriptKey);
        classLoader.unloadAll();
        if (previous != null) {
          // The old instance is already gone, so start the version that was running before
          plugin.getLogger().warning("Restoring the previous version of " + scriptKey);
          Compiled previousCompiled =
              new Compiled(
                  new CompileResult(previous.classes(), List.of()), previous.fingerprint());
          if (!activate(previous.prepared(), previousCompiled, previous.dependencies())) {
            plugin.getLogger().severe("Could not restore the previous version of " + scriptKey);
            activeVersions.remove(scriptKey);
          }
        }
        return false;
      }

      loadedScripts.put(scriptKey, instance);
      activeVersions.put(
          scriptKey,
          new ActiveVersion(prepared, compiled.fingerprint(), compiledClasses, dependencyFiles));
      plugin.getLogger().info("Loaded: " + scriptKey);

      // Fire lifecycle events for external plugins and addons
      try {
        if (isReload) {
          org.bukkit.Bukkit.getPluginManager()
              .callEvent(new dev.mukulx.javaskript.event.ScriptReloadEvent(scriptKey, instance));
        }
        org.bukkit.Bukkit.getPluginManager()
            .callEvent(
                new dev.mukulx.javaskript.event.ScriptLoadEvent(scriptKey, instance, scriptClass));
      } catch (Throwable t) {
        plugin.getLogger().warning("Error in ScriptLoadEvent handler: " + t.getMessage());
      }

      return true;
    } catch (Exception | Error e) {
      classLoader.unloadAll();
      throw e;
    }
  }

  // ==========================================
  // Unloading & Reloading
  // ==========================================

  public boolean unloadScript(String scriptKey) {
    synchronized (this) {
      if (batch != null) {
        String key = normalizeKey(scriptKey);
        batch.load.removeIf(file -> getScriptKey(file).equals(key));
      }
    }
    return unloadScript(scriptKey, false);
  }

  /**
   * @param replacing true when a fresh load takes over, which may still need the old version back
   */
  private boolean unloadScript(String scriptKey, boolean replacing) {
    // Normalize: strip .java if missing, normalize slashes
    scriptKey = normalizeKey(scriptKey);
    bumpGeneration(scriptKey);

    ScriptInstance instance = loadedScripts.remove(scriptKey);

    if (instance == null) {
      return false;
    }

    try {
      // Fire unload lifecycle event for external plugins and addons
      try {
        org.bukkit.Bukkit.getPluginManager()
            .callEvent(new dev.mukulx.javaskript.event.ScriptUnloadEvent(scriptKey, instance));
      } catch (Throwable t) {
        plugin.getLogger().warning("Error in ScriptUnloadEvent handler: " + t.getMessage());
      }

      instance.unload();
      pendingDependencies.remove(scriptKey);
      if (!replacing) {
        activeVersions.remove(scriptKey);
      }
      plugin.debug("Unloaded script: " + scriptKey);
      return true;
    } catch (Exception | LinkageError | StackOverflowError e) {
      plugin.getLogger().log(Level.SEVERE, "Error unloading script: " + scriptKey, e);
      return false;
    }
  }

  /** Stop the background compiler. Called when the plugin disables. */
  public void shutdown() {
    cancelBatch();
    compileExecutor.shutdownNow();
  }

  public void unloadAllScripts() {
    cancelBatch();
    List<String> scriptNames = new ArrayList<>(loadedScripts.keySet());
    for (String scriptName : scriptNames) {
      try {
        unloadScript(scriptName);
      } catch (Throwable t) {
        plugin
            .getLogger()
            .log(
                Level.SEVERE,
                "Error unloading script " + scriptName + " (continuing): " + t.getMessage(),
                t);
      }
    }
  }

  public void reloadAllScripts() {
    replacing.incrementAndGet();
    try {
      reloadAllScriptsNow();
    } finally {
      replacing.decrementAndGet();
    }
  }

  private void reloadAllScriptsNow() {
    plugin.debug("Reloading all scripts...");

    List<String> scriptNames = new ArrayList<>(loadedScripts.keySet());
    int unloadedCount = 0;

    for (String scriptName : scriptNames) {
      try {
        if (unloadScript(scriptName)) {
          unloadedCount++;
        }
      } catch (Exception e) {
        plugin.getLogger().log(Level.SEVERE, "Error unloading script: " + scriptName, e);
      }
    }

    plugin.debug("Unloaded " + unloadedCount + " scripts");
    pendingDependencies.clear();
    loadAllScripts();
  }

  // ==========================================
  // Enable / Disable
  // ==========================================

  /**
   * Disable a script. Tries dash-prefix renaming first (rename file to -Name.java). Falls back to
   * disabled-scripts.json if rename fails.
   */
  public boolean disableScript(String scriptKey) {
    scriptKey = normalizeKey(scriptKey);
    if (!isSafeKey(scriptKey)) {
      plugin.getLogger().warning("Refusing to disable script with unsafe key: " + scriptKey);
      return false;
    }

    File scriptFile = resolveScriptFile(scriptKey);
    if (!scriptFile.exists()) {
      plugin.getLogger().warning("Cannot disable " + scriptKey + ": script file not found");
      return false;
    }

    // A short name may have matched a script in a subfolder; that is the one to unload
    scriptKey = getScriptKey(scriptFile);

    // The dash prefix is the single source of truth for disabled state. A script inside a dashed
    // folder is already disabled, so there is nothing to rename.
    if (!isDashDisabled(scriptFile)) {
      File dashedFile = new File(scriptFile.getParentFile(), "-" + scriptFile.getName());
      if (!rename(scriptFile, dashedFile)) {
        return false;
      }
      plugin.debug("Dash-disabled script: " + scriptKey);
    }

    // Retire a legacy disabled-scripts.json entry now that the file itself carries the state
    if (disabledScripts.remove(scriptKey)) {
      saveDisabledScripts();
    }

    // Unload if currently loaded
    if (loadedScripts.containsKey(scriptKey)) {
      unloadScript(scriptKey);
    }

    plugin.debug("Disabled script: " + scriptKey);
    return true;
  }

  /**
   * Enable a script. Checks for dash-prefix file first (rename -Name.java back to Name.java). Also
   * removes from disabled-scripts.json.
   */
  public boolean enableScript(String scriptKey) {
    scriptKey = normalizeKey(scriptKey);
    if (!isSafeKey(scriptKey)) {
      plugin.getLogger().warning("Refusing to enable script with unsafe key: " + scriptKey);
      return false;
    }

    boolean wasDisabled = false;

    // Check for dash-prefixed file and rename it back
    File dashFile = resolveScriptFile(scriptKey);
    if (dashFile.exists() && isDashDisabled(dashFile)) {
      scriptKey = getScriptKey(dashFile);
      String fileName = dashFile.getName();
      if (fileName.startsWith("-")) {
        File parent = dashFile.getParentFile();
        File normalFile = new File(parent, fileName.replaceFirst("^-+", ""));
        if (rename(dashFile, normalFile)) {
          wasDisabled = true;
          plugin.debug("Un-dashed script: " + scriptKey);
          // Load the now-enabled script
          loadScript(normalFile);
        }
      } else {
        // Disabled by a dashed parent folder. Renaming the file would corrupt its name, and
        // un-dashing the folder would enable every sibling script.
        plugin
            .getLogger()
            .warning(
                "Cannot enable "
                    + scriptKey
                    + " on its own: it sits inside a disabled (dashed) folder. Enable the folder.");
      }
    }

    // Also remove from disabled-scripts.json
    if (disabledScripts.remove(scriptKey)) {
      wasDisabled = true;
      saveDisabledScripts();

      // Load the script if not already loaded
      if (!loadedScripts.containsKey(scriptKey)) {
        File scriptFile = resolveScriptFile(scriptKey);
        if (scriptFile.exists()) {
          loadScript(scriptFile);
        }
      }
    }

    if (!wasDisabled) {
      return false;
    }

    plugin.debug("Enabled script: " + scriptKey);
    return true;
  }

  public boolean isScriptDisabled(String scriptKey) {
    scriptKey = normalizeKey(scriptKey);

    // Check disabled-scripts.json
    if (disabledScripts.contains(scriptKey)) {
      return true;
    }

    // Check dash-prefix on disk
    File resolved = resolveScriptFile(scriptKey);
    return resolved.exists() && isDashDisabled(resolved);
  }

  public Set<String> getDisabledScripts() {
    // Collect all disabled scripts: from json + dash-prefixed files on disk
    Set<String> all = new LinkedHashSet<>(disabledScripts);

    for (File file : ScriptFiles.scripts(scriptsFolder)) {
      if (isDashDisabled(file)) {
        all.add(getScriptKey(file));
      }
    }

    return Collections.unmodifiableSet(all);
  }

  /**
   * Get all script files on disk (both enabled and disabled), returning their script keys. This is
   * useful for tab completion.
   */
  public List<String> getAllScriptKeys() {
    Set<String> keys = new LinkedHashSet<>();
    for (File file : ScriptFiles.scripts(scriptsFolder)) {
      keys.add(getScriptKey(file));
    }
    return new ArrayList<>(keys);
  }

  /** Get all subdirectory names under the scripts folder. */
  public List<String> getSubdirectories() {
    Set<String> names = new LinkedHashSet<>();
    for (File directory : ScriptFiles.directories(scriptsFolder)) {
      names.add(getRelativePath(directory));
      names.add(getScriptKey(directory));
    }
    return new ArrayList<>(names);
  }

  // ==========================================
  // Getters
  // ==========================================

  public ScriptInstance getScript(String scriptKey) {
    scriptKey = normalizeKey(scriptKey);
    return loadedScripts.get(scriptKey);
  }

  /**
   * True when this exact file is already loaded and has not been modified since it was compiled.
   * Renames and folder moves keep the modification time, so the watcher uses this to avoid
   * reloading (and re-running onEnable for) scripts that did not change.
   */
  public boolean isLoadedAndUnchanged(File scriptFile) {
    String scriptKey = getScriptKey(scriptFile);
    ActiveVersion active = activeVersions.get(scriptKey);
    if (!loadedScripts.containsKey(scriptKey)
        || active == null
        || !active.prepared().file().toPath().normalize().equals(scriptFile.toPath().normalize())
        || active.prepared().lastModified() != scriptFile.lastModified()) {
      return false;
    }
    // Editors and deployment tools can preserve timestamps, even when content changes.
    try {
      return active.prepared().rawSource().equals(Files.readString(scriptFile.toPath()));
    } catch (IOException e) {
      return false;
    }
  }

  public Map<String, ScriptInstance> getLoadedScripts() {
    return Collections.unmodifiableMap(loadedScripts);
  }

  public ScriptAlerts getAlerts() {
    return alerts;
  }

  public File getScriptsFolder() {
    return scriptsFolder;
  }

  public JavaSkriptPlugin getPlugin() {
    return plugin;
  }

  // ==========================================
  // Example Scripts (copied to scripts/examples/ with - prefix)
  // ==========================================

  private void createExampleScripts() {
    String[] examples = {
      "Example.java",
      "ShopExample.java",
      "FormExample.java",
      "BeforeJoinExample.java",
      "ActionBarExample.java",
      "AnnounceCommand.java",
      "BossBarExample.java",
      "ConfigExample.java",
      "CustomRecipes.java",
      "DatabaseExample.java",
      "DialogExample.java",
      "ExtraInventory.java",
      "FlyCommand.java",
      "FoliaCompatibleExample.java",
      "GUIExample.java",
      "HealCommand.java",
      "HologramExample.java",
      "MovingHologramExample.java",
      "LifecycleExample.java",
      "MultiClassExample.java",
      "NBSPlayer.java",
      "PDCExample.java",
      "PaperOnlyExample.java",
      "PermissionExample.java",
      "PlaceholderExample.java",
      "RestartTimerCommand.java",
      "SchedulerExample.java",
      "SoundExample.java",
      "TitleExample.java",
      "WelcomeScript.java",
      "CommandAPIExample.java",
      "ItemAbilitiesExample.java",
      "ItemBuilderExample.java",
      "CooldownExample.java",
      "EventAndPlayerExample.java",
      "ChatAPIExample.java",
      "TeamExample.java",
      "EconomyExample.java",
      "SharedVariablesAndEventsExample.java",
      "HttpAndDiscordExample.java",
      "MannequinExample.java",
      "AdvancementExample.java",
      "ResourcePackExample.java",
      "ParticleExample.java",
    };

    File examplesDir = new File(scriptsFolder, "examples");
    examplesDir.mkdirs();

    for (String example : examples) {
      copyExampleFromResources("examples/" + example, "examples/-" + example);
    }

    // Copy README too (no dash prefix for non-java files)
    copyExampleFromResources("examples/README.md", "examples/README.md");
  }

  private void copyExampleFromResources(String resourcePath, String targetRelativePath) {
    try {
      InputStream resource = plugin.getResource(resourcePath);
      if (resource == null) {
        plugin.debug("Example script not found in resources: " + resourcePath);
        return;
      }

      File targetFile = new File(scriptsFolder, targetRelativePath);
      if (targetFile.exists()) {
        resource.close();
        return;
      }

      // Ensure parent dirs exist
      targetFile.getParentFile().mkdirs();

      Files.copy(resource, targetFile.toPath());
      resource.close();
      plugin.debug("Created example script: " + targetRelativePath);
    } catch (IOException e) {
      plugin.getLogger().log(Level.WARNING, "Failed to copy example script: " + resourcePath, e);
    }
  }

  // ==========================================
  // Disabled Scripts Persistence (JSON)
  // ==========================================

  private void loadDisabledScripts() {
    if (!disabledFile.exists()) {
      return;
    }

    try {
      String content = Files.readString(disabledFile.toPath());
      String[] scripts = GSON.fromJson(content, String[].class);
      if (scripts != null) {
        for (String script : scripts) {
          if (script != null && !script.isEmpty()) {
            disabledScripts.add(script);
          }
        }
      }

      plugin.debug("Loaded " + disabledScripts.size() + " disabled script(s)");
    } catch (IOException | com.google.gson.JsonParseException e) {
      plugin.getLogger().log(Level.WARNING, "Failed to load disabled scripts list", e);
    }
  }

  /**
   * disabled-scripts.json used to hold disabled state next to the dash prefix. The prefix is now
   * the only store, so turn each legacy entry into a renamed file. Entries that cannot be renamed
   * stay in the file and keep being honoured until a later start manages to migrate them.
   */
  private void migrateLegacyDisabledScripts() {
    if (disabledScripts.isEmpty()) {
      if (disabledFile.exists()) {
        saveDisabledScripts(); // removes the empty legacy file
      }
      return;
    }

    for (String scriptKey : new ArrayList<>(disabledScripts)) {
      File scriptFile = resolveScriptFile(scriptKey);
      if (!scriptFile.exists()) {
        plugin.getLogger().info("Dropping stale disabled-scripts entry: " + scriptKey);
        disabledScripts.remove(scriptKey);
      } else if (isDashDisabled(scriptFile)) {
        disabledScripts.remove(scriptKey);
      } else {
        File dashed = new File(scriptFile.getParentFile(), "-" + scriptFile.getName());
        if (rename(scriptFile, dashed)) {
          plugin.getLogger().info("Migrated disabled script to a dash prefix: " + scriptKey);
          disabledScripts.remove(scriptKey);
        } else {
          plugin
              .getLogger()
              .warning(
                  "Could not migrate disabled script "
                      + scriptKey
                      + " to a dash prefix; it stays disabled via disabled-scripts.json");
        }
      }
    }
    saveDisabledScripts();
  }

  private void saveDisabledScripts() {
    try {
      if (disabledScripts.isEmpty()) {
        Files.deleteIfExists(disabledFile.toPath());
        return;
      }

      if (!plugin.getDataFolder().exists()) {
        plugin.getDataFolder().mkdirs();
      }

      // Write beside the target and move into place, so a crash never leaves a half-written list
      Path temp = Files.createTempFile(plugin.getDataFolder().toPath(), "disabled-scripts", ".tmp");
      try {
        Files.writeString(temp, GSON.toJson(new ArrayList<>(disabledScripts)));
        try {
          Files.move(
              temp,
              disabledFile.toPath(),
              java.nio.file.StandardCopyOption.REPLACE_EXISTING,
              java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
          Files.move(
              temp, disabledFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
      } finally {
        Files.deleteIfExists(temp);
      }
    } catch (IOException e) {
      plugin.getLogger().log(Level.WARNING, "Failed to save disabled scripts list", e);
    }
  }

  // ==========================================
  // Utilities
  // ==========================================

  /** Normalize a script key: ensure .java suffix, normalize slashes */
  private String normalizeKey(String key) {
    if (key == null) return "";
    key = key.replace('\\', '/');
    if (!key.endsWith(".java")) {
      key += ".java";
    }
    // Strip leading dash from filename portion
    int lastSlash = key.lastIndexOf('/');
    if (lastSlash >= 0) {
      String dir = key.substring(0, lastSlash + 1);
      String name = key.substring(lastSlash + 1);
      if (name.startsWith("-")) {
        name = name.substring(1);
      }
      key = dir + name;
    } else {
      if (key.startsWith("-")) {
        key = key.substring(1);
      }
    }
    return key;
  }

  private static boolean markedDisabled(String source) {
    if (!source.contains("@Disabled") && !source.contains("@disabled")) {
      return false;
    }
    boolean[] commentMarker = {false};
    String code =
        SourceScanner.code(
            source,
            comment -> {
              if (DISABLED_COMMENT_PATTERN.matcher(comment).lookingAt()) {
                commentMarker[0] = true;
              }
            });
    return commentMarker[0] || DISABLED_MARKER_PATTERN.matcher(code).find();
  }

  /**
   * Extract Maven dependencies from script source code Supports both @ScriptDependency annotation
   * and // @dependency comments
   */
  private List<String> extractDependencies(String sourceCode) {
    List<String> dependencies = new ArrayList<>();
    if (!sourceCode.contains("@ScriptDependenc") && !sourceCode.contains("@dependency")) {
      return dependencies;
    }
    List<String> commentDependencies = new ArrayList<>();
    String code =
        SourceScanner.code(
            sourceCode,
            comment -> {
              Matcher marker = DEPENDENCY_COMMENT_PATTERN.matcher(comment);
              if (marker.lookingAt()) {
                commentDependencies.add(marker.group(1).trim());
              }
            });

    Matcher annotationMatcher = DEPENDENCY_ANNOTATION_PATTERN.matcher(sourceCode);
    while (annotationMatcher.find()) {
      if (code.charAt(annotationMatcher.start()) != '@') continue;
      String dependenciesStr = annotationMatcher.group(1);
      Matcher quoteMatcher = DEPENDENCY_QUOTE_PATTERN.matcher(dependenciesStr);

      while (quoteMatcher.find()) {
        String dep = quoteMatcher.group(1).trim();
        if (!dep.isEmpty() && !dependencies.contains(dep)) {
          dependencies.add(dep);
        }
      }
    }

    for (String dep : commentDependencies) {
      if (!dep.isEmpty() && !dependencies.contains(dep)) {
        dependencies.add(dep);
      }
    }

    return dependencies;
  }

  /** Resolve Maven coordinates off the game thread. Never call this on the main thread. */
  private List<File> resolveDependenciesBlocking(List<String> dependencies, String scriptKey) {
    List<File> dependencyFiles = new ArrayList<>();
    List<CompletableFuture<List<File>>> futures =
        dependencies.stream()
            .map(
                dep ->
                    CompletableFuture.supplyAsync(
                        () -> plugin.getDependencyManager().resolveDependency(dep)))
            .collect(java.util.stream.Collectors.toList());

    // One shared deadline, so a hung download can't block the load forever
    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(5);
    for (CompletableFuture<List<File>> future : futures) {
      try {
        long remaining = Math.max(1L, deadline - System.nanoTime());
        List<File> resolved = future.get(remaining, java.util.concurrent.TimeUnit.NANOSECONDS);
        if (resolved == null || resolved.isEmpty()) {
          plugin.getLogger().warning("Failed to resolve a dependency for " + scriptKey);
        } else {
          dependencyFiles.addAll(resolved);
        }
      } catch (java.util.concurrent.TimeoutException e) {
        future.cancel(true);
        plugin.getLogger().warning("Timed out resolving a dependency for " + scriptKey);
      } catch (Exception e) {
        plugin
            .getLogger()
            .warning("Error resolving dependency for " + scriptKey + ": " + e.getMessage());
      }
    }
    return dependencyFiles;
  }

  /** Files for these dependencies if none of them needs a download, otherwise null. */
  private List<File> cachedDependencies(List<String> dependencies) {
    Set<File> files = new LinkedHashSet<>();
    for (String dependency : dependencies) {
      List<File> resolved = plugin.getDependencyManager().resolveFromCache(dependency);
      if (resolved == null) {
        return null;
      }
      files.addAll(resolved);
    }
    return new ArrayList<>(files);
  }
}
