package dev.mukulx.javaskript.api.gui;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/**
 * A chest menu in a few lines. It finds its own size, adds pages when a list is too long, and shows
 * every player their own view.
 *
 * <pre>{@code
 * Menu.of("<gold>Shop")
 *     .add(Material.DIAMOND, "<aqua>Diamond\n<gray>100 coins", player -> buy(player))
 *     .border(Material.GRAY_STAINED_GLASS_PANE)
 *     .open(player);
 * }</pre>
 *
 * <p>Item text may use MiniMessage or {@code &} colors; lines after the first are the lore. Icons
 * may be an {@link ItemStack}, an {@link ItemBuilder} or a {@link Material}.
 */
public final class Menu {

  private static final int MAX_ROWS = 6;

  /** One item, made again for each player and each refresh. */
  record Entry(Function<Player, ?> icon, BiConsumer<Player, ClickType> click) {}

  private final Component title;
  private final int minRows;
  private final Map<Integer, Entry> fixed = new TreeMap<>();
  private final List<Function<Player, List<Entry>>> content = new ArrayList<>();
  // What the script passed in, to find out which script a menu belongs to
  private final List<Object> callbacks = new ArrayList<>();
  private ItemStack border;
  private ItemStack fill;
  private Consumer<Player> back;
  private Consumer<Player> onClose;
  private int refreshTicks;

  private Menu(Component title, int minRows) {
    if (minRows < 0 || minRows > MAX_ROWS) {
      throw new IllegalArgumentException("Rows must be between 1 and 6");
    }
    this.title = title != null ? title : Component.empty();
    this.minRows = minRows;
  }

  /** A menu that is as large as its items need. */
  public static Menu of(String title) {
    return new Menu(TextUtil.parse(title), 0);
  }

  /** A menu with at least this many rows (1-6). */
  public static Menu of(String title, int rows) {
    return new Menu(TextUtil.parse(title), Math.max(1, rows));
  }

  public static Menu of(Component title, int rows) {
    return new Menu(title, Math.max(1, rows));
  }

  // ==========================================
  // Items in a fixed slot
  // ==========================================

  public Menu item(int slot, Material material, String text) {
    return item(slot, icon(material, text));
  }

  public Menu item(int slot, Material material, String text, Consumer<Player> click) {
    return item(slot, icon(material, text), click);
  }

  public Menu item(int slot, Object icon) {
    return set(slot, constant(icon), null);
  }

  public Menu item(int slot, Object icon, Consumer<Player> click) {
    return set(slot, constant(icon), simple(click));
  }

  /** An item with a handler that tells left, right and shift clicks apart. */
  public Menu item(int slot, Object icon, BiConsumer<Player, ClickType> click) {
    return set(slot, constant(icon), keep(click));
  }

  /** An item made for the player who looks at it, and made again on every refresh and click. */
  public Menu live(int slot, Function<Player, ?> icon) {
    return set(slot, keep(icon), null);
  }

  public Menu live(int slot, Function<Player, ?> icon, Consumer<Player> click) {
    return set(slot, keep(icon), simple(click));
  }

  // ==========================================
  // Items in the next free slot
  // ==========================================

  public Menu add(Material material, String text) {
    return add(icon(material, text));
  }

  public Menu add(Material material, String text, Consumer<Player> click) {
    return add(icon(material, text), click);
  }

  public Menu add(Object icon) {
    return append(new Entry(constant(icon), null));
  }

  public Menu add(Object icon, Consumer<Player> click) {
    return append(new Entry(constant(icon), simple(click)));
  }

  /** One item for each element, e.g. {@code list(Bukkit.getOnlinePlayers(), ItemBuilder::skull)} */
  public <T> Menu list(Collection<T> elements, Function<? super T, ?> icon) {
    return list(elements, icon, null);
  }

  /** One item for each element. The collection is read again on every refresh. */
  public <T> Menu list(
      Collection<T> elements, Function<? super T, ?> icon, BiConsumer<Player, ? super T> click) {
    return list(() -> elements, icon, click);
  }

  /** One item for each element. The elements are fetched again on every refresh. */
  public <T> Menu list(
      Supplier<? extends Collection<T>> elements,
      Function<? super T, ?> icon,
      BiConsumer<Player, ? super T> click) {
    keep(elements);
    keep(icon);
    keep(click);
    content.add(
        viewer -> {
          List<Entry> entries = new ArrayList<>();
          for (T element : elements.get()) {
            entries.add(
                new Entry(
                    player -> icon.apply(element),
                    click != null ? (player, type) -> click.accept(player, element) : null));
          }
          return entries;
        });
    return this;
  }

  // ==========================================
  // Look and behavior
  // ==========================================

  /** Frame the menu. */
  public Menu border(Material material) {
    this.border = blank(material);
    return this;
  }

  /** Put this in every slot that is still empty. */
  public Menu fill(Material material) {
    this.fill = blank(material);
    return this;
  }

  /** Update live items and lists every few ticks (20 = one second) while the menu is open. */
  public Menu refresh(int ticks) {
    this.refreshTicks = Math.max(1, ticks);
    return this;
  }

  /** Show an arrow that opens another menu. */
  public Menu back(Menu menu) {
    // Its callbacks count as well: this menu must not outlive the script of the other one
    callbacks.add(menu);
    this.back = menu::open;
    return this;
  }

