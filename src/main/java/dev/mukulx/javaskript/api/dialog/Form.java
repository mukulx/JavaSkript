package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.Icon;
import dev.mukulx.javaskript.api.gui.ItemBuilder;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * A window with text, pictures, inputs and buttons in a few lines.
 *
 * <pre>{@code
 * Form.of("<gold>Settings")
 *     .textField("nick", "Nickname")
 *     .toggle("pvp", "PvP", true)
 *     .button(Material.LIME_DYE, "Save", (player, answers) -> save(player, answers.text("nick")))
 *     .open(player);
 * }</pre>
 *
 * <p>Text may use MiniMessage or {@code &} colors and icons such as {@code <icon:diamond>}. Lines
 * of a button after the first are shown when the mouse is over it. A button closes the window
 * unless it opens another one.
 */
public final class Form {

  static final int TEXT_WIDTH = 300;
  static final int PAGE_SIZE = 12;

  private static final Pattern KEY = Pattern.compile("\\w+");

  /** A button. Either {@code click} or {@code action}, which the game handles itself, is set. */
  record Button(
      Component label, Component tooltip, BiConsumer<Player, Answers> click, DialogAction action) {}

  /** An input that can be shown again with what was typed. */
  record Input(
      String key,
      Object initial,
      Function<Object, DialogInput> show,
      Function<DialogResponseView, Object> read) {

    /** What the client sent, or the start value if it sent nothing usable. */
    Object answer(DialogResponseView view) {
      Object value = view != null ? read.apply(view) : null;
      return value != null ? value : initial;
    }
  }

  private final Component title;
  private final List<Function<Player, Object>> content = new ArrayList<>();
  private final Map<String, Input> inputs = new LinkedHashMap<>();
  private final List<Function<Player, List<Button>>> buttons = new ArrayList<>();
  // What the script passed in, to find out which script a form belongs to
  private final List<Object> callbacks = new ArrayList<>();
  private Component closeLabel;
  private Consumer<Player> back;
  private Consumer<Player> onClose;
  private boolean keepOpen;
  private boolean escape = true;
  private int columns;
  private int buttonWidth = 150;

  private Form(Component title) {
    this.title = title;
  }

  public static Form of(String title) {
    return new Form(TextUtil.parse(title));
  }

  public static Form of(Component title) {
    return new Form(title != null ? title : Component.empty());
  }

  // ==========================================
  // Text and pictures
  // ==========================================

  public Form text(String text) {
    return text(TextUtil.parse(text));
  }

  public Form text(Component text) {
    content.add(viewer -> text);
    return this;
  }

  /** Text made for the player who looks at it, each time the form is shown. */
  public Form text(Function<Player, String> text) {
    keep(text);
    content.add(viewer -> TextUtil.parse(text.apply(viewer)));
    return this;
  }

  /** An item, drawn as in the inventory, with text beside it. */
  public Form item(Material material, String text) {
    return item(new ItemStack(material), text);
  }

  /** An item with text beside it. Its name and lore are shown when the mouse is over it. */
  public Form item(ItemStack item, String text) {
    DialogBody body =
        DialogBody.item(
            item.clone(),
            text != null ? DialogBody.plainMessage(TextUtil.parse(text), TEXT_WIDTH - 40) : null,
            true,
            item.hasItemMeta(),
            16,
            16);
    content.add(viewer -> body);
    return this;
  }

  public Form item(ItemBuilder item, String text) {
    return item(item.build(), text);
  }

  // ==========================================
  // Inputs
  // ==========================================

  public Form textField(String key, String label) {
    return textField(key, label, "", 256);
  }

  public Form textField(String key, String label, String initial) {
    return textField(key, label, initial, 256);
  }

  public Form textField(String key, String label, String initial, int maxLength) {
    return text(key, label, initial, maxLength, null);
  }

  /** A field with several lines. */
  public Form textArea(String key, String label, String initial, int maxLength) {
    return text(key, label, initial, maxLength, TextDialogInput.MultilineOptions.create(null, 80));
  }

  private Form text(
      String key,
      String label,
      String initial,
      int maxLength,
      TextDialogInput.MultilineOptions lines) {
    if (maxLength < 1) {
      throw new IllegalArgumentException("The length must be at least 1");
    }
    Component name = TextUtil.parse(label);
    return input(
        new Input(
            key,
            cut(initial != null ? initial : "", maxLength),
            value ->
                DialogInput.text(key, name)
                    .labelVisible(label != null && !label.isBlank())
                    .width(TEXT_WIDTH)
                    .initial((String) value)
                    .maxLength(maxLength)
                    .multiline(lines)
                    .build(),
            view -> cut(view.getText(key), maxLength)));
  }

  /** A checkbox. */
  public Form toggle(String key, String label, boolean initial) {
    Component name = TextUtil.parse(label);
    return input(
        new Input(
            key,
            initial,
            value -> DialogInput.bool(key, name).initial((Boolean) value).build(),
            view -> view.getBoolean(key)));
  }

