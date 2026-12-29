package dev.mukulx.javaskript.script.compiler;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * Works out the imports a script left out. Only names the script itself does not explain are
 * imported, so a script that compiled without this still means the same.
 */
final class AutoImports {

  // The first package that has a name wins, e.g. java.util.List and org.bukkit.entity.Item.
  // A trailing .** includes the packages below it.
  private static final List<String> PACKAGES =
      List.of(
          "dev.mukulx.javaskript.api",
          "dev.mukulx.javaskript.api.gui",
          "dev.mukulx.javaskript.api.data",
          "dev.mukulx.javaskript.api.sidebar",
          "dev.mukulx.javaskript.script",
          "dev.mukulx.javaskript",
          "java.util",
          "java.util.function",
          "java.util.concurrent",
          "java.util.stream",
          "java.time",
          "java.io",
          "java.nio.file",
          "org.bukkit",
          "org.bukkit.entity",
          "org.bukkit.inventory",
          "org.bukkit.inventory.meta",
          "org.bukkit.event",
          "org.bukkit.event.**",
          "io.papermc.paper.event.**",
          "com.destroystokyo.paper.event.**",
          "org.bukkit.block",
          "org.bukkit.block.data",
          "org.bukkit.command",
          "org.bukkit.enchantments",
          "org.bukkit.potion",
          "org.bukkit.attribute",
          "org.bukkit.persistence",
          "org.bukkit.util",
          "org.bukkit.permissions",
          "org.bukkit.plugin",
          "net.kyori.adventure.text",
          "net.kyori.adventure.text.format",
          "net.kyori.adventure.text.event",
          "net.kyori.adventure.text.minimessage",
          "net.kyori.adventure.title",
          "net.kyori.adventure.bossbar",
          "dev.mukulx.javaskript.api.**",
          "dev.mukulx.javaskript.event",
          // New packages go below, so that no name of an existing script changes its meaning
          "com.destroystokyo.paper",
          "com.destroystokyo.paper.entity",
          "com.destroystokyo.paper.entity.ai",
          "com.destroystokyo.paper.profile",
          "io.papermc.paper",
          "io.papermc.paper.advancement",
          "io.papermc.paper.ban",
          "io.papermc.paper.block",
          "io.papermc.paper.chat",
          "io.papermc.paper.command.brigadier",
          "io.papermc.paper.command.brigadier.argument",
          "io.papermc.paper.command.brigadier.argument.predicate",
          "io.papermc.paper.command.brigadier.argument.range",
          "io.papermc.paper.command.brigadier.argument.resolvers",
          "io.papermc.paper.command.brigadier.argument.resolvers.selector",
          "io.papermc.paper.connection",
          "io.papermc.paper.datacomponent",
          "io.papermc.paper.datacomponent.item",
          "io.papermc.paper.datacomponent.item.**",
          "io.papermc.paper.datapack",
          "io.papermc.paper.dialog",
          "io.papermc.paper.entity",
          "io.papermc.paper.inventory",
          "io.papermc.paper.inventory.tooltip",
          "io.papermc.paper.math",
          "io.papermc.paper.persistence",
          "io.papermc.paper.plugin.lifecycle.event",
          "io.papermc.paper.plugin.lifecycle.event.types",
          "io.papermc.paper.potion",
          "io.papermc.paper.raytracing",
          "io.papermc.paper.registry",
          "io.papermc.paper.registry.data",
          "io.papermc.paper.registry.data.dialog",
          "io.papermc.paper.registry.data.dialog.**",
          "io.papermc.paper.registry.keys",
          "io.papermc.paper.registry.keys.tags",
          "io.papermc.paper.registry.set",
          "io.papermc.paper.registry.tag",
          "io.papermc.paper.scoreboard.numbers",
          "io.papermc.paper.text",
          "io.papermc.paper.threadedregions.scheduler",
          "io.papermc.paper.world",
          "io.papermc.paper.world.damagesource",
          "io.papermc.paper.world.flag",
          "org.bukkit.advancement",
          "org.bukkit.ban",
          "org.bukkit.block.banner",
          "org.bukkit.block.data.type",
          "org.bukkit.block.sign",
          "org.bukkit.block.spawner",
          "org.bukkit.block.structure",
          "org.bukkit.boss",
          "org.bukkit.configuration",
          "org.bukkit.configuration.file",
          "org.bukkit.configuration.serialization",
          "org.bukkit.damage",
          "org.bukkit.entity.boat",
          "org.bukkit.entity.memory",
          "org.bukkit.entity.minecart",
          "org.bukkit.generator",
          "org.bukkit.generator.structure",
          "org.bukkit.inventory.meta.components",
          "org.bukkit.inventory.meta.trim",
          "org.bukkit.inventory.recipe",
          "org.bukkit.inventory.view",
          "org.bukkit.loot",
          "org.bukkit.map",
          "org.bukkit.metadata",
          "org.bukkit.packs",
          "org.bukkit.plugin.java",
          "org.bukkit.plugin.messaging",
          "org.bukkit.profile",
          "org.bukkit.projectiles",
          "org.bukkit.scheduler",
          "org.bukkit.scoreboard",
          "org.bukkit.structure",
          "org.bukkit.tag",
          "net.kyori.adventure.key",
          "net.kyori.adventure.audience",
          "net.kyori.adventure.text.minimessage.tag.resolver");

