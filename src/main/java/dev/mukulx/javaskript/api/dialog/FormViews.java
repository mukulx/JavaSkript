package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Knows which {@link Form} each player has open and passes clicks to it.
 *
 * <p>Buttons only carry the number of their window. Nothing is kept for a window that was replaced
 * or closed, and a client cannot click a button it was not shown.
 */
public final class FormViews implements Listener {

  private static final String NAMESPACE = "javaskript";
  private static final String PATH = "form/";

  private static final AtomicInteger IDS = new AtomicInteger();
  private static final Map<UUID, Window> OPEN = new ConcurrentHashMap<>();

  /** An open window. The view is null for a dialog that was not made with a form. */
  private record Window(FormView view, int id) {}

  static int nextId() {
    return IDS.incrementAndGet();
  }

  static Key key(int id, int button) {
    return Key.key(NAMESPACE, PATH + id + '/' + button);
  }

  static void opened(Player player, FormView view, int id) {
    OPEN.put(player.getUniqueId(), new Window(view, id));
  }

  /** Another dialog replaces the form of a player. */
  public static void replaced(Player player) {
    opened(player, null, 0);
  }

  static boolean hasWindow(Player player) {
    return OPEN.containsKey(player.getUniqueId());
  }

  /** Close whatever dialog a player has open. */
  public static void close(Player player) {
    // Remembered as replaced, so that a form does not close what a script opens after this
    replaced(player);
    player.closeDialog();
  }

  /** Close the forms whose handlers belong to an unloading script. */
  public static void closeFormsOf(ClassLoader scriptLoader) {
    OPEN.forEach(
        (uuid, window) -> {
          if (window.view() != null
              && window.view().form().hasCallbacksFrom(scriptLoader)
              && OPEN.remove(uuid, window)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
              player.closeDialog();
            }
          }
        });
  }

  /** Close every form, when the plugin stops. */
  public static void closeAll() {
    OPEN.forEach(
        (uuid, window) -> {
          Player player = window.view() != null ? Bukkit.getPlayer(uuid) : null;
          if (player != null) {
            player.closeDialog();
          }
        });
    OPEN.clear();
  }

  @EventHandler
  public void onClick(PlayerCustomClickEvent event) {
    Key key = event.getIdentifier();
    if (!key.namespace().equals(NAMESPACE)
        || !key.value().startsWith(PATH)
        || !(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
      return;
    }
    int id;
    int button;
    try {
      String[] parts = key.value().substring(PATH.length()).split("/");
      id = Integer.parseInt(parts[0]);
      button = Integer.parseInt(parts[1]);
    } catch (RuntimeException e) {
      return; // Not from one of our buttons
    }
    Player player = connection.getPlayer();
    DialogResponseView answers = event.getDialogResponseView();
    ServerUtil.runNowForPlayer(
        JavaSkriptPlugin.getInstance(), player, () -> click(player, id, button, answers));
  }

  private static void click(Player player, int id, int button, DialogResponseView answers) {
    Window window = OPEN.get(player.getUniqueId());
    if (window != null
        && window.view() != null
        && window.id() == id
        && OPEN.remove(player.getUniqueId(), window)) {
      window.view().click(button, answers);
    }
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    OPEN.remove(event.getPlayer().getUniqueId());
  }
}
