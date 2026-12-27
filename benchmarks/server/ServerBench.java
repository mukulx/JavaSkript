// Measures the parts of JavaSkript that scripts use the most, on a real server.
// Put it into plugins/JavaSkript/scripts. Every result is one "BENCH" line in the console.

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.event.EventSubscription;
import dev.mukulx.javaskript.util.TextUtil;
import org.bukkit.event.HandlerList;

@FoliaSupport
public class ServerBench extends Script {

  /** An event of our own, so nothing else on the server reacts to it. */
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

  private interface Work {
    void run() throws Exception;
  }

  private DatabaseHelper database;
  private PDCHelper pdc;
  private final Deque<Runnable> steps = new ArrayDeque<>();
  private long hits;

  @Override
  public void onEnable() {
    steps.add(this::scheduling);
    steps.add(this::cancelling);
    steps.add(this::checkCancelled);
    steps.add(this::events);
    steps.add(this::storage);
    steps.add(this::text);
    steps.add(this::items);
    steps.add(this::errors);
    // One step per second, so the server keeps ticking in between
    every(
        20,
        () -> {
          Runnable step = steps.poll();
          if (step != null) {
            step.run();
            if (steps.isEmpty()) {
              Bukkit.getLogger().info("BENCH done");
            }
          }
        });
  }

  /** Median of several rounds after a warm-up, in nanoseconds per operation. */
  private void bench(String name, int operations, Work work) {
    long[] rounds = new long[9];
    try {
      for (int i = -6; i < rounds.length; i++) {
        long start = System.nanoTime();
        work.run();
        if (i >= 0) {
          rounds[i] = System.nanoTime() - start;
        }
      }
    } catch (Exception e) {
      Bukkit.getLogger().warning("BENCH " + name + " failed: " + e);
      return;
    }
    Arrays.sort(rounds);
    report(name, rounds[rounds.length / 2] / (double) operations);
  }

  private void report(String name, double nanos) {
    Bukkit.getLogger().info(String.format(Locale.ROOT, "BENCH %-34s %14.0f ns/op", name, nanos));
  }

  private void once(String name, int operations, Work work) {
    long start = System.nanoTime();
    try {
      work.run();
    } catch (Exception e) {
      Bukkit.getLogger().warning("BENCH " + name + " failed: " + e);
      return;
    }
    report(name, (System.nanoTime() - start) / (double) operations);
  }

  private void scheduling() {
    for (int amount : new int[] {100, 1_000, 5_000, 10_000}) {
      List<TaskHandle> handles = new ArrayList<>();
      once(
          "schedule " + amount + " delayed tasks",
          amount,
          () -> {
            for (int i = 0; i < amount; i++) {
              handles.add(later(20 * 60, () -> hits++));
            }
          });
      if (amount <= 1_000) {
        once("cancel " + amount + " of them", amount, () -> handles.forEach(TaskHandle::cancel));
      }
    }
  }

  private TaskHandle cancelled;
  private int runs;
  private int runsWhenCancelled;

  private void cancelling() {
    cancelled = every(1, () -> runs++);
    later(
        5,
        () -> {
          cancelled.cancel();
          runsWhenCancelled = runs;
        });
  }

  private void checkCancelled() {
    boolean works = runs <= runsWhenCancelled + 1 && cancelled.isCancelled();
    Bukkit.getLogger()
        .info(
            "BENCH cancel() stops a repeating task: "
                + (works ? "yes" : "NO, it ran " + (runs - runsWhenCancelled) + " more times"));
  }

