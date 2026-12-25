package dev.mukulx.javaskript.api.gui;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.ItemStack;

/** What one player sees of a {@link Menu}. */
final class MenuView extends GUI {

  private final Menu menu;
  private final Player player;
  private final Map<Integer, BiConsumer<Player, ClickType>> clicks = new HashMap<>();
  private int page;
  private boolean broken;

  MenuView(Menu menu, Player player, int rows) {
    super(menu.title(), rows);
    this.menu = menu;
    this.player = player;
  }

  void show() {
    render();
    open(player);
    if (menu.refreshTicks() > 0) {
      player
          .getScheduler()
          .runAtFixedRate(
              JavaSkriptPlugin.getInstance(),
              task -> {
                if (!isOpen()) {
                  task.cancel();
                } else {
                  update();
                }
              },
              null,
              menu.refreshTicks(),
              menu.refreshTicks());
    }
  }

  private boolean isOpen() {
    return GUIManager.getGUI(player) == this;
  }

  /** Draw again. A script error keeps the last picture and is reported once. */
  @Override
  public void update() {
    try {
      render();
      broken = false;
    } catch (Throwable t) {
      if (!broken) {
        broken = true;
        report("a menu refresh", t);
      }
    }
  }

  void render() {
    int size = getInventory().getSize();
    int rows = size / 9;
    ItemStack[] items = new ItemStack[size];
    Map<Integer, BiConsumer<Player, ClickType>> handlers = new HashMap<>();

    if (menu.border() != null) {
      for (int slot = 0; slot < size; slot++) {
        int column = slot % 9;
        if (slot < 9 || slot >= size - 9 || column == 0 || column == 8) {
          items[slot] = menu.border();
        }
      }
    }
    menu.fixed().forEach((slot, entry) -> place(items, handlers, slot, entry));

    List<Menu.Entry> entries = menu.entries(player);
    List<Integer> slots = menu.contentSlots(rows, menu.back() != null);
    if (entries.size() > slots.size()) {
      slots = menu.contentSlots(rows, true);
    }
    int pages =
        slots.isEmpty() ? 1 : Math.max(1, (entries.size() + slots.size() - 1) / slots.size());
    page = Math.max(0, Math.min(page, pages - 1));
    int first = page * slots.size();
    for (int i = 0; i < slots.size() && first + i < entries.size(); i++) {
      place(items, handlers, slots.get(i), entries.get(first + i));
    }

    if (menu.back() != null) {
      button(items, handlers, size - 9, "<red>Back", (p, click) -> menu.back().accept(p));
    }
    if (pages > 1) {
      if (page > 0) {
        button(items, handlers, size - 6, "<yellow>Previous page", (p, click) -> page--);
      }
      items[size - 5] =
          Menu.icon(Material.PAPER, "<gray>Page " + (page + 1) + " of " + pages).build();
      handlers.remove(size - 5);
      if (page < pages - 1) {
        button(items, handlers, size - 4, "<yellow>Next page", (p, click) -> page++);
      }
    }

    for (int slot = 0; slot < size; slot++) {
      ItemStack item = items[slot] != null ? items[slot] : menu.fill();
      // Untouched slots do not flicker on refresh
      if (!Objects.equals(getInventory().getItem(slot), item)) {
        getInventory().setItem(slot, item);
      }
    }
    clicks.clear();
    clicks.putAll(handlers);
  }

  private void place(
      ItemStack[] items,
      Map<Integer, BiConsumer<Player, ClickType>> handlers,
      int slot,
      Menu.Entry entry) {
    items[slot] = Menu.toItem(entry.icon().apply(player));
    if (entry.click() != null) {
      handlers.put(slot, entry.click());
    }
  }

  private static void button(
      ItemStack[] items,
      Map<Integer, BiConsumer<Player, ClickType>> handlers,
      int slot,
      String name,
      BiConsumer<Player, ClickType> click) {
    items[slot] = Menu.icon(Material.ARROW, name).build();
    handlers.put(slot, click);
  }

  @Override
  public void handleClick(InventoryClickEvent event) {
    event.setCancelled(true);
    // A double click also arrives as two single ones
    if (event.getClickedInventory() == null
        || !event.getClickedInventory().equals(getInventory())
        || event.getClick() == ClickType.DOUBLE_CLICK) {
      return;
    }
    BiConsumer<Player, ClickType> click = clicks.get(event.getSlot());
    if (click == null) {
      return;
    }
    try {
      click.accept(player, event.getClick());
    } catch (Throwable t) {
      report("a menu click", t);
    }
    if (isOpen()) {
      update();
    }
  }

  @Override
  public void handleClose(InventoryCloseEvent event) {
    if (menu.closeHandler() != null) {
      try {
        menu.closeHandler().accept(player);
      } catch (Throwable t) {
        report("closing a menu", t);
      }
    }
  }

  @Override
  boolean hasHandlersFrom(ClassLoader loader) {
    return menu.hasCallbacksFrom(loader);
  }

  private static void report(String where, Throwable error) {
    ScriptErrorFormatter.log(JavaSkriptPlugin.getInstance(), where, error);
  }
}
