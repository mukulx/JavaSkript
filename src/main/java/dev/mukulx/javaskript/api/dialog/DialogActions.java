package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.ServerUtil;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import java.time.Duration;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

/** Static factories for creating DialogActions with zero boilerplate. */
public final class DialogActions {

  private DialogActions() {}

  /** Runs a command template such as {@code "give $(player) diamond"}. */
  public static DialogAction commandTemplate(String template) {
    return DialogAction.commandTemplate(template);
  }

  /** Performs a static adventure {@link ClickEvent}. */
  public static DialogAction staticClick(ClickEvent clickEvent) {
    return DialogAction.staticAction(clickEvent);
  }

  public static DialogAction openUrl(String url) {
    return DialogAction.staticAction(ClickEvent.openUrl(url));
  }

  public static DialogAction runCommand(String command) {
    return DialogAction.staticAction(ClickEvent.runCommand(command));
  }

  public static DialogAction suggestCommand(String command) {
    return DialogAction.staticAction(ClickEvent.suggestCommand(command));
  }

  public static DialogAction copyToClipboard(String text) {
    return DialogAction.staticAction(ClickEvent.copyToClipboard(text));
  }

  /** Runs a server-side callback once. */
  public static DialogAction custom(DialogActionCallback callback) {
    return custom(callback, 1);
  }

  /** Runs a server-side callback with a Player-friendly lambda. */
  public static DialogAction playerCallback(PlayerCallback callback) {
    return once(
        (view, audience) -> {
          if (audience instanceof Player player && callback != null) {
            run(player, () -> callback.accept(view, player));
          } else {
            warnBeforeJoin(audience);
          }
        },
        callback);
  }

  /** Runs a server-side callback with a simple Consumer<Player>. */
  public static DialogAction playerAction(java.util.function.Consumer<Player> action) {
    return once(
        (view, audience) -> {
          if (audience instanceof Player player && action != null) {
            run(player, () -> action.accept(player));
          } else {
            warnBeforeJoin(audience);
          }
        },
        action);
  }

  /** Runs a server-side callback usable {@code uses} times. */
  public static DialogAction custom(DialogActionCallback callback, int uses) {
    return custom(callback, uses, ClickCallback.DEFAULT_LIFETIME);
  }

  /** Runs a server-side callback with a custom lifetime. */
  public static DialogAction custom(DialogActionCallback callback, int uses, Duration lifetime) {
    return tracked(callback, callback, uses, lifetime);
  }

  /**
   * @param code the function of the script that the callback runs
   */
  private static DialogAction tracked(
      DialogActionCallback callback, Object code, int uses, Duration lifetime) {
    return DialogAction.customClick(
        ScriptButtons.track(callback, code),
        ClickCallback.Options.builder().uses(uses).lifetime(lifetime).build());
  }

  private static DialogAction once(DialogActionCallback callback, Object code) {
    return tracked(callback, code, 1, ClickCallback.DEFAULT_LIFETIME);
  }

  /** Custom click identified by {@code Key}. */
  public static DialogAction identifier(Key id) {
    return DialogAction.customClick(id, null);
  }

  /** Custom click identified by {@code Key} with extra NBT. */
  public static DialogAction identifier(Key id, BinaryTagHolder additions) {
    return DialogAction.customClick(id, additions);
  }

  private static void warnBeforeJoin(Audience audience) {
    if (!(audience instanceof Player)) {
      JavaSkriptPlugin.getInstance()
          .getLogger()
          .warning(
              "A dialog button needs a Player, but they have not joined yet."
                  + " Make buttons for dialogs before joining with visitor.button(...)");
    }
  }

  /** Run a handler on the thread of the player and report its errors. */
  private static void run(Player player, Runnable handler) {
    JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
    ServerUtil.runNowForPlayer(
        plugin,
        player,
        () -> {
          try {
            handler.run();
          } catch (Throwable t) {
            ScriptErrorFormatter.log(plugin, "a dialog button", t);
          }
        });
  }

  @FunctionalInterface
  public interface PlayerCallback {
    void accept(io.papermc.paper.dialog.DialogResponseView response, Player player);
  }
}
