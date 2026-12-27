package dev.mukulx.javaskript.api.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** A {placeholder} in messages.yml that the code never fills in would be shown as it is. */
class MessagePlaceholdersTest {

  private static final Pattern KEY =
      Pattern.compile("\"((?:teams|before-join|resource-packs)\\.[\\w-]+)\"");
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\w+}");

  @Test
  void everyPlaceholderIsFilledIn() throws IOException {
    YamlConfiguration messages =
        YamlConfiguration.loadConfiguration(Path.of("src/main/resources/messages.yml").toFile());
    List<String> missing = new ArrayList<>();
    int checked = 0;
    List<Path> sources;
    try (var files = Files.walk(Path.of("src/main/java"))) {
      sources = files.filter(file -> file.toString().endsWith(".java")).toList();
    }
    for (Path source : sources) {
      String code = Files.readString(source);
      Matcher key = KEY.matcher(code);
      while (key.find()) {
        String message = messages.getString(key.group(1));
        if (message == null) {
          continue;
        }
        checked++;
        String call = code.substring(key.end(), code.indexOf(";\n", key.end()));
        Set<String> filled =
            Pattern.compile("\"(\\{\\w+})\"")
                .matcher(call)
                .results()
                .map(found -> found.group(1))
                .collect(Collectors.toSet());
        PLACEHOLDER
            .matcher(message)
            .results()
            .map(MatchResult::group)
            .filter(name -> !filled.contains(name))
            .forEach(
                name -> missing.add(key.group(1) + " " + name + " in " + source.getFileName()));
      }
    }
    assertTrue(checked > 30, "only found " + checked + " messages");
    assertEquals(List.of(), missing);
  }
}
