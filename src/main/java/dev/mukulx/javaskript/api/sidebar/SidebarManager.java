package dev.mukulx.javaskript.api.sidebar;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Decides which sidebar each player sees and sends only what changed. */
public final class SidebarManager implements Listener {

  /** The client's side of a sidebar. */
  interface Screen {
    void open(Player player, Component title) throws ReflectiveOperationException;

    void title(Player player, Component title) throws ReflectiveOperationException;

    void line(Player player, int index, Component text) throws ReflectiveOperationException;

    void removeLine(Player player, int index) throws ReflectiveOperationException;

    void close(Player player) throws ReflectiveOperationException;
  }

  /** One player's sidebars, the visible one last, and what their client shows at the moment. */
  private static final class View {
    final Player player;
    final List<Sidebar> sidebars = new ArrayList<>();
    Component title;
    List<Component> lines = List.of();

    View(Player player) {
      this.player = player;
    }
  }

  private final JavaSkriptPlugin plugin;
  private final Screen screen;
  private final Map<UUID, View> views = new ConcurrentHashMap<>();
  private final List<Sidebar> known = new CopyOnWriteArrayList<>();
  private volatile boolean unsupported;
  private boolean ticking;
  private long tick;

  public SidebarManager(JavaSkriptPlugin plugin) {
    this(plugin, new SidebarPackets());
  }

  SidebarManager(JavaSkriptPlugin plugin, Screen screen) {
    this.plugin = plugin;
    this.screen = screen;
  }

  void show(Sidebar sidebar, Player player) {
    start(sidebar);
    if (!player.isOnline()) {
      return;
    }
    View view = views.computeIfAbsent(player.getUniqueId(), id -> new View(player));
    synchronized (view) {
      view.sidebars.remove(sidebar);
      view.sidebars.add(sidebar);
    }
    refresh(view);
  }

  void showToAll(Sidebar sidebar) {
    start(sidebar);
    for (Player player : Bukkit.getOnlinePlayers()) {
      show(sidebar, player);
    }
  }

  void hide(Sidebar sidebar, Player player) {
    View view = views.get(player.getUniqueId());
    if (view != null) {
      hide(sidebar, view);
    }
  }

  void hideFromAll(Sidebar sidebar) {
    views.values().forEach(view -> hide(sidebar, view));
  }

  private void hide(Sidebar sidebar, View view) {
    synchronized (view) {
      if (!view.sidebars.remove(sidebar)) {
        return;
      }
      if (view.sidebars.isEmpty()) {
        // At once: the plugin may be shutting down, and then no task runs anymore
        close(view);
        return;
      }
    }
    refresh(view);
  }

  boolean has(Sidebar sidebar, Player player) {
    View view = views.get(player.getUniqueId());
    if (view == null) {
      return false;
    }
    synchronized (view) {
      return view.sidebars.contains(sidebar);
    }
  }

  void update(Sidebar sidebar, Player player) {
    View view = views.get(player.getUniqueId());
    if (view != null && visible(view) == sidebar) {
      refresh(view);
    }
  }

  void updateAll(Sidebar sidebar) {
    for (View view : views.values()) {
      if (visible(view) == sidebar) {
        refresh(view);
      }
    }
  }

  void forget(Sidebar sidebar) {
    known.remove(sidebar);
  }

  private synchronized void start(Sidebar sidebar) {
    if (!known.contains(sidebar)) {
      known.add(sidebar);
    }
    if (!ticking) {
      ticking = true;
      ServerUtil.runTimerSync(plugin, this::tick, 1, 1);
    }
  }

  private void tick() {
    tick++;
    for (Sidebar sidebar : known) {
      if (tick % sidebar.interval() == 0) {
        updateAll(sidebar);
      }
    }
  }

  private static Sidebar visible(View view) {
    synchronized (view) {
      return view.sidebars.isEmpty() ? null : view.sidebars.get(view.sidebars.size() - 1);
    }
  }

  /** Draw on the player's own thread, where a script may read anything about the player. */
  private void refresh(View view) {
    if (plugin.isEnabled() && !unsupported) {
      ServerUtil.runForPlayer(plugin, view.player, () -> draw(view));
    }
  }

  void draw(View view) {
    Sidebar sidebar = visible(view);
    if (sidebar == null) {
      return;
    }
    Component title;
    List<Component> lines;
    try {
      title = sidebar.titleFor(view.player);
      lines = sidebar.linesFor(view.player);
      sidebar.working();
    } catch (Throwable t) {
      if (sidebar.startFailing()) {
        ScriptErrorFormatter.log(plugin, sidebar.scriptKey(), "a sidebar", t);
      }
      return;
    }

    synchronized (view) {
      if (visible(view) != sidebar || views.get(view.player.getUniqueId()) != view) {
        return; // hidden or replaced while the script was writing it
      }
      try {
        if (view.title == null) {
          screen.open(view.player, title);
        } else if (!view.title.equals(title)) {
          screen.title(view.player, title);
        }
        view.title = title;
        for (int i = 0; i < lines.size(); i++) {
          if (i >= view.lines.size() || !view.lines.get(i).equals(lines.get(i))) {
            screen.line(view.player, i, lines.get(i));
          }
        }
        for (int i = lines.size(); i < view.lines.size(); i++) {
          screen.removeLine(view.player, i);
        }
        view.lines = lines;
      } catch (ReflectiveOperationException | LinkageError e) {
        fail(e);
      }
    }
  }

  private void close(View view) {
    if (view.title == null) {
      return;
    }
    view.title = null;
    view.lines = List.of();
    try {
      screen.close(view.player);
    } catch (ReflectiveOperationException | LinkageError e) {
      fail(e);
    }
  }

  private void fail(Throwable error) {
    if (!unsupported) {
      unsupported = true;
      plugin.getLogger().log(Level.SEVERE, "Sidebars do not work on this server version", error);
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onJoin(PlayerJoinEvent event) {
    for (Sidebar sidebar : known) {
      if (sidebar.isForNewPlayers(event.getPlayer())) {
        show(sidebar, event.getPlayer());
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onQuit(PlayerQuitEvent event) {
    views.remove(event.getPlayer().getUniqueId());
  }
}
