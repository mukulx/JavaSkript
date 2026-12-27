package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.bukkit.configuration.file.YamlConfiguration;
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
  void aSimilarTableNameIsNotTheSameTable() {
    DatabaseHelper database = new DatabaseHelper(plugin, "Shop.java");
    database.createTable("userXdata", "id INTEGER");

    assertFalse(database.tableExists("user_data")); // _ is a wildcard in SQL patterns
    assertTrue(database.createTable("user_data", "name TEXT"));
    assertTrue(database.tableExists("USER_DATA"));
    assertEquals(1, database.executeUpdate("INSERT INTO user_data (name) VALUES (?)", "a"));
    database.close();
  }

  @Test
  void statementsFollowChangesOfTheTable() {
    DatabaseHelper database = new DatabaseHelper(plugin, "Shop.java");
    String insert = "INSERT INTO things (id) VALUES (?)";
    String select = "SELECT id FROM things WHERE id = ?";
    for (int round = 1; round <= 2; round++) {
      database.createTable("things", "id INTEGER UNIQUE");
      assertEquals(1, database.executeUpdate(insert, 1));
      assertEquals(-1, database.executeUpdate(insert, 1)); // taken; the next one still works
      assertEquals(1, database.executeUpdate(insert, 2));
      assertEquals(List.of(Map.of("id", 2)), database.executeQuery(select, 2));
      assertEquals(List.of(), database.executeQuery(select, 3));
      database.executeUpdate("ALTER TABLE things ADD COLUMN extra TEXT DEFAULT 'x'");
      assertEquals(
          List.of(Map.of("id", 1, "extra", "x")),
          database.executeQuery("SELECT * FROM things WHERE id = ?", 1));
      assertTrue(database.executeUpdate("DROP TABLE things") >= 0);
      assertFalse(database.tableExists("things"));
    }
    for (int i = 0; i < 100; i++) { // more different statements than are kept
      assertEquals(i, database.querySingle("SELECT " + i + " AS number"));
    }
    database.close();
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

  private String onDisk() throws Exception {
    return Files.readString(files("config.yml").get(0));
  }

  @Test
  void changedValuesAreSavedInTheBackground() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    for (int i = 0; i <= 500; i++) {
      config.set("price", i);
    }
    assertEquals(500, config.getInt("price", 0));

    long deadline = System.nanoTime() + 10_000_000_000L;
    while (!onDisk().contains("price: 500") && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
    assertTrue(onDisk().contains("price: 500"));
  }

  @Test
  void closingWritesChangesOfEveryInstanceOfTheScript() throws Exception {
    ScriptConfig own = new ScriptConfig(plugin, "Shop.java");
    ScriptConfig created = new ScriptConfig(plugin, "Shop.java");
    created.set("price", 7);

    own.close();

    assertTrue(onDisk().contains("price: 7"));
  }

  @Test
  void aNewInstanceSeesChangesThatWereNotSavedYet() {
    new ScriptConfig(plugin, "Shop.java").set("price", 7);

    assertEquals(7, new ScriptConfig(plugin, "Shop.java").getInt("price", 0));
  }

  @Test
  void aListIsSavedAsItWasWhenItWasSet() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    List<String> items = new ArrayList<>(List.of("sword", "bow"));
    config.set("price", 1);
    config.set("items", items);
    items.clear();

    config.flush();

    assertTrue(onDisk().contains("sword"));
    assertTrue(onDisk().contains("price: 1"));
  }

  @Test
  void listsAndMapsAreNotTurnedIntoTextOnTheCallingThread() throws Exception {
    AtomicInteger written = new AtomicInteger();
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    YamlConfiguration counting =
        new YamlConfiguration() {
          @Override
          public String saveToString() {
            written.incrementAndGet();
            return super.saveToString();
          }
        };
    config.saveConfig("config.yml", counting);
    written.set(0);

    config.set("items", List.of("sword"));
    config.set("prices", Map.of("sword", 5, "nested", List.of(1, 2)));
    assertEquals(0, written.get());

    config.flush();
    assertTrue(onDisk().contains("sword: 5"));
    assertTrue(onDisk().contains("- sword"));
  }

  @Test
  void whatWasSetLastIsSaved() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    List<Object> list = new ArrayList<>(List.of("old"));
    Map<String, Object> map = new HashMap<>(Map.of("old", 1));
    config.set("replaced", list);
    config.set("removed", new ArrayList<>(List.of("old")));
    config.set("memory", list);
    config.set("section", map);
    config.setComments("kept", "A comment");
    config.set("kept", List.of("kept"));
    list.clear();
    map.clear();

    config.set("replaced", 5);
    config.remove("removed");
    config.setMemory("memory", "new");
    config.set("section.child", 2);
    config.flush();

    ScriptConfig loaded = new ScriptConfig(plugin, "Shop.java");
    assertEquals(5, loaded.getInt("replaced", 0));
    assertFalse(loaded.contains("removed"));
    assertEquals("new", loaded.getString("memory"));
    assertEquals(2, loaded.getInt("section.child", 0));
    assertEquals(List.of("kept"), loaded.getStringList("kept"));
  }

  @Test
  void commentsSurviveAListThatChangedAfterItWasSet() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    config.set("price", 1);
    config.setComments("price", "What it costs");
    config.flush();
    List<String> items = new ArrayList<>(List.of("sword"));
    config.set("items", items);
    items.set(0, "changed");

    config.flush();

    assertTrue(onDisk().contains("# What it costs"));
    assertTrue(onDisk().contains("sword"));
    assertFalse(onDisk().contains("changed"));
  }

  @Test
  void savingAndDeletingBeatAnEarlierBackgroundSave() throws Exception {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    config.set("price", 1);
    config.setMemory("price", 2);
    config.save();
    assertTrue(onDisk().contains("price: 2"));

    config.set("price", 3);
    assertTrue(config.deleteConfig("config.yml"));
    config.flush();
    assertTrue(files("config.yml").isEmpty());
  }

  @Test
  void reloadingKeepsUnsavedChanges() {
    ScriptConfig config = new ScriptConfig(plugin, "Shop.java");
    config.set("price", 9);
    config.reload();
    assertEquals(9, config.getInt("price", 0));
  }
}
