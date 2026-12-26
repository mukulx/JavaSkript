package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

/** What one player sees of a {@link Form}. */
final class FormView {

  private final Form form;
  private final Player player;
  private final Map<String, Object> typed = new HashMap<>();
  private final List<Consumer<Answers>> clicks = new ArrayList<>();
  private int page;

  FormView(Form form, Player player) {
    this.form = form;
    this.player = player;
  }

  Form form() {
    return form;
  }

  /**
   * Show the form, with new buttons each time so that a late second click does nothing.
   *
   * @param notice a message on top, or null
   */
  void show(Component notice) {
    clicks.clear();
    int id = FormViews.nextId();

    List<Form.Button> all = form.buttons(player);
    int pages = Math.max(1, (all.size() + Form.PAGE_SIZE - 1) / Form.PAGE_SIZE);
    page = Math.clamp(page, 0, pages - 1);
    List<ActionButton> buttons = new ArrayList<>();
    int first = page * Form.PAGE_SIZE;
    for (Form.Button button : all.subList(first, Math.min(all.size(), first + Form.PAGE_SIZE))) {
      DialogAction action =
          button.action() != null
              ? button.action()
              : bind(id, answers -> run("a form button", button.click(), answers));
      buttons.add(button(button.label(), button.tooltip(), action));
    }
    if (pages > 1) {
      // Both are always there, so they do not move under the mouse
      buttons.add(button(Component.text("« Previous"), null, bind(id, a -> turn(pages, -1))));
      buttons.add(button(Component.text("Next »"), null, bind(id, a -> turn(pages, 1))));
    }
    ActionButton close =
        button(form.closeLabel(), null, bind(id, answers -> run("closing a form", leave(), null)));

    List<DialogInput> inputs = new ArrayList<>();
    for (Form.Input input : form.inputs()) {
      inputs.add(input.show().apply(typed.getOrDefault(input.key(), input.initial())));
    }
    DialogBase base =
        DialogBase.builder(form.title())
            .canCloseWithEscape(form.canEscape())
            .pause(false)
            // The window stays until the next one replaces it, so the mouse does not jump
            .afterAction(DialogBase.DialogAfterAction.NONE)
            .body(body(notice, pages))
            .inputs(inputs)
            .build();
    int columns = Math.max(pages > 1 ? 2 : 1, form.columnsFor(all.size()));
    DialogType type =
        buttons.isEmpty()
            ? DialogType.notice(close)
            : DialogType.multiAction(buttons).exitAction(close).columns(columns).build();
    Dialog dialog = Dialog.create(factory -> factory.empty().base(base).type(type));
    FormViews.opened(player, this, id);
    player.showDialog(dialog);
  }

  /** Neighboring lines become one block, as the game leaves a wide gap between two. */
  private List<DialogBody> body(Component notice, int pages) {
    List<Object> parts = new ArrayList<>();
    if (notice != null) {
      parts.add(notice);
    }
    parts.addAll(form.content(player));
    if (pages > 1) {
      parts.add(Component.text("Page " + (page + 1) + " of " + pages));
    }
    List<DialogBody> body = new ArrayList<>();
    Component block = null;
    for (Object part : parts) {
      if (part instanceof Component line) {
        block =
            block == null
                ? line
                : Component.text().append(block).appendNewline().append(line).build();
        continue;
      }
      if (block != null) {
        body.add(DialogBody.plainMessage(block, Form.TEXT_WIDTH));
        block = null;
      }
      body.add((DialogBody) part);
    }
    if (block != null) {
      body.add(DialogBody.plainMessage(block, Form.TEXT_WIDTH));
    }
    return body;
  }

  private ActionButton button(Component label, Component tooltip, DialogAction action) {
    return ActionButton.create(label, tooltip, form.buttonWidth(), action);
  }

  private DialogAction bind(int id, Consumer<Answers> click) {
    clicks.add(click);
    return DialogAction.customClick(FormViews.key(id, clicks.size() - 1), null);
  }

  /** A button was clicked. Runs on the thread of the player. */
  void click(int button, DialogResponseView view) {
    if (button < 0 || button >= clicks.size()) {
      return;
    }
    for (Form.Input input : form.inputs()) {
      typed.put(input.key(), input.answer(view));
    }
    clicks.get(button).accept(new Answers(Map.copyOf(typed)));
  }

  private void turn(int pages, int by) {
    page = Math.floorMod(page + by, pages);
    try {
      show(null);
    } catch (Throwable t) {
      fail("turning a page", t);
    }
  }

  private BiConsumer<Player, Answers> leave() {
    return (who, answers) -> {
      if (form.closeHandler() != null) {
        form.closeHandler().accept(who);
      }
      if (form.back() != null) {
        form.back().accept(who);
      }
    };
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
