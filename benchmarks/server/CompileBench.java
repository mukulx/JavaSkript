// Measures compiling, loading, reloading and unloading on a real server, and whether unloaded
// scripts leave memory. Loads the scripts in scripts/bench-load, or the bundled examples.

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptManager;
import dev.mukulx.javaskript.script.compiler.ScriptCompiler;
import java.lang.ref.WeakReference;

@FoliaSupport
public class CompileBench extends Script {

  @Override
  public void onEnable() {
    later(40, this::measure);
  }

  private void report(String name, long nanos, int amount) {
    Bukkit.getLogger()
        .info(
            String.format(
                Locale.ROOT, "BENCH %-34s %14.2f ms", name, nanos / 1_000_000.0 / amount));
  }

  private long median(int rounds, Runnable work) {
    long[] times = new long[rounds];
    for (int i = 0; i < rounds; i++) {
      long start = System.nanoTime();
      work.run();
      times[i] = System.nanoTime() - start;
    }
    Arrays.sort(times);
    return times[rounds / 2];
  }

  private void measure() {
    try {
      run();
    } catch (Exception e) {
      Bukkit.getLogger().warning("BENCH failed: " + e);
      Bukkit.getLogger().info("BENCH done");
    }
  }

  private void run() throws IOException {
    JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
    ScriptManager manager = plugin.getScriptManager();
    File examples = new File(manager.getScriptsFolder(), "examples");
    List<ScriptCompiler.Source> sources = new ArrayList<>();
    for (File file : manager.findScripts(examples)) {
      sources.add(new ScriptCompiler.Source(manager.getScriptKey(file), Files.readString(file.toPath())));
    }
    ScriptCompiler compiler = new ScriptCompiler(plugin);
    ScriptCompiler.Source small =
        new ScriptCompiler.Source(
            "Small.java", "public class Small extends Script { public void onEnable() {} }");
    ScriptCompiler.Source wildcard =
        new ScriptCompiler.Source(
            "Wild.java",
            "import org.bukkit.event.player.*; import java.util.*;"
                + " public class Wild extends Script { public void onEnable() {"
                + " on(PlayerJoinEvent.class, e -> { List<String> l = new ArrayList<>(); }); } }");

    long start = System.nanoTime();
    compiler.compileAll(small.name(), small.code());
    report("first compile", System.nanoTime() - start, 1);
    median(150, () -> compiler.compileAll(small.name(), small.code()));
    report("compile a small script", median(61, () -> compiler.compileAll(small.name(), small.code())), 1);
    report(
        "compile with wildcard imports",
        median(61, () -> compiler.compileAll(wildcard.name(), wildcard.code())),
        1);
    report(
        "compile " + sources.size() + " examples one by one",
        median(3, () -> sources.forEach(each -> compiler.compileAll(each.name(), each.code()))),
        1);
    List<ScriptCompiler.Source> independent = List.copyOf(ScriptCompiler.independent(sources));
    report(
        "compile " + independent.size() + " examples together",
        median(3, () -> compiler.compileTogether(independent, List.of())),
        1);
    report(
        "find independent scripts",
        median(9, () -> ScriptCompiler.independent(sources)),
        1);
    report(
        "fingerprint",
        median(5, () -> sources.forEach(e -> compiler.fingerprint(e.name(), e.code(), List.of()))),
        sources.size());

    File folder = new File(manager.getScriptsFolder(), "bench-load");
    folder.mkdirs();
    List<File> files = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      File file = new File(folder, "Load" + i + ".java");
      Files.writeString(
          file.toPath(),
          "public class Load"
              + i
              + " extends Script implements Listener { byte[] big = new byte[100000];"
              + " public void onEnable() { command(\"load" + i + "\", p -> send(p, \"hi\"));"
              + " on(PlayerJoinEvent.class, e -> send(e.getPlayer(), \"hi\"));"
              + " every(20, () -> big[0]++); cooldowns.set(UUID.randomUUID(), \"a\", 5000); }"
              + " @EventHandler public void quit(PlayerQuitEvent e) { big[1]++; } }");
      files.add(file);
    }
    start = System.nanoTime();
    manager.loadDirectory(folder);
    report("load 100 scripts, not compiled", System.nanoTime() - start, 1);
    List<WeakReference<Object>> old = new ArrayList<>();
    for (File file : files) {
      old.add(new WeakReference<>(manager.getScript(manager.getScriptKey(file)).getInstance()));
    }
    report("unload 100 scripts", median(1, () -> manager.unloadDirectory("bench-load")), 1);
    report("load 100 scripts, compiled", median(1, () -> manager.loadDirectory(folder)), 1);
    report("reload 100 scripts", median(7, () -> manager.reloadDirectory(folder)), 1);
    report("list all script names", median(9, manager::getAllScriptKeys), 1);
    manager.unloadDirectory("bench-load");
    for (File file : files) {
      file.delete();
    }
    folder.delete();
    // Not at once: the server drops cancelled tasks on its next ticks
    later(
        60,
        () -> {
          for (int i = 0; i < 5; i++) {
            System.gc();
          }
          long left = old.stream().filter(each -> each.get() != null).count();
          Bukkit.getLogger().info("BENCH unloaded scripts still in memory: " + left + " of 100");
          Bukkit.getLogger().info("BENCH done");
        });
  }
}