  // Bukkit's Vector is what scripts mean, unless they write it as a list: Vector<String>
  private static final String VECTOR = "org.bukkit.util.Vector";
  private static final Pattern VECTOR_LIST = Pattern.compile("(?<![\\w.$])Vector\\s*<");

  private static final Pattern PACKAGE = Pattern.compile("\\A\\s*package\\s+[\\w.\\s]+;");
  private static final Pattern IMPORT =
      Pattern.compile("\\bimport\\s+(static\\s+)?([\\w.]+?)(\\s*\\.\\s*\\*)?\\s*;");
  private static final Pattern DECLARED =
      Pattern.compile("\\b(?:class|interface|enum|record)\\s+(\\w+)");
  private static final Pattern NAME = Pattern.compile("(?<![\\w.$])[A-Z]\\w*");

  private final String classpath;
  private final Map<String, String> known;
  // Whether a package or type that was imported with a wildcard has a type of this name
  private final Map<String, Boolean> provided = new ConcurrentHashMap<>();

  AutoImports(String classpath, String more) throws IOException {
    this.classpath = classpath + File.pathSeparator + more;
    this.known = index(classpath);
  }

  /**
   * The imports to add to a script, written on one line.
   *
   * @param code the script with comments and literals blanked
   */
  String missing(String code, List<File> dependencies) throws IOException {
    Set<String> explained = new HashSet<>();
    List<String> wildcards = new ArrayList<>();
    Matcher imports = IMPORT.matcher(code);
    while (imports.find()) {
      String name = imports.group(2);
      if (imports.group(3) != null) {
        wildcards.add(name);
      } else {
        explained.add(name.substring(name.lastIndexOf('.') + 1));
      }
    }
    Matcher declared = DECLARED.matcher(code);
    while (declared.find()) {
      explained.add(declared.group(1));
    }

    Set<String> wanted = new TreeSet<>();
    Matcher names = NAME.matcher(IMPORT.matcher(code).replaceAll(" "));
    while (names.find()) {
      String name = names.group();
      if (known.containsKey(name) && !explained.contains(name)) {
        wanted.add(name);
      }
    }
    if (!wanted.isEmpty() && !wildcards.isEmpty()) {
      removeCovered(wanted, wildcards, dependencies);
    }

    StringBuilder text = new StringBuilder();
    for (String name : wanted) {
      String type = known.get(name);
      if (type.equals(VECTOR) && VECTOR_LIST.matcher(code).find()) {
        type = "java.util.Vector";
      }
      text.append("import ").append(type).append("; ");
    }
    return text.toString();
  }

  /** Where the imports go: on the first line, so that no line of the script moves. */
  static int position(String source, String code) {
    Matcher declaration = PACKAGE.matcher(code);
    if (declaration.find()) {
      return declaration.end();
    }
    return source.startsWith("\uFEFF") ? 1 : 0;
  }

