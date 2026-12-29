package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutoImportsTest {

  @TempDir Path temp;
  private ScriptCompiler compiler;

  @BeforeEach
  void setUp() {
    compiler = new ScriptCompiler(TestPlugin.create(temp.toFile()));
  }

  private CompileResult compile(String source) {
    return compiler.compileQuietly("Test.java", source, List.of());
  }

  private void assertCompiles(String source) {
    assertEquals(List.of(), compile(source).errors());
  }

  @Test
  void commonTypesNeedNoImport() {
    assertCompiles(
        """
        @FoliaSupport
        public class Test extends Script implements Listener {
          Map<UUID, List<ItemStack>> items = new ConcurrentHashMap<>();
          Component text = Component.text("a", NamedTextColor.RED);
          Duration wait = Duration.ofSeconds(1);
          @EventHandler
          public void onJoin(PlayerJoinEvent e) { Bukkit.broadcast(text); }
          @EventHandler
          public void onChat(io.papermc.paper.event.player.AsyncChatEvent e) {}
          public void onChat2(AsyncChatEvent e) {}
        }
        """);
  }

  @Test
  void namesTheScriptExplainsItselfAreLeftAlone() {
    // Its own type, also when it is nested or declared after its use
    assertCompiles(
        """
        public class Test {
          Menu menu = new Menu(1);
          Item item = new Item();
          record Menu(int x) {}
        }
        class Item {}
        """);
    // An explicit import of a name that would be imported from somewhere else
    assertCompiles("import java.awt.Color; public class Test { Color c = new Color(1, 2, 3, 4); }");
    // Wildcards, of packages and of nested types
    assertCompiles("import java.awt.*; public class Test { Color c = new Color(1, 2, 3, 4); }");
    assertCompiles(
        "import java.util.Map.*; public class Test { Entry<String, String> e; List<String> l; }");
    // A type inherited from a superclass
    assertCompiles(
        """
        public class Test extends Base { Player p = new Player(5); }
        class Base { static class Player { Player(int x) {} } }
        """);
  }

  @Test
  void aPackageDeclarationStaysFirst() {
    assertCompiles("// note\npackage my.scripts; public class Test { List<String> names; }");
    assertCompiles("\uFEFFpublic class Test { List<String> names; }");
  }

  @Test
  void errorsKeepTheirLineAndText() {
    CompileError first =
        compile("public class Test { List<String> l; int x = \"a\"; }").errors().get(0);
    assertEquals(1, first.line());
    assertFalse(first.sourceLine().contains("import"), first.sourceLine());
    assertEquals(
        "\"a\"",
        first
            .sourceLine()
            .substring(first.marker().indexOf('^'), first.marker().lastIndexOf('^') + 1));

    List<CompileError> later =
        compile("public class Test {\n  List<String> l;\n  int x = \"a\";\n}").errors();
    assertEquals(3, later.get(0).line());
  }

  @Test
  void anUnknownNameIsStillAnError() {
    List<CompileError> errors = compile("public class Test { Strnig s; }").errors();
    assertTrue(errors.get(0).message().contains("Strnig"));
  }

  @Test
  void newerClassesOfPaperNeedNoImport() {
    assertCompiles(
        """
        public class Test extends Script {
          Object[] used = {
            DataComponentTypes.GLIDER, RegistryKey.ENCHANTMENT, EnchantmentKeys.SHARPNESS,
            RegistryAccess.class, Dialog.class, DialogBase.class, ActionButton.class,
            DialogAction.class, DialogBody.class, Equippable.class, ParticleBuilder.class,
            Goal.class, GoalKey.class, PlayerProfile.class, TeleportFlag.class, BlockPosition.class,
            BukkitRunnable.class, Scoreboard.class, DisplaySlot.SIDEBAR, DamageSource.class,
            YamlConfiguration.class, ChatRenderer.class, Commands.class, Placeholder.class,
            Key.key("a:b"), Audience.class, LootTable.class, ArmorTrim.class, BlockProjectileSource.class
          };
          void profile(Player player) {
            PlayerProfile profile = player.getPlayerProfile();
            profile.hasTextures();
          }
        }
        """);
  }

  @Test
  void aVectorIsTheOneOfBukkitUnlessItIsAList() {
    assertCompiles(
        "public class Test { void up(Player p) { p.setVelocity(new Vector(0, 1, 0)); } }");
    assertCompiles(
        "public class Test { Vector<String> names = new Vector<>(); { names.add(\"a\"); } }");
    assertCompiles(
        "import java.util.*; public class Test { Vector names = new Vector(); { names.add(1); } }");
  }
}
