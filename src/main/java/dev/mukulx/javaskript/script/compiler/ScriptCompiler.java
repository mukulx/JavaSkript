package dev.mukulx.javaskript.script.compiler;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.logging.Level;
import org.eclipse.jdt.core.compiler.batch.BatchCompiler;

public class ScriptCompiler {

  private final JavaSkriptPlugin plugin;
  private final File tempDir;
  private AutoImports autoImports;
  private String autoImportsClasspath;

  public ScriptCompiler(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    this.tempDir = new File(plugin.getDataFolder(), "temp");

    if (tempDir.exists()) {
      deleteRecursively(tempDir);
    }
    tempDir.mkdirs();
  }

  /**
   * Compile a script and return all compiled classes
   *
   * @param scriptName The script file name
   * @param sourceCode The source code
   * @return Map of class names to bytecode, or null if compilation failed
   */
  public Map<String, byte[]> compileAll(String scriptName, String sourceCode) {
    return compileAll(scriptName, sourceCode, Collections.emptyList());
  }

  /**
   * Compile a script with dependencies and return all compiled classes
   *
   * @param scriptName The script file name
   * @param sourceCode The source code
   * @param dependencyFiles List of dependency JAR files to include in classpath
   * @return Map of class names to bytecode, or null if compilation failed
   */
  public Map<String, byte[]> compileAll(
      String scriptName, String sourceCode, List<File> dependencyFiles) {
    return compileWithDiagnostics(scriptName, sourceCode, dependencyFiles).classes();
  }

  /**
   * Resolve the compiler classpath now, on the calling thread. Compilation can then run on another
   * thread without touching server state.
   */
  public void warmUp() {
    getBaseClasspath();
  }

  /**
   * Compile a script and keep the compiler's errors. Failures are logged once, with line numbers
   * and the offending source line.
   *
   * @param scriptName The script file name
   * @param sourceCode The source code
   * @param dependencyFiles List of dependency JAR files to include in classpath
   */
  public CompileResult compileWithDiagnostics(
      String scriptName, String sourceCode, List<File> dependencyFiles) {
    return compile(scriptName, sourceCode, dependencyFiles, true);
  }

  /** Compile ahead of the actual load. Failures are not logged; the load reports them. */
  public CompileResult compileQuietly(
      String scriptName, String sourceCode, List<File> dependencyFiles) {
    return compile(scriptName, sourceCode, dependencyFiles, false);
  }

