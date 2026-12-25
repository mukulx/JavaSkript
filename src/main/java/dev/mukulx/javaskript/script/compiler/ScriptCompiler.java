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

  private CompileResult compile(
      String scriptName, String sourceCode, List<File> dependencyFiles, boolean report) {
    if (sourceCode == null || sourceCode.trim().isEmpty()) {
      if (report) {
        plugin.getLogger().warning("Empty source code for script: " + scriptName);
      }
      return CompileResult.failure(List.of(new CompileError(1, "The script is empty", "", "")));
    }

    String mainClassName = SourceScanner.publicTypeName(sourceCode);
    if (mainClassName == null) {
      mainClassName = getClassName(scriptName);
    }

    File sourceFile = null;
    File outputDir = null;
    File scriptTempDir = null;

    try {
      // Create temporary directories
      // Recreated if someone cleaned the plugin folder while the server was running
      Files.createDirectories(tempDir.toPath());
      scriptTempDir = Files.createTempDirectory(tempDir.toPath(), "compile-").toFile();

      outputDir = new File(scriptTempDir, "output");
      outputDir.mkdirs();

      // Write source file
      sourceFile = new File(scriptTempDir, mainClassName + ".java");
      String classpath = buildClasspath(dependencyFiles);
      String code = SourceScanner.code(sourceCode);
      String imports = missingImports(scriptName, code, dependencyFiles);
      int importsAt = AutoImports.position(sourceCode, code);
      Files.writeString(
          sourceFile.toPath(),
          new StringBuilder(sourceCode).insert(importsAt, imports),
          StandardCharsets.UTF_8);

      // Prepare compiler arguments
      StringWriter errorWriter = new StringWriter();
      PrintWriter errorPrintWriter = new PrintWriter(errorWriter);

      String[] args = {
        "-21",
        "-encoding",
        "UTF-8",
        "-d",
        outputDir.getAbsolutePath(),
        "-classpath",
        classpath,
        "-nowarn",
        // Scripts have no annotation processors. Without this the compiler searches every plugin
        // jar for them and would run any it finds.
        "-proc:none",
        sourceFile.getAbsolutePath()
      };

      // Compile
      // Every call builds its own compiler, so calls from several threads do not interfere
      boolean success =
          BatchCompiler.compile(args, new PrintWriter(System.out), errorPrintWriter, null);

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

      // Read all compiled classes from compiler output directory
      Map<String, byte[]> compiledClasses = new HashMap<>();

      final java.nio.file.Path outputPath = outputDir.toPath();
      List<java.nio.file.Path> classFiles;
      try (java.util.stream.Stream<java.nio.file.Path> stream = Files.walk(outputPath)) {
        classFiles = stream.filter(p -> p.toString().endsWith(".class")).toList();
      }
      for (java.nio.file.Path classFile : classFiles) {
        String relPath = outputPath.relativize(classFile).toString();
        String className =
            relPath.replace(File.separatorChar, '.').substring(0, relPath.length() - 6);
        compiledClasses.put(className, Files.readAllBytes(classFile));
      }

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
      autoImports = new AutoImports(classpath);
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
