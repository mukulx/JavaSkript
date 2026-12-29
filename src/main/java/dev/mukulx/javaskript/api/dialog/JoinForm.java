package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.api.gui.ItemBuilder;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.dialog.Dialog;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * A {@link Form} for someone who has not joined yet, made with {@link JoiningPlayer#form}.
 *
 * <pre>{@code
 * visitor.form("<gold>Welcome")
 *     .textField("nick", "Nickname")
 *     .toggle("rules", "I accept the rules", false)
 *     .button("Join", answers -> {
 *       if (answers.bool("rules")) visitor.allow();
 *       else answers.retry("<red>Please accept the rules");
 *     })
 *     .open();
 * }</pre>
 *
 * <p>It works like a normal form with one difference: a button that neither lets the player in, nor
 * disconnects them, nor opens another screen shows the same form again. The last button and Esc
 * disconnect the player, unless {@link #back} or {@link #onClose} is set.
 */
public final class JoinForm {

  // Some of these name groups of blocks, items or damage, which the game gets later
  private static final List<DataComponentType> USES =
      List.of(
          DataComponentTypes.BLOCKS_ATTACKS,
          DataComponentTypes.CAN_BREAK,
          DataComponentTypes.CAN_PLACE_ON,
          DataComponentTypes.CONSUMABLE,
          DataComponentTypes.DAMAGE_RESISTANT,
          DataComponentTypes.DEATH_PROTECTION,
          DataComponentTypes.EQUIPPABLE,
          DataComponentTypes.JUKEBOX_PLAYABLE,
          DataComponentTypes.REPAIRABLE,
          DataComponentTypes.TOOL,
          DataComponentTypes.USE_REMAINDER);

  private final JoiningPlayer visitor;
  private final Form form;
  private final View view;
  private boolean closeTextSet;
  private JoinForm back;
  private Runnable onClose;

  JoinForm(JoiningPlayer visitor, Form form) {
    this.visitor = visitor;
    this.form = form.closeText("Leave");
    this.view = new View();
  }

  // ==========================================
  // Text and pictures
  // ==========================================

  public JoinForm text(String text) {
    form.text(text);
    return this;
  }

  public JoinForm text(Component text) {
    form.text(text);
    return this;
  }

  /** Text made again each time the form is shown. */
  public JoinForm text(Supplier<String> text) {
    form.text(nobody -> text.get());
    return this;
  }

  /** An item, drawn as in the inventory, with text beside it. */
  public JoinForm item(Material material, String text) {
    form.item(material, text);
    return this;
  }

  /**
   * The game does not know enchantments yet at this point, so the item only glows. What the item
   * can do is left out as well, as nobody can use it here.
   */
  public JoinForm item(ItemStack item, String text) {
    ItemStack shown = item;
    if (USES.stream().anyMatch(item::isDataOverridden)) {
      shown = item.clone();
      USES.forEach(shown::resetData);
    }
    if (!item.getEnchantments().isEmpty()) {
      shown = shown.clone();
      shown.removeEnchantments();
      shown.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
    }
    form.item(shown, text);
    return this;
  }

  public JoinForm item(ItemBuilder item, String text) {
    return item(item.build(), text);
  }

  // ==========================================
  // Inputs
  // ==========================================

  public JoinForm textField(String key, String label) {
    form.textField(key, label);
    return this;
  }

  public JoinForm textField(String key, String label, String initial) {
    form.textField(key, label, initial);
    return this;
  }

  public JoinForm textField(String key, String label, String initial, int maxLength) {
    form.textField(key, label, initial, maxLength);
    return this;
  }

  /** A field with several lines. */
  public JoinForm textArea(String key, String label, String initial, int maxLength) {
    form.textArea(key, label, initial, maxLength);
    return this;
  }

  /** A checkbox. */
  public JoinForm toggle(String key, String label, boolean initial) {
    form.toggle(key, label, initial);
    return this;
  }

  /** A slider for whole numbers. */
  public JoinForm slider(String key, String label, int min, int max, int initial) {
    form.slider(key, label, min, max, initial);
    return this;
  }

  public JoinForm slider(
      String key, String label, double min, double max, double initial, double step) {
    form.slider(key, label, min, max, initial, step);
    return this;
  }

  /** A button that goes through the options. The first one is chosen at the start. */
  public JoinForm choice(String key, String label, String... options) {
    form.choice(key, label, options);
    return this;
  }

  /**
   * @param options what {@link Answers#text} returns, and the text shown for it
   * @param initial the one chosen at the start
   */
  public JoinForm choice(String key, String label, Map<String, String> options, String initial) {
    form.choice(key, label, options, initial);
    return this;
  }

  // ==========================================
  // Buttons
  // ==========================================

  public JoinForm button(String text, Runnable click) {
    return button(null, text, click);
  }

  /** A button that also gets what the player filled in. */
  public JoinForm button(String text, Consumer<Answers> click) {
    return button(null, text, click);
  }

  /**
   * A button with a picture.
   *
   * @param icon a {@link Material}, {@link ItemStack} or icon name
   */
  public JoinForm button(Object icon, String text, Runnable click) {
    return button(icon, text, (Answers answers) -> click.run());
  }

  public JoinForm button(Object icon, String text, Consumer<Answers> click) {
    form.button(icon, text, (nobody, answers) -> click.accept(answers));
    return this;
  }

  /** A button that opens a web page. The game asks the player first. */
  public JoinForm link(String text, String url) {
    form.link(text, url);
    return this;
  }

  /** A button that copies something. */
  public JoinForm copy(String text, String value) {
    form.copy(text, value);
    return this;
  }

  /** One button for each element, on several pages if there are many. */
  public <T> JoinForm list(
      Collection<T> elements, Function<? super T, String> text, Consumer<T> click) {
    return list(() -> elements, element -> null, text, click);
  }

  /** One button with a picture for each element, on several pages if there are many. */
  public <T> JoinForm list(
      Collection<T> elements,
      Function<? super T, ?> icon,
      Function<? super T, String> text,
      Consumer<T> click) {
    return list(() -> elements, icon, text, click);
  }

  /** One button for each element. The elements are fetched again each time the form is shown. */
  public <T> JoinForm list(
      Supplier<? extends Collection<T>> elements,
      Function<? super T, ?> icon,
      Function<? super T, String> text,
      Consumer<T> click) {
    form.list(elements, icon, text, (nobody, element) -> click.accept(element));
    return this;
  }

  // ==========================================
  // Look and behavior
  // ==========================================

  /** Buttons in a row. Chosen automatically if not set. */
  public JoinForm columns(int columns) {
    form.columns(columns);
    return this;
  }

  /** Width of the buttons (1-1024). It is 150 if not set. */
  public JoinForm buttonWidth(int width) {
    form.buttonWidth(width);
    return this;
  }

  /** The text of the last button, which is "Leave" or "Back" if not set. */
  public JoinForm closeText(String text) {
    form.closeText(text);
    closeTextSet = true;
    return this;
  }

  /** The last button and Esc go to another form, which still has what was typed there. */
  public JoinForm back(JoinForm form) {
    this.back = form;
    if (!closeTextSet) {
      this.form.closeText(form != null ? "Back" : "Leave");
    }
    return this;
  }

  /** What the last button and Esc do instead of disconnecting the player. */
  public JoinForm onClose(Runnable handler) {
    this.onClose = handler;
    return this;
  }

  /** Do not let the player leave with Esc. */
  public JoinForm noEscape() {
    form.noEscape();
    return this;
  }

  /** Show the form. It still has what was typed if it was open before. */
  public void open() {
    visitor.display(view, null);
  }

  /** The form in the window of the visitor. */
  private final class View extends FormScreen implements JoiningPlayer.Screen {

    View() {
      super(JoinForm.this.form);
    }

    @Override
    public Dialog render(Component notice, IntFunction<Key> key) {
      return render(null, notice, key);
    }

    @Override
    public void clicked(int button, io.papermc.paper.dialog.DialogResponseView view) {
      click(button, view);
    }

    @Override
    void press(Form.Button button, Answers answers) {
      visitor.keep(typed);
      button.click().accept(null, answers);
      if (answers.retryMessage() != null) {
        visitor.retry(answers.retryMessage());
      }
    }

    @Override
    void leave() {
      if (onClose != null) {
        onClose.run();
      } else if (back == null) {
        visitor.leave();
      }
      if (back != null) {
        back.open();
      }
    }

    @Override
    void turned() {
      visitor.display(this, null);
    }
  }
}
