package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.dialog.Dialog;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

/** What one player sees of a {@link Form}. Everything runs on the thread of the player. */
final class FormView extends FormScreen {

  private final Player player;

  FormView(Form form, Player player) {
    super(form);
    this.player = player;
  }

  Form form() {
    return form;
  }

  /**
   * Show the form.
   *
   * @param notice a message on top, or null
   */
  void show(Component notice) {
    int id = FormViews.nextId();
    Dialog dialog = render(player, notice, button -> FormViews.key(id, button));
    FormViews.opened(player, this, id);
    player.showDialog(dialog);
  }

  @Override
  void press(Form.Button button, Answers answers) {
    run("a form button", button.click(), answers);
  }

  @Override
  void turned() {
    try {
      show(null);
    } catch (Throwable t) {
      fail("turning a page", t);
    }
  }

  @Override
  void leave() {
    run(
        "closing a form",
        (who, answers) -> {
          if (form.closeHandler() != null) {
            form.closeHandler().accept(who);
          }
          if (form.back() != null) {
            form.back().accept(who);
          }
        },
        null);
  }

  /** Run a handler, then show the form again or close it, unless the handler opened a window. */
  private void run(String where, BiConsumer<Player, Answers> handler, Answers answers) {
    Inventory before = player.getOpenInventory().getTopInventory();
    try {
      handler.accept(player, answers);
      if (FormViews.hasWindow(player) || !player.isOnline()) {
        return;
      }
      String retry = answers != null ? answers.retryMessage() : null;
      boolean menuOpened = !before.equals(player.getOpenInventory().getTopInventory());
      if (retry != null) {
        show(retry.isEmpty() ? null : TextUtil.parse(retry));
      } else if (answers != null && form.staysOpen() && !menuOpened) {
        show(null);
      } else {
        FormViews.close(player);
      }
    } catch (Throwable t) {
      fail(where, t);
    }
  }

  private void fail(String where, Throwable error) {
    if (!FormViews.hasWindow(player)) {
      FormViews.close(player);
    }
    ScriptErrorFormatter.log(JavaSkriptPlugin.getInstance(), where, error);
  }
}
