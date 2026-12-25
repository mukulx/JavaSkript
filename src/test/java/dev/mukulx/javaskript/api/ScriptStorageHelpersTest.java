package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Config files, databases and cooldowns of a single script. */
class ScriptStorageHelpersTest {

  @TempDir Path temp;
  private JavaSkriptPlugin plugin;

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create(temp.toFile());
  }

  private List<Path> files(String part) throws Exception {
    try (Stream<Path> paths = Files.walk(temp)) {
      return paths.filter(p -> p.getFileName().toString().contains(part)).toList();
    }
  }

  @Test
  void aBrokenConfigIsBackedUpBeforeItCanBeOverwritten() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    config.getConfig().set("price", 5);
    config.saveConfig();
    Path file = files("config.yml").get(0);
    String broken = "price: 5\n\tname: [unclosed";
    Files.writeString(file, broken);

    config.reload();
    config.getConfig().set("other", 1);
    config.saveConfig();

    List<Path> backups = files("config.yml.broken-");
    assertEquals(1, backups.size());
    assertEquals(broken, Files.readString(backups.get(0)));
  }

  @Test
  void asyncStatementsRunInOrderAndFinishBeforeClosing() throws Exception {
    DatabaseHelper database = new DatabaseHelper(plugin, "Shop.java");
    assertTrue(database.connect());
    database.executeUpdateAsync("CREATE TABLE t (b INTEGER, a INTEGER)", null);
    for (int i = 0; i < 50; i++) {
      database.executeUpdateAsync("INSERT INTO t (b, a) VALUES (?, ?)", null, i, i);
    }
    database.close();

    DatabaseHelper reopened = new DatabaseHelper(plugin, "Shop.java");
    var rows = reopened.executeQuery("SELECT b, a FROM t ORDER BY rowid");
    assertEquals(50, rows.size());
    assertEquals(49, ((Number) rows.get(49).get("b")).intValue());
    assertEquals(List.of("b", "a"), List.copyOf(rows.get(0).keySet()));
    reopened.close();
  }

  @Test
  void aClosedDatabaseStaysClosed() {
    DatabaseHelper database = new DatabaseHelper(plugin, "Shop.java");
    assertTrue(database.connect());
    database.close();

    assertFalse(database.connect());
    assertEquals(-1, database.executeUpdate("CREATE TABLE late (a INTEGER)"));
    assertTrue(database.executeQuery("SELECT 1").isEmpty());
  }

  @Test
  void expiredCooldownsEnd() throws Exception {
    CooldownHelper cooldowns = new CooldownHelper(plugin, "Shop.java");
    UUID player = UUID.randomUUID();
    cooldowns.set(player, "Heal", 60_000);
    cooldowns.set(player, "short", 1);
    Thread.sleep(10);

    assertTrue(cooldowns.isOnCooldown(player, "heal"));
    assertFalse(cooldowns.isOnCooldown(player, "short"));
    cooldowns.reset(player, "HEAL");
    assertFalse(cooldowns.isOnCooldown(player, "heal"));
  }
}
