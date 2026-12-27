// Checks on a real server that the fast ways do the same as the slow ones. Prints one "BENCH" line
// per check, and "BENCH done" with the number of failures.

import dev.mukulx.javaskript.util.TextUtil;
import org.bukkit.event.HandlerList;

@FoliaSupport
public class ServerCheck extends Script {

  public static class Ping extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    @Override
    public HandlerList getHandlers() {
      return HANDLERS;
    }

    public static HandlerList getHandlerList() {
      return HANDLERS;
    }
  }

  /** Shares the handlers of its parent, as many events of the server do. */
  public static class LoudPing extends Ping {}

  private DatabaseHelper database;
  private PDCHelper pdc;
  private int failed;
  private int repeating;
  private int once;
  private int async;

  private void check(String name, boolean right) {
    if (!right) {
      failed++;
    }
    Bukkit.getLogger().info("BENCH " + (right ? "ok     " : "FAILED ") + name);
  }

  @Override
  public void onEnable() {
    later(20, this::items);
    later(30, this::events);
    later(40, this::storage);
    later(50, this::texts);
    tasks();
  }

  private void tasks() {
    TaskHandle handle = every(1, () -> repeating++);
    TaskHandle never = later(30, () -> once += 100);
    never.cancel();
    later(5, () -> once++);
    TaskHandle[] self = new TaskHandle[1];
    int[] selfRuns = {0};
    self[0] =
        every(
            1,
            () -> {
              if (++selfRuns[0] == 3) {
                self[0].cancel();
              }
            });
    scheduler.runAsync(() -> async++);
    scheduler.runLaterAsync(() -> async++, 5);
    later(
        60,
        () -> {
          int before = repeating;
          check("a repeating task repeats", before > 30);
          handle.cancel();
          check("a cancelled task says so", handle.isCancelled() && never.isCancelled());
          check("tasks run once, cancelled ones never", once == 1);
          check("a task can cancel itself", selfRuns[0] == 3);
          check("async tasks run", async == 2);
          later(
              20,
              () -> {
                check("a cancelled task stops", repeating == before);
                Bukkit.getLogger().info("BENCH done, " + failed + " failed");
              });
        });
  }

  private void items() {
    ItemStack item = new ItemStack(Material.DIAMOND_SWORD, 1);
    ItemMeta meta = item.getItemMeta();
    meta.displayName(TextUtil.parse("<red>Sword"));
    meta.lore(List.of(TextUtil.parse("<gray>One"), TextUtil.parse("&7Two")));
    meta.addEnchant(Enchantment.SHARPNESS, 5, true);
    item.setItemMeta(meta);
    ItemStack plain = item.clone();

    check("item data is written", pdc.set(item, "level", PersistentDataType.INTEGER, 7));
    check("item data is read", pdc.get(item, "level", PersistentDataType.INTEGER) == 7);
    ItemMeta after = item.getItemMeta();
    check(
        "item data is where others look for it",
        after.getPersistentDataContainer().get(pdc.key("level"), PersistentDataType.INTEGER) == 7);
    check(
        "item data keeps name, lore and enchantments",
        meta.displayName().equals(after.displayName())
            && meta.lore().equals(after.lore())
            && after.getEnchantLevel(Enchantment.SHARPNESS) == 5);
    check("item data makes items different", !item.isSimilar(plain));
    pdc.remove(item, "level");
    check("item data is removed", pdc.get(item, "level", PersistentDataType.INTEGER) == null);
    check("an item without data is as before", item.isSimilar(plain));
    check(
        "air has no data",
        !pdc.set(new ItemStack(Material.AIR), "level", PersistentDataType.INTEGER, 7));
  }

  private void events() {
    int[] hits = {0, 0};
    var first = events.on(Ping.class, event -> hits[0]++);
    var second = events.on(LoudPing.class, event -> hits[1]++);
    new Ping().callEvent();
    new LoudPing().callEvent();
    check("events reach their handlers", hits[0] == 2 && hits[1] == 1);
    first.unsubscribe();
    new LoudPing().callEvent();
    check("unsubscribing stops only that handler", hits[0] == 2 && hits[1] == 2);
    second.unsubscribe();
    new LoudPing().callEvent();
    check("no handler is left behind", hits[1] == 2 && Ping.getHandlerList().getRegisteredListeners().length == 0);
  }

  private void storage() {
    List<Object> list = new ArrayList<>(List.of("a", 2, true));
    config.set("list", list);
    config.set("map", new LinkedHashMap<>(Map.of("x", 1)));
    config.save();
    config.reload();
    check("config lists are saved as they were", List.of("a", 2, true).equals(config.get("list")));
    check("config maps are saved", config.getInt("map.x") == 1);

    database.connect();
    database.executeUpdate("DROP TABLE IF EXISTS check_it");
    database.executeUpdate("CREATE TABLE check_it (id INTEGER PRIMARY KEY, name TEXT)");
    for (int i = 0; i < 50; i++) {
      database.executeUpdate("INSERT INTO check_it VALUES (?, ?)", i, "n" + i);
    }
    boolean same = true;
    for (int i = 0; i < 50; i++) {
      same &= ("n" + i).equals(database.querySingle("SELECT name FROM check_it WHERE id = ?", i));
    }
    check("the database finds every row", same);
    database.executeUpdate("ALTER TABLE check_it ADD COLUMN age INTEGER DEFAULT 3");
    check(
        "a query sees new columns",
        database.executeQuery("SELECT * FROM check_it WHERE id = ?", 1).get(0).size() == 3);
    check("similar table names differ", database.tableExists("check_it") && !database.tableExists("check__t"));
  }

  private void texts() {
    check(
        "color codes and tags look the same",
        TextUtil.parse("&cHi").equals(TextUtil.parse("<red>Hi")));
    check(
        "a text parsed again is the same", TextUtil.parse("&cHi <bold>you").equals(TextUtil.parse("&cHi <bold>you")));
  }
}
