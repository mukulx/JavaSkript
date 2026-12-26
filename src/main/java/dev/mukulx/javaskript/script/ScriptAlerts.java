package dev.mukulx.javaskript.script;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.compiler.CompileError;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Shows script errors to admins in the game, so they do not have to look at the console. */
public final class ScriptAlerts implements Listener {

  private static final String PERMISSION = "javaskript.admin";
  private static final int MAX_LISTED = 3;
  private static final long REPEAT_NANOS = TimeUnit.SECONDS.toNanos(60);

  private final JavaSkriptPlugin plugin;
  private final Map<String, List<CompileError>> broken = new ConcurrentHashMap<>();
  private final Map<String, Long> recent = new ConcurrentHashMap<>();

  ScriptAlerts(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
  }

  private boolean isEnabled() {
    return plugin.getConfig().getBoolean("scripts.error-alerts", true);
  }

  /** Remember a script that does not compile, for admins who join later. */
  void failed(String scriptKey, List<CompileError> errors) {
    broken.put(scriptKey, List.copyOf(errors));
  }

  /** The script is loaded again, or gone. */
  public void forget(String scriptKey) {
    broken.remove(scriptKey);
  }

  /** Tell admins what became of a script that was saved while the server runs. */
  public void hotReloaded(String scriptKey, ScriptLoadResult result) {
    if (!isEnabled()) {
      return;
    }
    if (result.status() == ScriptLoadResult.Status.LOADED) {
      Component text = Component.text("Reloaded " + scriptKey, NamedTextColor.GREEN);
      admins().forEach(player -> player.sendActionBar(text));
    } else if (result.status() == ScriptLoadResult.Status.FAILED && !result.errors().isEmpty()) {
      Component text = describe(scriptKey, result.errors());
      admins().forEach(player -> player.sendMessage(text));
    }
  }

  /**
   * Tell admins about an error in a running script. The same one is repeated once a minute at most.
   *
   * @param line the line in the script, or 0 if unknown
   */
  public void crashed(String scriptKey, int line, String message) {
    if (!isEnabled()) {
      return;
    }
    long now = System.nanoTime();
    recent.values().removeIf(time -> now - time > REPEAT_NANOS);
    if (recent.putIfAbsent(scriptKey + ':' + line, now) != null) {
      return;
    }
    Component text = line(scriptKey, line, message, null);
    admins().forEach(player -> player.sendMessage(text));
  }

  /** The errors of one script as chat text: hover for the code, click to copy. */
  public static Component describe(String scriptKey, List<CompileError> errors) {
    TextComponent.Builder text = Component.text();
    for (int i = 0; i < Math.min(errors.size(), MAX_LISTED); i++) {
      if (i > 0) {
        text.appendNewline();
      }
      CompileError error = errors.get(i);
      text.append(line(scriptKey, error.line(), error.message(), code(error)));
    }
    if (errors.size() > MAX_LISTED) {
      text.appendNewline()
          .append(
              Component.text(
                  "  and " + (errors.size() - MAX_LISTED) + " more, see console",
                  NamedTextColor.GRAY));
    }
    return text.build();
  }

  private static Component line(String scriptKey, int line, String message, Component code) {
    String place = scriptKey + (line > 0 ? ":" + line : "");
    Component hover = Component.text(line > 0 ? "Line " + line : scriptKey, NamedTextColor.GRAY);
    if (code != null) {
      hover = hover.appendNewline().append(code);
    }
    hover = hover.appendNewline().append(Component.text("Click to copy", NamedTextColor.DARK_GRAY));
    return Component.text("✘ ", NamedTextColor.DARK_RED)
        .append(Component.text(place + " ", NamedTextColor.RED))
        .append(Component.text(message, NamedTextColor.GRAY))
        .hoverEvent(hover)
        .clickEvent(ClickEvent.copyToClipboard(place + " " + message));
  }

  /** The source line with the wrong part underlined, as chat has no fixed-width font for carets. */
  private static Component code(CompileError error) {
    String source = error.sourceLine();
    int from = Math.min(Math.max(0, error.marker().indexOf('^')), source.length());
    int to = Math.min(Math.max(from, error.marker().lastIndexOf('^') + 1), source.length());
    return Component.text(source.substring(0, from).stripLeading(), NamedTextColor.WHITE)
        .append(
            Component.text(
                source.substring(from, to), NamedTextColor.RED, TextDecoration.UNDERLINED))
        .append(Component.text(source.substring(to)));
  }

  private static List<Player> admins() {
    return Bukkit.getOnlinePlayers().stream()
        .filter(player -> player.hasPermission(PERMISSION))
        .<Player>map(player -> player)
        .toList();
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onJoin(PlayerJoinEvent event) {
    if (broken.isEmpty() || !isEnabled() || !event.getPlayer().hasPermission(PERMISSION)) {
      return;
    }
    Map<String, List<CompileError>> scripts = new TreeMap<>(broken);
    event
        .getPlayer()
        .sendMessage(
            Component.text(
                scripts.size() == 1
                    ? "A script does not compile:"
                    : scripts.size() + " scripts do not compile:",
                NamedTextColor.RED));
    scripts.entrySet().stream()
        .limit(5)
        .forEach(
            script -> event.getPlayer().sendMessage(describe(script.getKey(), script.getValue())));
  }
}
