package dev.mukulx.javaskript.api.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerDataTest {

  private static final UUID ALEX = new UUID(0, 1);
  private static final UUID SAM = new UUID(0, 2);

  @TempDir Path temp;
  private PlayerDataStore store;

  @BeforeEach
  void open() {
    store = new PlayerDataStore(TestPlugin.create(temp.toFile()));
    PlayerData.setStore(store);
  }

  @AfterEach
  void close() {
    store.shutdown();
    PlayerData.setStore(null);
  }

  private void restart() {
    store.shutdown();
    open();
  }

  @Test
  void valuesSurviveARestartWithTheirType() {
    PlayerData.of(ALEX)
        .set("coins", 5)
        .set("ratio", 1.5)
        .set("vip", true)
        .set("code", "0042")
        .set("gone", 1)
        .remove("gone");

    restart();

    PlayerData data = PlayerData.of(ALEX);
    assertEquals(5L, data.get("coins"));
    assertEquals(1.5, data.get("ratio"));
    assertEquals(true, data.get("vip"));
    assertEquals("0042", data.get("code"));
    assertEquals(Set.of("code", "coins", "ratio", "vip"), data.keys());
  }

  @Test
  void missingValuesHaveSensibleDefaults() {
    PlayerData data = PlayerData.of(ALEX);
    assertEquals(0, data.getInt("x"));
    assertEquals("", data.getString("x"));
    assertFalse(data.getBoolean("x"));
    assertFalse(data.has("x"));
  }

  @Test
  void addAndTake() {
    PlayerData data = PlayerData.of(ALEX);
    assertEquals(3, data.add("coins", 3));
    assertEquals(3.5, data.add("coins", 0.5));
    assertFalse(data.take("coins", 4));
    assertTrue(data.take("coins", 3.5));
    assertEquals(0, data.getInt("coins"));
    data.set("coins", 10);
    assertTrue(data.take("coins", 4));
    assertEquals(6L, data.get("coins"));
    assertThrows(IllegalArgumentException.class, () -> data.take("coins", -1));
    assertThrows(IllegalArgumentException.class, () -> data.set("list", List.of()));
    assertThrows(IllegalArgumentException.class, () -> data.set("bad", Double.NaN));
  }

  @Test
  void addingWholeNumbersPreservesTheirTypeAndPrecision() {
    PlayerData data = PlayerData.of(ALEX);
    data.set("coins", 9_007_199_254_740_992L);
    assertEquals(9_007_199_254_740_993L, data.add("coins", 1L));
    assertEquals(9_007_199_254_740_993L, data.get("coins"));
    assertEquals(3L, data.add("new", 3L));
    assertEquals(3L, data.get("new"));
    data.set("full", Long.MAX_VALUE);
    assertThrows(ArithmeticException.class, () -> data.add("full", 1L));
    assertEquals(Long.MAX_VALUE, data.get("full"));

    restart();

    assertEquals(9_007_199_254_740_993L, PlayerData.of(ALEX).get("coins"));
    assertEquals(3L, PlayerData.of(ALEX).get("new"));
  }

  @Test
  void everyScriptSharesTheSameObject() {
    assertSame(PlayerData.of(ALEX), PlayerData.of(ALEX));
  }

  @Test
  void changesFromManyThreadsAreAllSaved() {
    List<CompletableFuture<Void>> work = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      work.add(
          CompletableFuture.runAsync(
              () -> {
                for (int n = 0; n < 500; n++) {
                  PlayerData.of(ALEX).add("n", 1);
                  if (n % 100 == 0) {
                    PlayerData.top("n", 1000 - n); // saves in between
                  }
                }
              }));
    }
    CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).join();

    restart();

    assertEquals(4000, PlayerData.of(ALEX).getInt("n"));
  }

  @Test
  void rankingShowsTheBestFirst() {
    PlayerData.of(ALEX).set("kills", 5);
    PlayerData.of(SAM).set("kills", 12.5);
    PlayerData.of(new UUID(0, 3)).set("kills", "many");
    PlayerData.of(new UUID(0, 4)).set("kills", true);

    List<PlayerData.Top> top = PlayerData.top("kills", 10);

    assertEquals(List.of(SAM, ALEX), top.stream().map(PlayerData.Top::uuid).toList());
    assertEquals(List.of("12.5", "5"), top.stream().map(PlayerData.Top::text).toList());
    assertEquals(1, PlayerData.top("kills", 1).size());
  }

  @Test
  void anUnreadableFileIsNeverReplacedByEmptyData() throws Exception {
    store.shutdown();
    Path file = temp.resolve("data/players.db");
    Files.createDirectories(file.getParent());
    Files.writeString(file, "this is not a database, but it is long enough to look at".repeat(20));
    byte[] before = Files.readAllBytes(file);
    open();

    assertThrows(IllegalStateException.class, () -> PlayerData.of(ALEX));

    store.shutdown();
    assertEquals(before.length, Files.size(file));
  }
}
