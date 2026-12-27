package dev.mukulx.javaskript.api.variable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VariableHelperTest {

  @TempDir Path temp;

  private VariableHelper open() {
    return new VariableHelper(TestPlugin.create(temp.toFile()));
  }

  @Test
  void numbersKeepTheirTypeAcrossARestart() {
    VariableHelper variables = open();
    variables.setPersistent("kills", 5);
    variables.setPersistent("time", 1_700_000_000_000L);
    variables.setPersistent("ratio", 1.5);
    variables.setPersistent("nested", Map.of("list", List.of(1, 2)));
    variables.shutdown();

    VariableHelper loaded = open();
    int kills = (int) loaded.getPersistent("kills");
    assertEquals(5, kills);
    assertEquals(1_700_000_000_000L, loaded.getPersistent("time"));
    assertEquals(1.5, loaded.getPersistent("ratio"));
    assertEquals(Map.of("list", List.of(1, 2)), loaded.getPersistent("nested"));
    long asLong = loaded.getPersistent("kills", 0L);
    assertEquals(5L, asLong);
    assertEquals(5.0, loaded.getPersistent("kills", Double.class));
    assertNull(loaded.getPersistent("kills", String.class));
  }

  @Test
  void oneValueThatCannotBeSavedDoesNotLoseTheOthers() {
    VariableHelper variables = open();
    variables.setPersistent("bad", new Thread());
    variables.setPersistent("good", "kept");
    variables.shutdown();

    VariableHelper loaded = open();
    assertEquals("kept", loaded.getPersistent("good"));
    assertFalse(loaded.hasPersistent("bad"));
  }

  @Test
  void incrementsFromSeveralThreadsAllCount() throws Exception {
    VariableHelper variables = open();
    ExecutorService pool = Executors.newFixedThreadPool(4);
    for (int i = 0; i < 4; i++) {
      pool.execute(
          () -> {
            for (int n = 0; n < 1000; n++) {
              variables.increment("count", 1L);
            }
          });
    }
    pool.shutdown();
    assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
    assertEquals(4000, variables.getLong("count"));
  }
}
