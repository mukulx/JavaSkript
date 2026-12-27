package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ServerLibrariesTest {

  @TempDir Path temp;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer",
        "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer",
        "org.joml.Vector3f",
        "org.joml.Quaternionf",
        "com.mojang.brigadier.CommandDispatcher",
        "org.slf4j.Logger",
        "it.unimi.dsi.fastutil.ints.IntList"
      })
  void scriptsCanUseTheLibrariesOfTheServer(String type) {
    ScriptCompiler compiler = new ScriptCompiler(TestPlugin.create(temp.toFile()));
    assertNotNull(
        compiler.compileAll(
            "Test.java",
            "import " + type + "; public class Test { Class<?> t = " + type + ".class; }"));
  }

  @Test
  void alsoWhenCompiledTogetherOrOnlyNeededByTheServersApi() {
    ScriptCompiler compiler = new ScriptCompiler(TestPlugin.create(temp.toFile()));
    var scripts =
        List.of(
            new ScriptCompiler.Source(
                "Turn.java",
                "public class Turn { Object a(ItemDisplay d) {"
                    + " return d.getTransformation().getScale().mul(2f); } }"),
            new ScriptCompiler.Source(
                "Wild.java",
                "import org.joml.*; public class Wild { Vector3f v = new Vector3f(); }"),
            new ScriptCompiler.Source("Plain.java", "public class Plain { List<String> l; }"));
    assertNotNull(compiler.compileTogether(scripts, List.of()));
    for (var script : scripts) {
      assertNotNull(compiler.compileAll(script.name(), script.code()));
    }
    assertNull(
        compiler.compileAll(
            "Bad.java", "import org.joml.Nothing; public class Bad { Nothing n; }"));
  }
}