  /** A slider for whole numbers. */
  public Form slider(String key, String label, int min, int max, int initial) {
    return slider(key, label, min, max, initial, 1);
  }

  public Form slider(
      String key, String label, double min, double max, double initial, double step) {
    if (!(min < max) || !(step > 0)) {
      throw new IllegalArgumentException(
          "A slider needs a smaller first number and a step above 0: " + key);
    }
    Component name = TextUtil.parse(label);
    return input(
        new Input(
            key,
            Math.clamp(initial, min, max),
            value ->
                DialogInput.numberRange(key, name, (float) min, (float) max)
                    .width(TEXT_WIDTH)
                    .initial(((Double) value).floatValue())
                    .step((float) step)
                    .build(),
            view -> {
              Float value = view.getFloat(key);
              return value != null && Float.isFinite(value) ? snap(value, min, max, step) : null;
            }));
  }

  /** A button that goes through the options. The first one is chosen at the start. */
  public Form choice(String key, String label, String... options) {
    Map<String, String> named = new LinkedHashMap<>();
    for (String option : options) {
      named.put(option, option);
    }
    return choice(key, label, named, options.length > 0 ? options[0] : null);
  }

  /**
   * A button that goes through the options.
   *
   * @param options what {@link Answers#text} returns, and the text shown for it
   * @param initial the one chosen at the start
   */
  public Form choice(String key, String label, Map<String, String> options, String initial) {
    if (options.isEmpty()) {
      throw new IllegalArgumentException("A choice needs at least one option: " + key);
    }
    Component name = TextUtil.parse(label);
    Map<String, Component> shown = new LinkedHashMap<>();
    options.forEach((id, text) -> shown.put(id, TextUtil.parse(text)));
    return input(
        new Input(
            key,
            shown.containsKey(initial) ? initial : shown.keySet().iterator().next(),
            value -> {
              List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
              shown.forEach(
                  (id, text) ->
                      entries.add(
                          SingleOptionDialogInput.OptionEntry.create(id, text, id.equals(value))));
              return DialogInput.singleOption(key, name, entries)
                  .labelVisible(label != null && !label.isBlank())
                  .width(TEXT_WIDTH)
                  .build();
            },
            view -> {
              String id = view.getText(key);
              return id != null && shown.containsKey(id) ? id : null;
            }));
  }

  private Form input(Input input) {
    if (!KEY.matcher(input.key()).matches()) {
      throw new IllegalArgumentException(
          "Use only letters, numbers and _ to name an input: " + input.key());
    }
    if (inputs.putIfAbsent(input.key(), input) != null) {
      throw new IllegalArgumentException("Two inputs are named " + input.key());
    }
    return this;
  }

  // ==========================================
  // Buttons
  // ==========================================

  public Form button(String text, Consumer<Player> click) {
    return button(null, text, click);
  }

  /** A button that also gets what the player filled in. */
  public Form button(String text, BiConsumer<Player, Answers> click) {
    return button(null, text, click);
  }

  /**
   * A button with a picture.
   *
   * @param icon a {@link Material}, {@link ItemStack}, player or icon name
   */
  public Form button(Object icon, String text, Consumer<Player> click) {
    keep(click);
    return add(label(icon, text, (player, answers) -> click.accept(player), null));
  }

  public Form button(Object icon, String text, BiConsumer<Player, Answers> click) {
    return add(label(icon, text, keep(click), null));
  }

  /** A button that opens a web page. The game asks the player first. */
  public Form link(String text, String url) {
    return add(label(null, text, null, DialogAction.staticAction(ClickEvent.openUrl(url))));
  }

  /** A button that copies something. */
  public Form copy(String text, String value) {
    return add(
        label(null, text, null, DialogAction.staticAction(ClickEvent.copyToClipboard(value))));
  }

  /** A button that closes the form and runs a command as the player. */
  public Form command(String text, String command) {
    String line = command.startsWith("/") ? command.substring(1) : command;
    return button(
        text,
        (Player player) -> {
          // Closed first, as the command may open a window that is not ours
          FormViews.close(player);
          player.performCommand(line);
        });
  }

  /** One button for each element, on several pages if there are many. */
  public <T> Form list(
      Collection<T> elements, Function<? super T, String> text, BiConsumer<Player, T> click) {
    return list(() -> elements, element -> null, text, click);
  }

  /** One button with a picture for each element, on several pages if there are many. */
  public <T> Form list(
      Collection<T> elements,
      Function<? super T, ?> icon,
      Function<? super T, String> text,
      BiConsumer<Player, T> click) {
    return list(() -> elements, icon, text, click);
  }