  private void events() {
    Ping ping = new Ping();
    List<EventSubscription<Ping>> many = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      many.add(on(Ping.class, event -> hits++));
    }
    ping.callEvent();
    bench(
        "event with 20 lambda handlers",
        20_000,
        () -> {
          for (int i = 0; i < 20_000; i++) {
            ping.callEvent();
          }
        });
    many.forEach(EventSubscription::unsubscribe);
    bench(
        "subscribe and unsubscribe",
        200,
        () -> {
          for (int i = 0; i < 200; i++) {
            on(Ping.class, event -> hits++).unsubscribe();
          }
        });
    events.onCustom("bench", context -> hits++);
    bench(
        "custom event",
        20_000,
        () -> {
          for (int i = 0; i < 20_000; i++) {
            events.fire("bench", i);
          }
        });
  }

  private void storage() {
    database.createTable("bench", "id INTEGER PRIMARY KEY", "name TEXT", "value INTEGER");
    bench(
        "database update",
        200,
        () -> {
          for (int i = 0; i < 200; i++) {
            database.executeUpdate(
                "INSERT OR REPLACE INTO bench (id, name, value) VALUES (?, ?, ?)", i, "n" + i, i);
          }
        });
    bench(
        "database query by id",
        200,
        () -> {
          for (int i = 0; i < 200; i++) {
            database.executeQuery("SELECT name, value FROM bench WHERE id = ?", i);
          }
        });
    for (int i = 0; i < 300; i++) {
      config.setMemory("section" + (i % 10) + ".key" + i, i);
    }
    bench(
        "config set (300 keys)",
        200,
        () -> {
          for (int i = 0; i < 200; i++) {
            config.set("section1.counter", i);
          }
        });
    bench(
        "config set a list (300 keys)",
        100,
        () -> {
          for (int i = 0; i < 100; i++) {
            config.set("section1.list", List.of("a", "b", String.valueOf(i)));
          }
        });
    bench(
        "config get",
        50_000,
        () -> {
          for (int i = 0; i < 50_000; i++) {
            hits += config.getInt("section1.counter", 0);
          }
        });
    UUID player = UUID.randomUUID();
    bench(
        "player data add",
        20_000,
        () -> {
          for (int i = 0; i < 20_000; i++) {
            PlayerData.of(player).add("coins", 1);
          }
        });
    bench(
        "cooldown set and check",
        50_000,
        () -> {
          for (int i = 0; i < 50_000; i++) {
            cooldowns.set(player, "Dash", 5000);
            hits += cooldowns.isOnCooldown(player, "Dash") ? 1 : 0;
          }
        });
  }

  private void text() {
    bench(
        "text, same MiniMessage",
        50_000,
        () -> {
          for (int i = 0; i < 50_000; i++) {
            hits += TextUtil.parse("<gold>Coins: <white>100 <gray>of 200").children().size();
          }
        });
    int[] number = {0};
    for (int i = 0; i < 300_000; i++) { // Java needs this long to settle on its final speed here
      hits += TextUtil.parse("<gold>Coins: <white>" + number[0]++).children().size();
    }
    bench(
        "text, changing MiniMessage",
        5_000,
        () -> {
          for (int i = 0; i < 5_000; i++) {
            hits += TextUtil.parse("<gold>Coins: <white>" + number[0]++).children().size();
          }
        });
    bench(
        "text, same & codes",
        50_000,
        () -> {
          for (int i = 0; i < 50_000; i++) {
            hits += TextUtil.parse("&6Coins: &f100 &7of 200").children().size();
          }
        });
  }

  private void items() {
    bench(
        "item with name and 5 lore lines",
        2_000,
        () -> {
          for (int i = 0; i < 2_000; i++) {
            item(Material.DIAMOND, "<aqua>Sword\n<gray>One\nTwo\nThree\nFour\nFive").build();
          }
        });
    ItemStack tagged = item(Material.DIAMOND_SWORD, "<aqua>Sword\n<gray>One\nTwo\nThree").build();
    pdc.set(tagged, "level", 5);
    bench(
        "item data read (name and lore)",
        20_000,
        () -> {
          for (int i = 0; i < 20_000; i++) {
            hits += pdc.has(tagged, "level") ? 1 : 0;
          }
        });
  }

  /** What a broken handler of a busy event costs. */
  private void errors() {
    EventSubscription<Ping> broken =
        on(
            Ping.class,
            event -> {
              throw new IllegalStateException("bench");
            });
    Ping ping = new Ping();
    bench(
        "event with a broken handler",
        200,
        () -> {
          for (int i = 0; i < 200; i++) {
            ping.callEvent();
          }
        });
    broken.unsubscribe();
  }
}
