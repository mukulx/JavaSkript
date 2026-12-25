package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.TestPlugin;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compiles every shipped example, several at a time like a batch load does. */
class BundledExamplesTest {

  @Test
  void everyExampleCompiles(@TempDir Path temp) throws Exception {
    File[] examples =
        new File("src/main/resources/examples").listFiles((dir, name) -> name.endsWith(".java"));
    assertTrue(examples.length > 30, "the examples were not found");
    ScriptCompiler compiler = new ScriptCompiler(TestPlugin.create(temp.toFile()));

    Map<String, List<CompileError>> failures = new TreeMap<>();
    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      Map<String, Future<CompileResult>> results = new TreeMap<>();
      for (File example : examples) {
        String source = Files.readString(example.toPath());
        if (source.contains("@dependency")) {
          continue; // needs a download
        }
        results.put(
            example.getName(),
            pool.submit(() -> compiler.compileQuietly(example.getName(), source, List.of())));
      }
      for (Map.Entry<String, Future<CompileResult>> entry : results.entrySet()) {
        if (!entry.getValue().get().success()) {
          failures.put(entry.getKey(), new ArrayList<>(entry.getValue().get().errors()));
        }
      }
    } finally {
      pool.shutdownNow();
    }

    assertEquals(Map.of(), failures);
  }
}
