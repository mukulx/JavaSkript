package dev.mukulx.javaskript.api.dialog;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Asks players what scripts want to know before they join.
 *
 * <p>The server gives every connecting player a thread of its own for this, which waits here until
 * all scripts are done with them. The server thread only passes clicks on.
 */
public final class JoinDialogs implements Listener {

  private static final String NAMESPACE = "javaskript";
  private static final String PATH = "join/";
  private static final int LONGEST_LOADING_SECONDS = 60;

  private static final List<BeforeJoin> ASKED = new CopyOnWriteArrayList<>();
  private static final Map<PlayerConfigurationConnection, Visit> VISITS = new ConcurrentHashMap<>();
  private static final Map<UUID, Joined> JOINED = new ConcurrentHashMap<>();
  private static final ScheduledThreadPoolExecutor TIMER = timer();

  /** Someone who is connecting, and which script asks them now. */
  private static final class Visit {
    volatile JoiningPlayer now;
    volatile boolean stopped;
  }

  /** What is left of the screens when someone may join. */
  private record Joined(
      PlayerConfigurationConnection connection,
      Map<String, Map<String, Object>> answers,
      List<JoiningPlayer> visits) {}

  /** Texts that players see and errors for the console. */
  static class Messages {
    private final JavaSkriptPlugin plugin;

    Messages(JavaSkriptPlugin plugin) {
      this.plugin = plugin;
    }

    private Component text(String name, String fallback) {
      return plugin.getMessageManager() != null
          ? plugin.getMessageManager().get("before-join." + name, fallback)
          : TextUtil.parse(fallback);
    }

    Component timeout() {
      return text("timeout", "<red>You took too long. Please join again.</red>");
    }

    Component reload() {
      return text("reload", "<red>The server was updated just now. Please join again.</red>");
    }

    Component error() {
      return text("error", "<red>Something went wrong. Please join again.</red>");
    }

    Component tryAgain() {
      return text("try-again", "<red>Something went wrong. Please try again.</red>");
    }

    void failed(BeforeJoin asked, String where, Throwable error) {
      ScriptErrorFormatter.log(plugin, asked.script, where, error);
    }
  }

  private final Messages messages;
  private final BooleanSupplier loading;

  /**
   * @param loading whether scripts are being loaded or replaced right now
   */
  public JoinDialogs(JavaSkriptPlugin plugin, BooleanSupplier loading) {
    this(new Messages(plugin), loading);
  }

  JoinDialogs(Messages messages, BooleanSupplier loading) {
    this.messages = messages;
    this.loading = loading;
  }

  private static ScheduledThreadPoolExecutor timer() {
    ScheduledThreadPoolExecutor timer =
        new ScheduledThreadPoolExecutor(
            1,
            task -> {
              Thread thread = new Thread(task, "JavaSkript-JoinTimer");
              thread.setDaemon(true);
              return thread;
            });
    timer.setRemoveOnCancelPolicy(true);
    // No thread while nobody is asked anything
    timer.setKeepAliveTime(10, TimeUnit.SECONDS);
    timer.allowCoreThreadTimeOut(true);
    return timer;
  }

  // ==========================================
  // For scripts
  // ==========================================

  public static BeforeJoin add(String script, Consumer<JoiningPlayer> handler) {
    BeforeJoin asked = new BeforeJoin(script, handler);
    ASKED.add(asked);
    return asked;
  }

  static void remove(BeforeJoin asked) {
    asked.markRemoved();
    ASKED.remove(asked);
    for (Visit visit : VISITS.values()) {
      JoiningPlayer visitor = visit.now;
      if (visitor != null && visitor.asked() == asked) {
        visitor.stopForReload();
      }
    }
    // Someone who is about to join must not run code of a script that is gone
    JOINED.values().forEach(joined -> joined.visits().removeIf(done -> done.asked() == asked));
  }

  /** Stop everything a script asks. Whoever it is asking right now has to join again. */
  public static void removeAllOf(String script) {
    for (BeforeJoin asked : ASKED) {
      if (asked.script.equals(script)) {
        remove(asked);
      }
    }
  }

  /** Disconnect everyone who is being asked something, when the plugin stops. */
  public static void closeAll() {
    for (Visit visit : VISITS.values()) {
      visit.stopped = true;
      JoiningPlayer visitor = visit.now;
      if (visitor != null) {
        visitor.stopForReload();
      }
    }
    ASKED.forEach(JoinDialogs::remove);
    JOINED.clear();
  }

  /** What a player filled in for a script before they joined. */
  public static Answers answers(String script, Player player) {
    Joined joined = JOINED.get(player.getUniqueId());
    return new Answers(joined != null ? joined.answers().getOrDefault(script, Map.of()) : Map.of());
  }

  // ==========================================
  // Asking
  // ==========================================