  /** Drop the names a wildcard import of the script already provides. */
  private void removeCovered(Set<String> names, List<String> wildcards, List<File> dependencies)
      throws IOException {
    // Opening the jars of the server takes longer than compiling a small script, and most scripts
    // use the same few wildcards
    List<String> unknown = new ArrayList<>();
    for (String name : names) {
      for (String wildcard : wildcards) {
        if (!provided.containsKey(wildcard + '.' + name)) {
          unknown.add(wildcard + '.' + name);
        }
      }
    }
    if (!unknown.isEmpty()) {
      try (URLClassLoader classes = loader(files(classpath))) {
        for (String type : unknown) {
          provided.put(type, has(classes, type));
        }
      }
    }
    names.removeIf(name -> wildcards.stream().anyMatch(each -> provided.get(each + '.' + name)));
    if (!names.isEmpty() && dependencies != null && !dependencies.isEmpty()) {
      try (URLClassLoader classes = loader(dependencies)) {
        names.removeIf(
            name -> wildcards.stream().anyMatch(each -> has(classes, each + '.' + name)));
      }
    }
  }

  private static boolean has(URLClassLoader classes, String type) {
    String path = type.replace('.', '/');
    int name = path.lastIndexOf('/');
    // The second form is a nested type: import foo.Outer.*
    return classes.getResource(path + ".class") != null
        || classes.getResource(path.substring(0, name) + '$' + path.substring(name + 1) + ".class")
            != null;
  }

  private static URLClassLoader loader(List<File> files) throws MalformedURLException {
    List<URL> urls = new ArrayList<>();
    for (File file : files) {
      urls.add(file.toURI().toURL());
    }
    return new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
  }

  private static List<File> files(String classpath) {
    List<File> files = new ArrayList<>();
    for (String entry : classpath.split(Pattern.quote(File.pathSeparator))) {
      File file = new File(entry);
      if (!entry.isEmpty() && file.exists()) {
        files.add(file);
      }
    }
    return files;
  }

  private static Map<String, String> index(String classpath) throws IOException {
    Map<String, Set<String>> byPackage = new HashMap<>();
    Consumer<String> add =
        path -> {
          int slash = path.lastIndexOf('/');
          if (slash > 0 && path.endsWith(".class") && path.indexOf('$') < 0) {
            byPackage
                .computeIfAbsent(
                    path.substring(0, slash).replace('/', '.'), key -> new LinkedHashSet<>())
                .add(path.substring(slash + 1, path.length() - 6));
          }
        };

    Path java = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("modules", "java.base");
    for (String name : PACKAGES) {
      Path folder = java.resolve(name.replace('.', '/'));
      if (name.startsWith("java.") && Files.isDirectory(folder)) {
        try (Stream<Path> files = Files.list(folder)) {
          files.forEach(file -> add.accept(java.relativize(file).toString()));
        }
      }
    }
    for (File file : files(classpath)) {
      if (file.isDirectory()) {
        Path root = file.toPath();
        try (Stream<Path> files = Files.walk(root)) {
          files.forEach(
              each ->
                  add.accept(root.relativize(each).toString().replace(File.separatorChar, '/')));
        }
      } else {
        try (ZipFile jar = new ZipFile(file)) {
          jar.stream().forEach(entry -> add.accept(entry.getName()));
        }
      }
    }

    Map<String, String> known = new HashMap<>();
    for (String name : PACKAGES) {
      if (!name.endsWith(".**")) {
        byPackage.getOrDefault(name, Set.of()).forEach(add(known, name));
        continue;
      }
      String parent = name.substring(0, name.length() - 2);
      for (String each : new TreeSet<>(byPackage.keySet())) {
        if (each.startsWith(parent)) {
          byPackage.get(each).forEach(add(known, each));
        }
      }
    }
    if (byPackage.getOrDefault("org.bukkit.util", Set.of()).contains("Vector")) {
      known.put("Vector", VECTOR);
    }
    known.keySet().removeIf(AutoImports::isInJavaLang);
    return Map.copyOf(known);
  }

  private static Consumer<String> add(Map<String, String> known, String packageName) {
    return type -> known.putIfAbsent(type, packageName + '.' + type);
  }

  private static boolean isInJavaLang(String type) {
    return Object.class.getResource(type + ".class") != null;
  }
}