  public Menu back(Consumer<Player> open) {
    this.back = keep(open);
    return this;
  }

  /** Runs when the player closes the menu, not when a click opens another one. */
  public Menu onClose(Consumer<Player> handler) {
    this.onClose = keep(handler);
    return this;
  }

  /** Open the menu for a player. May be called from any thread. */
  public void open(Player player) {
    if (player != null) {
      ServerUtil.runNowForPlayer(JavaSkriptPlugin.getInstance(), player, () -> view(player).show());
    }
  }

  /** A menu for one player, large enough for what that player will see. */
  MenuView view(Player player) {
    return new MenuView(this, player, rows(entries(player).size()));
  }

  // ==========================================
  // Layout
  // ==========================================

  List<Entry> entries(Player viewer) {
    List<Entry> entries = new ArrayList<>();
    for (Function<Player, List<Entry>> part : content) {
      entries.addAll(part.apply(viewer));
    }
    return entries;
  }

  int rows(int entries) {
    int rows = Math.max(1, minRows);
    if (!fixed.isEmpty()) {
      rows = Math.max(rows, Collections.max(fixed.keySet()) / 9 + 1);
    }
    boolean growing = minRows == 0;
    if (growing && border != null) {
      rows = Math.max(3, rows);
    }
    while (rows < MAX_ROWS) {
      int space = contentSlots(rows, back != null).size();
      boolean fits = space >= entries;
      // With a chosen size the rest goes to other pages, as long as anything fits on one
      if (fits || (!growing && !contentSlots(rows, true).isEmpty())) {
        break;
      }
      rows++;
    }
    return back != null && border == null ? Math.max(2, rows) : rows;
  }

  /**
   * The slots that are filled one after another.
   *
   * @param navigation whether the last row is needed for arrows
   */
  List<Integer> contentSlots(int rows, boolean navigation) {
    List<Integer> slots = new ArrayList<>();
    for (int slot = 0; slot < rows * 9; slot++) {
      int row = slot / 9;
      int column = slot % 9;
      boolean edge = row == 0 || row == rows - 1 || column == 0 || column == 8;
      boolean taken = border != null ? edge : navigation && row == rows - 1;
      if (!taken && !fixed.containsKey(slot)) {
        slots.add(slot);
      }
    }
    return slots;
  }

  Component title() {
    return title;
  }

  Map<Integer, Entry> fixed() {
    return fixed;
  }

  ItemStack border() {
    return border;
  }

  ItemStack fill() {
    return fill;
  }

  Consumer<Player> back() {
    return back;
  }

  Consumer<Player> closeHandler() {
    return onClose;
  }

  int refreshTicks() {
    return refreshTicks;
  }

  boolean hasCallbacksFrom(ClassLoader loader) {
    return hasCallbacksFrom(loader, new HashSet<>());
  }

  // Two menus may lead back to each other, so each is looked at once
  private boolean hasCallbacksFrom(ClassLoader loader, Set<Menu> seen) {
    if (!seen.add(this)) {
      return false;
    }
    for (Object callback : callbacks) {
      if (callback instanceof Menu menu
          ? menu.hasCallbacksFrom(loader, seen)
          : callback.getClass().getClassLoader() == loader) {
        return true;
      }
    }
    return false;
  }

  // ==========================================
  // Icons
  // ==========================================

  static ItemStack toItem(Object icon) {
    if (icon == null || icon instanceof ItemStack) {
      return (ItemStack) icon;
    }
    if (icon instanceof ItemBuilder builder) {
      return builder.build();
    }
    if (icon instanceof Material material) {
      return material.isAir() ? null : new ItemStack(material);
    }
    throw new IllegalArgumentException(
        "A menu icon must be an ItemStack, ItemBuilder or Material, not "
            + icon.getClass().getName());
  }

  /** An item named by the first line of the text, with the other lines as lore. */
  public static ItemBuilder icon(Material material, String text) {
    String[] lines = (text != null ? text : "").split("\n");
    ItemBuilder item = ItemBuilder.of(material).name(lines[0]).hideAll();
    for (int i = 1; i < lines.length; i++) {
      item.appendLore(lines[i]);
    }
    return item;
  }

  private static ItemStack blank(Material material) {
    return material != null ? ItemBuilder.of(material).name(" ").build() : null;
  }

  private static Function<Player, ?> constant(Object icon) {
    ItemStack item = toItem(icon);
    return viewer -> item;
  }

  private Menu set(int slot, Function<Player, ?> icon, BiConsumer<Player, ClickType> click) {
    if (slot < 0 || slot >= MAX_ROWS * 9) {
      throw new IllegalArgumentException("Slot must be between 0 and 53: " + slot);
    }
    fixed.put(slot, new Entry(icon, click));
    return this;
  }

  private Menu append(Entry entry) {
    content.add(viewer -> List.of(entry));
    return this;
  }

  private BiConsumer<Player, ClickType> simple(Consumer<Player> click) {
    keep(click);
    return click != null ? (player, type) -> click.accept(player) : null;
  }

  private <T> T keep(T callback) {
    if (callback != null) {
      callbacks.add(callback);
    }
    return callback;
  }
}
