package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.mukulx.javaskript.TestPlugin;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CompilationCacheTest {

  private static final Map<String, byte[]> CLASSES =
      Map.of("A", new byte[] {1, 2, 3}, "A$B", new byte[0]);

  @TempDir Path temp;
  private CompilationCache cache;

  @BeforeEach
  void setUp() {
    cache = new CompilationCache(TestPlugin.create(temp.toFile()));
  }

  private File[] entries() {
    return temp.resolve("cache/scripts").toFile().listFiles();
  }

  @Test
  void returnsWhatWasStoredForTheSameFingerprintOnly() {
    cache.put("dir/A.java", "one", CLASSES);

    Map<String, byte[]> read = cache.get("dir/A.java", "one");
    assertEquals(CLASSES.keySet(), read.keySet());
    assertArrayEquals(new byte[] {1, 2, 3}, read.get("A"));
    assertNull(cache.get("dir/A.java", "two"));
    assertNull(cache.get("Other.java", "one"));
  }

  @Test
  void damagedEntriesCountAsMissing() throws Exception {
    cache.put("A.java", "one", CLASSES);
    Path entry = entries()[0].toPath();
    byte[] data = Files.readAllBytes(entry);

    for (int position = 0; position < data.length; position++) {
      byte[] damaged = data.clone();
      damaged[position] ^= 0x55;
      Files.write(entry, damaged);
      assertNull(cache.get("A.java", "one"), "damaged byte " + position);
    }
    for (int length : new int[] {0, 5, data.length - 1}) {
      Files.write(entry, java.util.Arrays.copyOf(data, length));
      assertNull(cache.get("A.java", "one"), "truncated to " + length);
    }
  }

  @Test
  void entriesOfDeletedScriptsAreRemoved() {
    cache.put("A.java", "one", CLASSES);
    cache.put("B.java", "one", CLASSES);

    cache.retainOnly(List.of("B.java"));

    assertNull(cache.get("A.java", "one"));
    assertNotNull(cache.get("B.java", "one"));
    assertEquals(1, entries().length);
  }
}
