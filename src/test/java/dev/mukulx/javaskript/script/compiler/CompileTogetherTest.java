package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.script.compiler.ScriptCompiler.Source;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CompileTogetherTest {

  private static final Source SHOP =
      new Source(
          "Shop.java",
          "public class Shop { record Item(String n) {} Runnable r = () -> new Item(\"a\"); }");
  private static final Source WARP =
      new Source("sub/Warp.java", "package demo; public class Warp { List<Player> players; }");

  @TempDir Path temp;
  private ScriptCompiler compiler;

  @BeforeEach
  void setUp() {
    compiler = new ScriptCompiler(TestPlugin.create(temp.resolve("with space").toFile()));
  }

  @Test
  void theResultIsTheSameAsCompilingAlone() {
    var together = compiler.compileTogether(List.of(SHOP, WARP), List.of());

    assertNotNull(together);
    for (Source source : List.of(SHOP, WARP)) {
      Map<String, byte[]> alone = compiler.compileAll(source.name(), source.code());
      assertEquals(alone.keySet(), together.get(source.name()).keySet());
      alone.forEach((name, code) -> assertArrayEquals(code, together.get(source.name()).get(name)));
    }
  }

  @Test
  void anErrorGivesUpOnTheGroup() {
    Source broken = new Source("Broken.java", "public class Broken { int x = ; }");
    assertNull(compiler.compileTogether(List.of(SHOP, broken), List.of()));
  }

  @Test
  void aScriptWhoseClassIsMentionedElsewhereIsNotIndependent() {
    Source mentions = new Source("Other.java", "public class Other { Shop shop; }");
    assertEquals(Set.of(mentions, WARP), ScriptCompiler.independent(List.of(SHOP, WARP, mentions)));
    // Names in comments and text do not count
    Source text = new Source("Text.java", "/* Shop */ public class Text { String s = \"Shop\"; }");
    assertEquals(Set.of(SHOP, text), ScriptCompiler.independent(List.of(SHOP, text)));
  }

  @Test
  void namesWithOtherLettersAreUnderstood() {
    Source cafe = new Source("Café.java", "public class Café {}");
    Source visits = new Source("Visits.java", "public class Visits { Café café; }");
    assertEquals(Set.of(cafe, SHOP), ScriptCompiler.independent(List.of(cafe, SHOP)));
    assertEquals(Set.of(visits), ScriptCompiler.independent(List.of(cafe, visits)));
  }
}