  /**
   * Identifies everything the bytecode of a script depends on: its source, every jar it is compiled
   * against and the running Java version.
   */
  public String fingerprint(String scriptName, String sourceCode, List<File> dependencyFiles) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      update(digest, scriptName);
      update(digest, sourceCode);
      update(digest, Runtime.version().toString());
      getBaseClasspath();
      update(digest, cachedBaseFingerprint);
      if (dependencyFiles != null) {
        for (File file : dependencyFiles) {
          update(digest, describe(file));
        }
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  private static void update(MessageDigest digest, String value) {
    digest.update(value.getBytes(StandardCharsets.UTF_8));
    digest.update((byte) 0);
  }

  private static String describe(File file) {
    return file.getAbsolutePath() + '|' + file.length() + '|' + file.lastModified();
  }

  /** The jars every script is compiled against; the fingerprint changes along with it. */
  public String baseFingerprint() {
    getBaseClasspath();
    return cachedBaseFingerprint;
  }

  /** A script to compile together with others. */
  public record Source(String name, String code) {}

  /**
   * The scripts that can be compiled together without noticing each other. The compiler sees all of
   * them at once, so a script stays out if another one mentions the name of one of its classes.
   */
  public static Set<Source> independent(Collection<Source> sources) {
    Map<String, Integer> mentions = new HashMap<>();
    Map<Source, String> codes = new LinkedHashMap<>();
    for (Source source : sources) {
      String code = SourceScanner.code(source.code());
      codes.put(source, code);
      for (String word : new HashSet<>(SourceScanner.words(code))) {
        mentions.merge(word, 1, Integer::sum);
      }
    }
    Set<Source> independent = new LinkedHashSet<>();
    codes.forEach(
        (source, code) -> {
          List<String> types = SourceScanner.topLevelTypes(source.code());
          if (!types.isEmpty()
              && types.stream().allMatch(type -> mentions.getOrDefault(type, 0) == 1)) {
            independent.add(source);
          }
        });
    return independent;
  }

  /**
   * Compile {@link #independent} scripts in one go, which is much faster because the server's
   * classes are only read once.
   *
   * @return the classes by script name, or null if the scripts have to be compiled one by one
   */
  public Map<String, Map<String, byte[]>> compileTogether(
      List<Source> sources, List<File> dependencyFiles) {
    File folder = null;
    try {
      Files.createDirectories(tempDir.toPath());
      folder = Files.createTempDirectory(tempDir.toPath(), "batch-").toFile();
      List<String> targets = new ArrayList<>();
      Map<String, java.nio.file.Path> outputs = new LinkedHashMap<>();
      for (Source source : sources) {
        File input = new File(folder, "in" + outputs.size());
        File output = new File(folder, "out" + outputs.size());
        Files.createDirectories(input.toPath());
        Files.createDirectories(output.toPath());
        writeSource(input, source.name(), source.code(), dependencyFiles);
        // Two arguments: the compiler takes "folder[-d output]" apart at the space itself
        targets.add(input.getAbsolutePath() + "[-d");
        targets.add(output.getAbsolutePath() + "]");
        outputs.put(source.name(), output.toPath());
      }
      StringWriter errors = new StringWriter();
      if (!run(targets, null, buildClasspath(dependencyFiles), errors)) {
        plugin.debug("Compiling " + sources.size() + " scripts together failed:\n" + errors);
        return null;
      }
      Map<String, Map<String, byte[]>> compiled = new HashMap<>();
      for (Map.Entry<String, java.nio.file.Path> output : outputs.entrySet()) {
        Map<String, byte[]> classes = readClasses(output.getValue());
        if (classes.isEmpty()) {
          return null;
        }
        compiled.put(output.getKey(), classes);
      }
      return compiled;
    } catch (Exception e) {
      plugin.debug("Could not compile scripts together: " + e);
      return null;
    } finally {
      cleanup(folder);
    }
  }

  /** Write a script with its missing imports into a folder. */
  private WrittenSource writeSource(
      File folder, String scriptName, String sourceCode, List<File> dependencyFiles)
      throws IOException {
    String mainClassName = SourceScanner.publicTypeName(sourceCode);
    if (mainClassName == null) {
      mainClassName = getClassName(scriptName);
    }
    File sourceFile = new File(folder, mainClassName + ".java");
    String code = SourceScanner.code(sourceCode);
    String imports = missingImports(scriptName, code, dependencyFiles);
    int importsAt = AutoImports.position(sourceCode, code);
    Files.writeString(
        sourceFile.toPath(),
        new StringBuilder(sourceCode).insert(importsAt, imports),
        StandardCharsets.UTF_8);
    return new WrittenSource(sourceFile, imports);
  }

  private record WrittenSource(File file, String imports) {}

  private boolean run(List<String> targets, File outputDir, String classpath, StringWriter errors) {
    if (runOnce(targets, outputDir, classpath, errors)) {
      return true;
    }
    // The errors name the package of a class that was not found, or say that a method of the
    // server's API "refers to the missing type"
    String report = errors.toString();
    if (!report.contains("missing type")
        && MORE_LIBRARIES.keySet().stream().noneMatch(report::contains)) {
      return false;
    }
    errors.getBuffer().setLength(0);
    return runOnce(targets, outputDir, classpath + File.pathSeparator + moreLibraries(), errors);
  }

  private static boolean runOnce(
      List<String> targets, File outputDir, String classpath, StringWriter errors) {
    List<String> args = new ArrayList<>(List.of("-21", "-encoding", "UTF-8"));
    if (outputDir != null) {
      args.addAll(List.of("-d", outputDir.getAbsolutePath()));
    }
    args.addAll(List.of("-classpath", classpath, "-nowarn"));
    // Scripts have no annotation processors. Without this the compiler searches every plugin
    // jar for them and would run any it finds.
    args.add("-proc:none");
    args.addAll(targets);
    // Every call builds its own compiler, so calls from several threads do not interfere
    return BatchCompiler.compile(
        args.toArray(String[]::new), new PrintWriter(System.out), new PrintWriter(errors), null);
  }

  private static Map<String, byte[]> readClasses(java.nio.file.Path folder) throws IOException {
    List<java.nio.file.Path> classFiles;
    try (java.util.stream.Stream<java.nio.file.Path> stream = Files.walk(folder)) {
      classFiles = stream.filter(p -> p.toString().endsWith(".class")).toList();
    }
    Map<String, byte[]> classes = new HashMap<>();
    for (java.nio.file.Path classFile : classFiles) {
      String path = folder.relativize(classFile).toString();
      String name = path.replace(File.separatorChar, '.').substring(0, path.length() - 6);
      classes.put(name, Files.readAllBytes(classFile));
    }
    return classes;
  }

  private CompileResult compile(
      String scriptName, String sourceCode, List<File> dependencyFiles, boolean report) {
    if (sourceCode == null || sourceCode.trim().isEmpty()) {
      if (report) {
        plugin.getLogger().warning("Empty source code for script: " + scriptName);
      }
      return CompileResult.failure(List.of(new CompileError(1, "The script is empty", "", "")));
    }

    File scriptTempDir = null;

    try {
      // Recreated if someone cleaned the plugin folder while the server was running
      Files.createDirectories(tempDir.toPath());
      scriptTempDir = Files.createTempDirectory(tempDir.toPath(), "compile-").toFile();
      File outputDir = new File(scriptTempDir, "output");
      outputDir.mkdirs();

      WrittenSource written = writeSource(scriptTempDir, scriptName, sourceCode, dependencyFiles);
      String imports = written.imports();
      StringWriter errorWriter = new StringWriter();
      boolean success =
          run(
              List.of(written.file().getAbsolutePath()),
              outputDir,
              buildClasspath(dependencyFiles),
              errorWriter);

      if (!success) {
        List<CompileError> errors =
            CompileDiagnostics.withoutImports(
                CompileDiagnostics.parse(errorWriter.toString()), imports);
        if (!report) {
          return CompileResult.failure(errors);
        }
        if (errors.isEmpty()) {
          // Unrecognised report format: show it untouched rather than hide the cause
          plugin.getLogger().severe("Compilation failed for script: " + scriptName);
          plugin.getLogger().severe("Errors:\n" + errorWriter);
        } else {
          plugin.getLogger().severe(CompileDiagnostics.format(scriptName, errors));
          plugin.debug("Raw compiler output for " + scriptName + ":\n" + errorWriter);
        }
        return CompileResult.failure(errors);
      }

      Map<String, byte[]> compiledClasses = readClasses(outputDir.toPath());
      if (compiledClasses.isEmpty()) {
        plugin.getLogger().severe("No compiled classes found for script: " + scriptName);
        return CompileResult.failure(List.of());
      }

      plugin.debug(
          "Successfully compiled " + compiledClasses.size() + " class(es) for " + scriptName);

      return new CompileResult(compiledClasses, List.of());

    } catch (Exception e) {
      plugin.getLogger().log(Level.SEVERE, "Error compiling script: " + scriptName, e);
      return CompileResult.failure(List.of());
    } finally {
      // Cleanup
      cleanup(scriptTempDir);
    }
  }

  /**
   * Compile a script and return only the main public class bytecode (legacy method)
   *
   * @param scriptName The script file name
   * @param sourceCode The source code
   * @return Bytecode of the main public class, or null if compilation failed
   */
  public byte[] compile(String scriptName, String sourceCode) {
    Map<String, byte[]> allClasses = compileAll(scriptName, sourceCode);
    if (allClasses == null || allClasses.isEmpty()) {
      return null;
    }

    String mainClassName = SourceScanner.publicTypeName(sourceCode);
    return allClasses.get(mainClassName);
  }

  private String missingImports(String scriptName, String code, List<File> dependencyFiles) {
    try {
      return autoImports().missing(code, dependencyFiles);
    } catch (IOException e) {
      plugin.getLogger().log(Level.WARNING, "No automatic imports for " + scriptName, e);
      return "";
    }
  }

  private synchronized AutoImports autoImports() throws IOException {
    String classpath = getBaseClasspath();
    if (autoImports == null || !classpath.equals(autoImportsClasspath)) {
      autoImports = new AutoImports(classpath, moreLibraries());
      autoImportsClasspath = classpath;
    }
    return autoImports;
  }

  public String getClassName(String scriptName) {
    String name = scriptName;
    if (name.contains("/")) {
      name = name.substring(name.lastIndexOf('/') + 1);
    }
    if (name.contains("\\")) {
      name = name.substring(name.lastIndexOf('\\') + 1);
    }
    while (name.startsWith("-")) {
      name = name.substring(1);
    }
    if (name.endsWith(".java")) {
      name = name.substring(0, name.length() - 5);
    }
    return name;
  }

  // Further libraries that belong to the API of the server, by package, with one class of each.
  // Few scripts need them and opening them takes as long as compiling a small script.
  private static final Map<String, String> MORE_LIBRARIES =
      Map.of(
          "net.kyori.adventure.text.serializer.plain", "PlainTextComponentSerializer",
          "net.kyori.adventure.text.serializer.legacy", "LegacyComponentSerializer",
          "net.kyori.adventure.text.serializer.json", "JSONComponentSerializer",
          "net.kyori.adventure.text.logger.slf4j", "ComponentLogger",
          "org.joml", "Vector3f",
          "com.mojang.brigadier", "CommandDispatcher",
          "org.slf4j", "Logger",
          "org.apache.logging.log4j", "Logger",
          "org.yaml.snakeyaml", "Yaml",
          "it.unimi.dsi.fastutil", "Hash");
  private volatile String moreLibraries;

  private String moreLibraries() {
    String found = moreLibraries;
    if (found == null) {
      Set<String> entries = new LinkedHashSet<>();
      MORE_LIBRARIES.forEach(
          (from, type) -> {
            try {
              addToClasspath(
                  entries,
                  Class.forName(
                      from + '.' + type, false, org.bukkit.Bukkit.class.getClassLoader()));
            } catch (ClassNotFoundException | LinkageError e) {
              // Not part of this version of the server
            }
          });
      found = String.join(File.pathSeparator, entries);
      moreLibraries = found;
    }
    return found;
  }

  // Rebuilt whenever the set of loaded plugins changes, so plugins that load after the first
  // compile are visible to scripts as well
  private volatile String cachedBaseClasspath = null;
  private volatile String cachedBaseFingerprint = "";
  private volatile Set<String> cachedPluginNames = Collections.emptySet();

  private synchronized String getBaseClasspath() {
    Set<String> pluginNames = new HashSet<>();
    for (var loadedPlugin : plugin.getServer().getPluginManager().getPlugins()) {
      pluginNames.add(loadedPlugin.getName());
    }

    String cached = cachedBaseClasspath;
    if (cached != null && pluginNames.equals(cachedPluginNames)) {
      return cached;
    }

    // A set of exact paths, so one path never hides another that merely contains it as text
    Set<String> entries = new LinkedHashSet<>();

    try {
      // Add Bukkit/Paper API
      addToClasspath(entries, org.bukkit.Bukkit.class);

      // Add Adventure API (Component, etc.)
      addToClasspath(entries, net.kyori.adventure.text.Component.class);

      // Add Adventure Key API (required by Adventure and Paper)
      try {
        Class<?> keyClass = Class.forName("net.kyori.adventure.key.Key");
        addToClasspath(entries, keyClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("Adventure Key API not found in classpath");
      }

      // Add Adventure Examination API (required by Component)
      try {
        Class<?> examinableClass = Class.forName("net.kyori.examination.Examinable");
        addToClasspath(entries, examinableClass);
      } catch (ClassNotFoundException e) {
        // Adventure 5 (Minecraft 26.x) no longer depends on it
      }

      // Add Adventure MiniMessage
      try {
        Class<?> miniMessageClass =
            Class.forName("net.kyori.adventure.text.minimessage.MiniMessage");
        addToClasspath(entries, miniMessageClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("MiniMessage not found in classpath");
      }

      // Add Adventure GSON serializer
      try {
        Class<?> gsonSerializerClass =
            Class.forName("net.kyori.adventure.text.serializer.gson.GsonComponentSerializer");
        addToClasspath(entries, gsonSerializerClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("Adventure Gson serializer not found in classpath");
      }

      // Add BungeeCord Chat API (required by Paper)
      try {
        Class<?> bungeeChatClass = Class.forName("net.md_5.bungee.api.chat.BaseComponent");
        addToClasspath(entries, bungeeChatClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("BungeeCord Chat API not found in classpath");
      }

      // Add Google Gson API
      try {
        Class<?> gsonClass = Class.forName("com.google.gson.Gson");
        addToClasspath(entries, gsonClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("Gson not found in classpath");
      }

      // Add Google Guava API
      try {
        Class<?> guavaClass = Class.forName("com.google.common.collect.ImmutableList");
        addToClasspath(entries, guavaClass);
      } catch (ClassNotFoundException e) {
        plugin.getLogger().warning("Guava not found in classpath");
      }

      // Add plugin jar itself (contains bundled dependencies)
      addToClasspath(entries, plugin.getClass());

      // Add all loaded plugin jars (for cross-plugin compatibility)
      for (var loadedPlugin : plugin.getServer().getPluginManager().getPlugins()) {
        addToClasspath(entries, loadedPlugin.getClass());
      }

    } catch (Exception e) {
      plugin.getLogger().log(Level.SEVERE, "Failed to build base classpath", e);
    }

    String classpath = String.join(File.pathSeparator, entries);
    StringBuilder description = new StringBuilder();
    for (String entry : entries) {
      description.append(describe(new File(entry))).append('\n');
    }
    cachedBaseFingerprint = description.toString();
    cachedPluginNames = pluginNames;
    cachedBaseClasspath = classpath;
    return classpath;
  }

  private String buildClasspath(List<File> dependencyFiles) {
    String base = getBaseClasspath();
    if (dependencyFiles == null || dependencyFiles.isEmpty()) {
      return base;
    }

    StringBuilder classpath = new StringBuilder(base);
    for (File depFile : dependencyFiles) {
      if (depFile != null && depFile.exists()) {
        if (classpath.length() > 0) {
          classpath.append(File.pathSeparator);
        }
        classpath.append(depFile.getAbsolutePath());
      }
    }

    return classpath.toString();
  }

  private void addToClasspath(Set<String> entries, Class<?> clazz) {
    try {
      var loc = clazz.getProtectionDomain().getCodeSource().getLocation();
      if (loc != null) {
        entries.add(new File(loc.toURI()).getAbsolutePath());
      }
    } catch (Exception e) {
      plugin
          .getLogger()
          .log(Level.WARNING, "Could not add " + clazz.getName() + " to classpath", e);
    }
  }

  private void cleanup(File directory) {
    try {
      deleteRecursively(directory);
    } catch (Exception e) {
      plugin.getLogger().log(Level.WARNING, "Failed to cleanup temp files", e);
    }
  }

  private void deleteRecursively(File file) {
    if (file == null || !file.exists()) {
      return;
    }

    if (file.isDirectory()) {
      File[] files = file.listFiles();
      if (files != null) {
        for (File child : files) {
          deleteRecursively(child);
        }
      }
    }

    file.delete();
  }
}