  /** One button for each element. The elements are fetched again each time the form is shown. */
  public <T> Form list(
      Supplier<? extends Collection<T>> elements,
      Function<? super T, ?> icon,
      Function<? super T, String> text,
      BiConsumer<Player, T> click) {
    keep(elements);
    keep(icon);
    keep(text);
    keep(click);
    buttons.add(
        viewer -> {
          List<Button> made = new ArrayList<>();
          for (T element : elements.get()) {
            made.add(
                label(
                    icon.apply(element),
                    text.apply(element),
                    (player, answers) -> click.accept(player, element),
                    null));
          }
          return made;
        });
    return this;
  }

  private Form add(Button button) {
    buttons.add(viewer -> List.of(button));
    return this;
  }

  private static Button label(
      Object icon, String text, BiConsumer<Player, Answers> click, DialogAction action) {
    String[] lines = (text != null ? text : "").split("\n", 2);
    Component label = TextUtil.parse(lines[0]);
    if (icon != null) {
      label =
          Component.text().append(Icon.from(icon)).append(Component.space()).append(label).build();
    }
    return new Button(label, lines.length > 1 ? TextUtil.parse(lines[1]) : null, click, action);
  }

  // ==========================================
  // Look and behavior
  // ==========================================

  /** Buttons in a row. Chosen automatically if not set. */
  public Form columns(int columns) {
    this.columns = Math.max(1, columns);
    return this;
  }

  /** Width of the buttons (1-1024). It is 150 if not set. */
  public Form buttonWidth(int width) {
    this.buttonWidth = Math.clamp(width, 1, 1024);
    return this;
  }

  /** The text of the last button, which is "Close" or "Back" if not set. */
  public Form closeText(String text) {
    this.closeLabel = TextUtil.parse(text);
    return this;
  }

  /** The last button and Esc go to another form. */
  public Form back(Form form) {
    // Its callbacks count as well: this form must not outlive the script of the other one
    callbacks.add(form);
    this.back = form::open;
    return this;
  }

  public Form back(Consumer<Player> open) {
    this.back = keep(open);
    return this;
  }

  /** Runs when the player leaves with the last button or Esc. */
  public Form onClose(Consumer<Player> handler) {
    this.onClose = keep(handler);
    return this;
  }

  /** Show the form again after a button was clicked, with fresh text and what was filled in. */
  public Form keepOpen() {
    this.keepOpen = true;
    return this;
  }

  /** Do not let the player leave with Esc. */
  public Form noEscape() {
    this.escape = false;
    return this;
  }

  /**
   * Close the form when the script of this callback unloads. Only needed for a callback that is
   * called by another one, as the form knows those it was given itself.
   */
  public Form ownedBy(Object callback) {
    keep(callback);
    return this;
  }

  /** Open the form for a player. May be called from any thread. */
  public void open(Player player) {
    if (player != null) {
      ServerUtil.runNowForPlayer(
          JavaSkriptPlugin.getInstance(), player, () -> new FormView(this, player).show(null));
    }
  }

  // ==========================================
  // For the view
  // ==========================================

  Component title() {
    return title;
  }

  List<Object> content(Player viewer) {
    List<Object> parts = new ArrayList<>();
    content.forEach(part -> parts.add(part.apply(viewer)));
    return parts;
  }

  Collection<Input> inputs() {
    return inputs.values();
  }

  List<Button> buttons(Player viewer) {
    List<Button> all = new ArrayList<>();
    buttons.forEach(part -> all.addAll(part.apply(viewer)));
    return all;
  }

  Component closeLabel() {
    return closeLabel != null ? closeLabel : Component.text(back != null ? "Back" : "Close");
  }

  Consumer<Player> back() {
    return back;
  }

  Consumer<Player> closeHandler() {
    return onClose;
  }

  boolean staysOpen() {
    return keepOpen;
  }

  boolean canEscape() {
    return escape;
  }

  int columnsFor(int count) {
    return columns > 0 ? columns : count > 3 ? 2 : 1;
  }

  int buttonWidth() {
    return buttonWidth;
  }

  boolean hasCallbacksFrom(ClassLoader loader) {
    return hasCallbacksFrom(loader, new HashSet<>());
  }

  // Two forms may lead back to each other, so each is looked at once
  private boolean hasCallbacksFrom(ClassLoader loader, Set<Form> seen) {
    if (!seen.add(this)) {
      return false;
    }
    for (Object callback : callbacks) {
      if (callback instanceof Form form
          ? form.hasCallbacksFrom(loader, seen)
          : callback.getClass().getClassLoader() == loader) {
        return true;
      }
    }
    return false;
  }

  private <T> T keep(T callback) {
    if (callback != null) {
      callbacks.add(callback);
    }
    return callback;
  }

  private static String cut(String text, int length) {
    return text == null || text.length() <= length ? text : text.substring(0, length);
  }

  /** The slider position nearest to a value, without the small errors of a float. */
  private static double snap(double value, double min, double max, double step) {
    double steps = Math.round((value - min) / step);
    double exact = Math.round((min + steps * step) * 1e6) / 1e6;
    return Math.clamp(exact, min, max);
  }
}
