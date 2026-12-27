package dev.mukulx.javaskript.api.dialog;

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
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/** Draws a {@link Form} and remembers its page and what was typed. */
abstract class FormScreen {

  final Form form;
  final Map<String, Object> typed = new HashMap<>();
  private final List<Consumer<Answers>> clicks = new ArrayList<>();
  private int page;

  FormScreen(Form form) {
    this.form = form;
  }

  /** One of the buttons of the form was clicked. */
  abstract void press(Form.Button button, Answers answers);

  /** The last button or Esc. */
  abstract void leave();

  /** Show the other page. */
  abstract void turned();

  /**
   * Make the window, with new buttons each time so that a late second click does nothing.
   *
   * @param viewer who looks at it, or null before the player has joined
   * @param notice a message on top, or null
   * @param key names the button with this number
   */
  final Dialog render(Player viewer, Component notice, IntFunction<Key> key) {
    clicks.clear();

    List<Form.Button> all = form.buttons(viewer);
    int pages = Math.max(1, (all.size() + Form.PAGE_SIZE - 1) / Form.PAGE_SIZE);
    page = Math.clamp(page, 0, pages - 1);
    List<ActionButton> buttons = new ArrayList<>();
    int first = page * Form.PAGE_SIZE;
    for (Form.Button button : all.subList(first, Math.min(all.size(), first + Form.PAGE_SIZE))) {
      DialogAction action =
          button.action() != null ? button.action() : bind(key, answers -> press(button, answers));
      buttons.add(button(button.label(), button.tooltip(), action));
    }
    if (pages > 1) {
      // Both are always there, so they do not move under the mouse
      buttons.add(button(Component.text("« Previous"), null, bind(key, a -> turn(pages, -1))));
      buttons.add(button(Component.text("Next »"), null, bind(key, a -> turn(pages, 1))));
    }
    ActionButton close = button(form.closeLabel(), null, bind(key, answers -> leave()));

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
            .body(body(viewer, notice, pages))
            .inputs(inputs)
            .build();
    int columns = Math.max(pages > 1 ? 2 : 1, form.columnsFor(all.size()));
    DialogType type =
        buttons.isEmpty()
            ? DialogType.notice(close)
            : DialogType.multiAction(buttons).exitAction(close).columns(columns).build();
    return Dialog.create(factory -> factory.empty().base(base).type(type));
  }

  /** Neighboring lines become one block, as the game leaves a wide gap between two. */
  private List<DialogBody> body(Player viewer, Component notice, int pages) {
    List<Object> parts = new ArrayList<>();
    if (notice != null) {
      parts.add(notice);
    }
    parts.addAll(form.content(viewer));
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

  private DialogAction bind(IntFunction<Key> key, Consumer<Answers> click) {
    clicks.add(click);
    return DialogAction.customClick(key.apply(clicks.size() - 1), null);
  }

  /** The button with this number was clicked. */
  final void click(int button, DialogResponseView view) {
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
    turned();
  }
}
