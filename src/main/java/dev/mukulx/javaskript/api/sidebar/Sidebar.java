package dev.mukulx.javaskript.api.sidebar;

import dev.mukulx.javaskript.util.TextUtil;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Text on the right side of the screen, written for each player and updated once a second.
 *
 * <pre>{@code
 * sidebars.create("<gold>My Server", player -> List.of(
 *     "Kills: " + PlayerData.of(player).getInt("kills"),
 *     "Online: " + Bukkit.getOnlinePlayers().size())).showAll();
 * }</pre>
 *
 * <p>A player sees the sidebar that was shown last. When it is hidden, the one before returns.
 */
public final class Sidebar {

  /** The most lines the client can show. */
  public static final int MAX_LINES = 15;

  private final SidebarManager manager;
  private final String scriptKey;
  private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();
  private volatile Function<Player, String> title;
  private volatile Function<Player, List<String>> lines = player -> List.of();
  private volatile int interval = 20;
  private volatile boolean everyone;
  private volatile boolean removed;
  private volatile boolean failing;

  Sidebar(SidebarManager manager, String scriptKey, String title) {
    this.manager = manager;
    this.scriptKey = scriptKey;
    this.title = player -> title;
  }

  public Sidebar title(String title) {
    return title(player -> title);
  }

  /** A title made for each player. */
  public Sidebar title(Function<Player, String> title) {
    this.title = title;
    return this;
  }

  public Sidebar lines(String... lines) {
    List<String> fixed = List.copyOf(Arrays.asList(lines));
    return lines(player -> fixed);
  }

  /** Lines made for each player, top to bottom. Empty text is an empty line. */
  public Sidebar lines(Function<Player, List<String>> lines) {
    this.lines = lines;
    return this;
  }

  /** How often to update, in ticks. The default is 20, once a second. */
  public Sidebar every(int ticks) {
    this.interval = Math.max(1, ticks);
    return this;
  }

  public Sidebar show(Player player) {
    if (!removed) {
      hidden.remove(player.getUniqueId());
      manager.show(this, player);
    }
    return this;
  }

  /** Show it to everyone who is online, and to everyone who joins later. */
  public Sidebar showAll() {
    if (!removed) {
      hidden.clear();
      everyone = true;
      manager.showToAll(this);
    }
    return this;
  }

  /** Hide it from a player, also after {@link #showAll}, until it is shown to them again. */
  public Sidebar hide(Player player) {
    hidden.add(player.getUniqueId());
    manager.hide(this, player);
    return this;
  }

  /** Switch it on or off for a player. Returns whether they see it now. */
  public boolean toggle(Player player) {
    if (manager.has(this, player)) {
      hide(player);
      return false;
    }
    show(player);
    return true;
  }

  public Sidebar hideAll() {
    everyone = false;
    manager.hideFromAll(this);
    return this;
  }

  /** Update now instead of at the next interval. */
  public Sidebar update() {
    manager.updateAll(this);
    return this;
  }

  public Sidebar update(Player player) {
    manager.update(this, player);
    return this;
  }

  /** Hide it from everyone for good. */
  public void remove() {
    removed = true;
    hideAll();
    manager.forget(this);
  }

  boolean isRemoved() {
    return removed;
  }

  boolean isForNewPlayers(Player player) {
    return everyone && !hidden.contains(player.getUniqueId());
  }

  int interval() {
    return interval;
  }

  String scriptKey() {
    return scriptKey;
  }

  Component titleFor(Player player) {
    return TextUtil.parse(title.apply(player));
  }

  List<Component> linesFor(Player player) {
    List<String> text = lines.apply(player);
    return text.stream().limit(MAX_LINES).map(TextUtil::parse).toList();
  }

  /** Whether an error should be reported: only the first one until it works again. */
  boolean startFailing() {
    boolean first = !failing;
    failing = true;
    return first;
  }

  void working() {
    failing = false;
  }
}
