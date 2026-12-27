package dev.mukulx.javaskript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Only operators have a permission that paper-plugin.yml does not declare. */
class PermissionsTest {

  private static final Pattern PERMISSION = Pattern.compile("\"(javaskript\\.[a-z.]+)\"");

  private final YamlConfiguration plugin =
      YamlConfiguration.loadConfiguration(Path.of("src/main/resources/paper-plugin.yml").toFile());

  @Test
  void everyPermissionIsDeclared() throws IOException {
    Set<String> used = new TreeSet<>();
    try (var files = Files.walk(Path.of("src/main/java"))) {
      for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
        PERMISSION
            .matcher(Files.readString(file))
            .results()
            .forEach(found -> used.add(found.group(1)));
      }
    }
    assertTrue(used.contains("javaskript.team"));
    for (String permission : used) {
      assertTrue(plugin.isSet("permissions." + permission + ".default"), permission);
    }
  }

  @Test
  void playersMayUseTeams() {
    assertEquals("true", plugin.getString("permissions.javaskript.team.default"));
    assertEquals("op", plugin.getString("permissions.javaskript.admin.default"));
  }
}
