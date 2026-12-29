package dev.mukulx.javaskript.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.script.compiler.ScriptCompiler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafeTextInScriptsTest {

  @TempDir Path temp;

  private void assertCompiles(String source) {
    ScriptCompiler compiler = new ScriptCompiler(TestPlugin.create(temp.toFile()));
    assertEquals(List.of(), compiler.compileQuietly("Test.java", source, List.of()).errors());
  }

  @Test
  void theNewMethodsLeaveOlderScriptsAlone() {
    // A script's own methods of the same names, and send as a method reference
    assertCompiles(
        """
        public class Test extends Script {
          private String safe(String text) { return text.replace("<", ""); }
          private void send(Player player, String text, int times) {}
          public void onEnable() {
            command("a", player -> {
              send(player, "a " + safe("b"));
              send(player, "a", 2);
              chat.prompt(player, "?", this::send);
              ask(player, "?", this::broadcast);
              ask(player, "?", text -> broadcast(text));
            });
          }
        }
        """);
  }

  @Test
  void theScriptOfTheBotCheckCompiles() throws Exception {
    assertCompiles(Files.readString(Path.of("benchmarks/bot/scripts/SafeTestScript.java")));
  }
}