  @EventHandler
  public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
    visit(event.getConnection());
  }

  void visit(PlayerConfigurationConnection connection) {
    Visit visit = new Visit();
    VISITS.put(connection, visit);
    try {
      Joined joined =
          new Joined(connection, new ConcurrentHashMap<>(), new CopyOnWriteArrayList<>());
      // Looked up again each time: a script may be reloaded while another one asks
      Set<BeforeJoin> done = Collections.newSetFromMap(new IdentityHashMap<>());
      boolean shown = false;
      BeforeJoin next;
      while ((next = next(done, connection)) != null && !visit.stopped) {
        done.add(next);
        JoiningPlayer visitor = new JoiningPlayer(next, connection, messages);
        visit.now = visitor;
        // Both may have changed before anyone could see this visitor
        if (next.removed() || visit.stopped) {
          visitor.stopForReload();
        }
        if (!ask(visitor)) {
          disconnect(connection, visitor.reason());
          return;
        }
        shown |= visitor.sawWindow();
        joined
            .answers()
            .computeIfAbsent(next.script, script -> new ConcurrentHashMap<>())
            .putAll(visitor.values());
        joined.visits().add(visitor);
      }
      visit.now = null;
      if (visit.stopped) {
        disconnect(connection, messages.reload());
        return;
      }
      if (shown) {
        connection.getAudience().closeDialog();
      }
      if (!done.isEmpty()) {
        JOINED.put(connection.getProfile().getId(), joined);
        if (!connection.isConnected()) {
          forget(connection.getProfile().getId()); // left in the meantime
        }
      }
    } finally {
      VISITS.remove(connection);
    }
  }

  private boolean ask(JoiningPlayer visitor) {
    BeforeJoin asked = visitor.asked();
    Future<?> timeout =
        TIMER.schedule(
            () -> {
              Component message = asked.timeoutMessage();
              visitor.stop(message != null ? message : messages.timeout());
            },
            asked.seconds(),
            TimeUnit.SECONDS);
    try {
      return visitor.ask();
    } finally {
      timeout.cancel(false);
    }
  }

  /** The next script to ask, or null. Waits while scripts are being loaded or replaced. */
  private BeforeJoin next(Set<BeforeJoin> done, PlayerConfigurationConnection connection) {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(LONGEST_LOADING_SECONDS);
    while (loading.getAsBoolean() && connection.isConnected() && System.nanoTime() < end) {
      pause();
    }
    BeforeJoin next = null;
    for (BeforeJoin asked : ASKED) {
      if (!done.contains(asked) && (next == null || asked.order() < next.order())) {
        next = asked;
      }
    }
    return next;
  }

  /** Disconnect and wait until that is done, as the player would go on to join otherwise. */
  private static void disconnect(PlayerConfigurationConnection connection, Component reason) {
    if (connection.isConnected()) {
      connection.disconnect(reason != null ? reason : Component.empty());
    }
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (connection.isConnected() && System.nanoTime() < end) {
      pause();
    }
  }

  private static void pause() {
    try {
      Thread.sleep(50);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while a player was joining", e);
    }
  }

  // ==========================================
  // Clicks
  // ==========================================

  static Key key(int window, int button) {
    return Key.key(NAMESPACE, PATH + window + '/' + button);
  }

  /** The window and button of a key, or null if it is not one of ours. */
  static int[] parse(Key key) {
    if (!key.namespace().equals(NAMESPACE) || !key.value().startsWith(PATH)) {
      return null;
    }
    try {
      String[] parts = key.value().substring(PATH.length()).split("/");
      return new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1])};
    } catch (RuntimeException e) {
      return null; // made up by the client
    }
  }

  @EventHandler
  public void onClick(PlayerCustomClickEvent event) {
    if (event.getCommonConnection() instanceof PlayerConfigurationConnection connection) {
      Visit visit = VISITS.get(connection);
      JoiningPlayer visitor = visit != null ? visit.now : null;
      int[] parts = visitor != null ? parse(event.getIdentifier()) : null;
      if (parts != null) {
        visitor.clicked(parts[0], parts[1], event.getDialogResponseView());
      }
    }
  }

  // ==========================================
  // After joining
  // ==========================================

  @EventHandler
  public void onJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    Joined joined = JOINED.get(player.getUniqueId());
    if (joined == null) {
      return;
    }
    List<JoiningPlayer> visits = new ArrayList<>(joined.visits());
    joined.visits().clear();
    for (JoiningPlayer visitor : visits) {
      for (Consumer<Player> action : visitor.joinActions()) {
        try {
          action.accept(player);
        } catch (Throwable t) {
          messages.failed(visitor.asked(), "onJoin", t);
        }
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onQuit(PlayerQuitEvent event) {
    JOINED.remove(event.getPlayer().getUniqueId());
  }

  /** Someone who left before they were in the world has no quit event. */
  @EventHandler
  public void onClose(PlayerConnectionCloseEvent event) {
    forget(event.getPlayerUniqueId());
  }

  private static void forget(UUID uuid) {
    // The same player may be connecting again already
    JOINED.computeIfPresent(
        uuid, (key, joined) -> joined.connection().isConnected() ? joined : null);
  }
}
