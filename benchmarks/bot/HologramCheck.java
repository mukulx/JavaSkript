import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Tests holograms that move and can be clicked, with HologramTestScript on the server.
 *
 * <p>It draws displays the way the game does, from the packets, to see whether they move smoothly.
 *
 * <p>Arguments: the port, the pipe that the console of the server reads, its log, and paper or
 * folia. With "after" as a fifth one, it only checks that nothing is left after a restart.
 */
public class HologramCheck {

  // Numbers of the data of a display
  private static final int DURATION = 9;
  private static final int TRANSLATION = 11;
  private static final int SCALE = 12;
  private static final int ROTATION = 13;
  private static final int BILLBOARD = 15;
  private static final int AREA_WIDTH = 8;
  private static final int AREA_HEIGHT = 9;

  private static final List<String> FAILED = new ArrayList<>();
  private static Bot bot;
  private static Path console;
  private static Path log;
  private static boolean folia;

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(args[0]);
    console = Path.of(args[1]);
    log = Path.of(args[2]);
    folia = args[3].equals("folia");
    bot = new Bot("Tester", port).await("joining", 20, b -> b.playing);
    console("op Tester");
    console("gamemode creative Tester");
    Thread.sleep(1500);
    if (args.length > 4) {
      check("nothing is left after a restart", () -> {
        step("still");
        step("remove");
        thereAre(0, 0, 0);
      });
      end();
    }

    check("spin: only the item, evenly", HologramCheck::spin);
    check("spin: a block stays in its middle", HologramCheck::block);
    check("bob", HologramCheck::bob);
    check("a still hologram sends nothing", HologramCheck::still);
    check("door: slide, turn, then", HologramCheck::door);
    check("reward: grow from nothing", HologramCheck::pop);
    check("clicks", HologramCheck::clicks);
    check("clicks: errors, hidden lines, long text", HologramCheck::otherClicks);
    check("size, jump and stop while moving", HologramCheck::changes);
    check("chunk unloads and loads", HologramCheck::chunks);
    check("far away, twice in a row", HologramCheck::far);
    check("slide to another region", HologramCheck::journey);
    if (!folia) {
      check("world unloads", HologramCheck::world);
    }
    check("reload", HologramCheck::reload);
    check("no errors in the console", () -> {
      String text = Files.readString(log, java.nio.charset.StandardCharsets.ISO_8859_1);
      for (String bad : List.of("off region", "off-main", "thread check", "ConcurrentModification")) {
        that(!text.contains(bad), "console has " + bad);
      }
    });
    check("unreadable packets", () -> that(bot.unreadable.isEmpty(), bot.unreadable.toString()));
    step("spin");
    step("button"); // both are still there when the server stops
    end();
  }

  private static void end() {
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  // ==========================================
  // Movement
  // ==========================================

  /** Draws the angle of a display like the game: from where it is to the newest one. */
  private static final class Drawn {
    final int entity;
    final List<double[]> frames = new ArrayList<>(); // time in ms, degrees
    private Quaternionf from = new Quaternionf();
    private Quaternionf to = new Quaternionf();
    private Vector3f shiftFrom = new Vector3f();
    private Vector3f shiftTo = new Vector3f();
    private long start;
    private double length;
    private int packets;
    private double first = Double.MAX_VALUE;

    Drawn(int entity) {
      this.entity = entity;
      to.set((Quaternionfc) data(entity, ROTATION, new Quaternionf()));
      from.set(to);
      shiftTo.set((Vector3fc) data(entity, TRANSLATION, new Vector3f()));
      shiftFrom.set(shiftTo);
      bot.onPacket =
          packet -> {
            if (packet instanceof ClientboundSetEntityDataPacket p && p.id() == entity) {
              boolean rotated = p.packedItems().stream().anyMatch(v -> v.id() == ROTATION);
              if (rotated) {
                take();
              }
            }
          };
    }

    private synchronized void take() {
      long now = System.nanoTime();
      from = at(now);
      shiftFrom = shiftAt(now);
      shiftTo = new Vector3f((Vector3fc) data(entity, TRANSLATION, new Vector3f()));
      to = new Quaternionf((Quaternionfc) data(entity, ROTATION, null));
      start = now;
      length = ((Number) data(entity, DURATION, 0)).doubleValue() * 50e6;
      packets++;
      if (packets == 2) {
        first = now / 1e6;
      }
    }

    private synchronized Quaternionf at(long time) {
      double part = length == 0 ? 1 : Math.min(1, (time - start) / length);
      return new Quaternionf(from).slerp(to, (float) part);
    }

    private synchronized Vector3f shiftAt(long time) {
      double part = length == 0 ? 1 : Math.min(1, (time - start) / length);
      return shiftFrom.lerp(shiftTo, (float) part, new Vector3f());
    }

    /** How far a point of the model is from the axis at most. */
    synchronized double farthest(Vector3f point) {
      double most = 0;
      for (int i = 0; i <= 10; i++) {
        long time = start + (long) (length * i / 10);
        Vector3f there = at(time).transform(point, new Vector3f()).add(shiftAt(time));
        most = Math.max(most, Math.hypot(there.x, there.z));
      }
      return most;
    }

    void draw(int millis) throws InterruptedException {
      long end = System.nanoTime() + millis * 1_000_000L;
      while (System.nanoTime() < end) {
        long now = System.nanoTime();
        frames.add(new double[] {now / 1e6, degrees(at(now))});
        Thread.sleep(10);
      }
      bot.onPacket = packet -> {};
    }

    /** Degrees per second in steps of about 100 ms: the slowest, the middle and the fastest. */
    double[] speeds() {
      List<Double> speeds = new ArrayList<>();
      // Before the second packet it isn't known where it is
      frames.removeIf(frame -> frame[0] < first);
      for (int i = 10; i < frames.size(); i += 5) {
        double[] a = frames.get(i - 10);
        double[] b = frames.get(i);
        double turned = ((b[1] - a[1]) % 360 + 540) % 360 - 180;
        speeds.add(turned / (b[0] - a[0]) * 1000);
      }
      speeds.sort(null);
      return new double[] {speeds.getFirst(), speeds.get(speeds.size() / 2), speeds.getLast()};
    }
  }

  private static double degrees(Quaternionfc rotation) {
    Vector3f ahead = rotation.transform(new Vector3f(0, 0, 1));
    return -Math.toDegrees(Math.atan2(ahead.x, ahead.z)); // clockwise from above
  }

  private static void even(Drawn drawn, double expected) {
    double[] speeds = drawn.speeds();
    Bot.log(
        String.format(
            "       turns at %.0f to %.0f, mostly %.0f of %.0f degrees a second, %d packets",
            speeds[0], speeds[2], speeds[1], expected, drawn.packets));
    that(Math.abs(speeds[1] - expected) < expected * 0.05, "speed " + speeds[1]);
    that(speeds[0] > expected * 0.6 && speeds[2] < expected * 1.4, "uneven");
  }

  private static void spin() throws Exception {
    step("spin");
    int item = one("item_display");
    int text = one("text_display");
    bot.await("turning", b -> data(item, ROTATION, null) != null);
    that(((Number) data(item, BILLBOARD, -1)).intValue() == 0, "item follows the camera");
    Thread.sleep(500);
    Drawn drawn = new Drawn(item);
    drawn.draw(3000);
    even(drawn, 180);
    that(drawn.packets < 12, "too many packets " + drawn.packets);
    that(data(text, ROTATION, null) == null, "text turned");
    step("faster");
    Thread.sleep(300);
    drawn = new Drawn(item);
    drawn.draw(2000);
    even(drawn, 360);
    step("stopspin");
    Thread.sleep(500);
    drawn = new Drawn(item);
    drawn.draw(600);
    that(drawn.packets == 0, "still turns");
    step("remove");
    thereAre(0, 0, 0);
  }

  private static void block() throws Exception {
    step("block");
    int block = one("block_display");
    bot.await("turning", b -> data(block, ROTATION, null) != null);
    Thread.sleep(500);
    Drawn drawn = new Drawn(block);
    List<Double> off = new ArrayList<>();
    // The middle of the block may not leave the axis between two packets
    var take = bot.onPacket;
    bot.onPacket =
        packet -> {
          int before = drawn.packets;
          take.accept(packet);
          if (drawn.packets > Math.max(before, 2)) {
            off.add(drawn.farthest(new Vector3f(0.25f, 0, 0.25f)));
          }
        };
    drawn.draw(3000);
    even(drawn, 180);
    double most = off.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
    Bot.log(String.format("       at most %.3f blocks off its middle", most));
    that(most < 0.02, "it wobbles " + most);
    step("remove");
  }

  private static void bob() throws Exception {
    step("bob");
    int item = one("item_display");
    double low = 0;
    double high = 0;
    for (int i = 0; i < 150; i++) {
      float y = ((Vector3fc) data(item, TRANSLATION, new Vector3f())).y();
      low = Math.min(low, y);
      high = Math.max(high, y);
      Thread.sleep(10);
    }
    that(low < -0.15 && low > -0.21 && high > 0.15 && high < 0.21, "from " + low + " to " + high);
    step("stopbob");
    Thread.sleep(300);
    that(((Vector3fc) data(item, TRANSLATION, null)).y() == 0, "not back in the middle");
    step("remove");
  }

  private static void still() throws Exception {
    step("still");
    one("block_display");
    Thread.sleep(300);
    int[] packets = new int[1];
    bot.onPacket =
        packet -> {
          if (packet instanceof ClientboundSetEntityDataPacket p
              && bot.entities.getOrDefault(p.id(), "").endsWith("display")) {
            packets[0]++;
          }
        };
    Thread.sleep(1500);
    bot.onPacket = packet -> {};
    that(packets[0] == 0, packets[0] + " packets");
    thereAre(0, 3, 0);
    step("remove");
  }

  private static void door() throws Exception {
    step("door");
    bot.await("both blocks", b -> count("block_display") == 2);
    int area = one("interaction");
    List<Integer> blocks = all("block_display");
    Vec3 upper = bot.positionOf(blocks.get(0));
    Vec3 lower = bot.positionOf(blocks.get(1));
    Vec3 clickable = bot.positionOf(area);
    that(near(upper.subtract(lower), new Vec3(0, 1, 0)), "blocks are not on top of each other");
    that(near(number(area, AREA_WIDTH), 1) && near(number(area, AREA_HEIGHT), 2), "click area");
    that(near(clickable, lower), "click area at " + clickable + " but the door at " + lower);

    step("open");
    Thread.sleep(500);
    double half = bot.positionOf(blocks.get(1)).y - lower.y;
    that(half > 0.9 && half < 2.4, "in the middle at " + half);
    bot.await("open", b -> b.heard("open 0.000 3.000 true"));
    that(near(bot.positionOf(blocks.get(1)), lower.add(0, 3, 0)), "opened");
    bot.await("the click area", b -> near(b.positionOf(area), lower.add(0, 3, 0)));
    bot.attack(area);
    bot.await("a click where it is now", b -> b.heard("door clicked"));

    // Close it, change your mind, and close it again
    step("close");
    Thread.sleep(400);
    step("open");
    Thread.sleep(300);
    step("close");
    bot.await("closed", b -> b.heard("closed 0.000 0.000 true"));
    Thread.sleep(200);
    that(near(bot.positionOf(blocks.get(1)), lower), "not back " + bot.positionOf(blocks.get(1)));
    that(near(bot.positionOf(blocks.get(0)), upper), "not back " + bot.positionOf(blocks.get(0)));
    that(near(bot.positionOf(area), lower), "click area not back");

    step("turn");
    bot.await("turned", b -> b.heard("in order"));
    that(bot.chat.indexOf("turned") < bot.chat.indexOf("in order"), "order");
    Quaternionfc rotation = (Quaternionfc) data(blocks.get(0), ROTATION, null);
    that(near(degrees(rotation), 90), "turned by " + degrees(rotation));
    step("remove");
    thereAre(0, 0, 0);
  }

  private static void pop() throws Exception {
    List<Float> sizes = new java.util.concurrent.CopyOnWriteArrayList<>();
    bot.onPacket =
        packet -> {
          if (packet instanceof ClientboundSetEntityDataPacket p
              && "item_display".equals(bot.entities.get(p.id()))) {
            sizes.add(((Vector3fc) data(p.id(), SCALE, new Vector3f(1))).x());
          }
        };
    step("pop");
    bot.await("the end", b -> b.heard("popped"));
    bot.onPacket = packet -> {};
    that(sizes.getFirst() < 0.01, "seen at size " + sizes.getFirst());
    that(near(sizes.getLast(), 1), "ends at " + sizes.getLast());
    for (int i = 1; i < sizes.size(); i++) {
      that(sizes.get(i) >= sizes.get(i - 1), "shrinks in between " + sizes);
    }
    step("shrink");
    bot.await("the end", b -> b.heard("shrunk"));
    bot.await("removed", b -> count("item_display") + count("text_display") == 0);
    step("list");
    bot.await("nothing is kept", b -> b.heard("listed 0"));
  }

  // ==========================================
  // Clicks
  // ==========================================

  private static void clicks() throws Exception {
    step("button");
    int area = one("interaction");
    Bot.log("       area " + number(area, AREA_WIDTH) + " x " + number(area, AREA_HEIGHT));
    that(number(area, AREA_WIDTH) <= 1, "too wide");
    bot.use(area);
    bot.await("right click", b -> b.heard("right Tester"));
    bot.await("its thread", b -> b.heard("click owned true"));
    Thread.sleep(400);
    // The button is held down: the game clicks again every 4 ticks
    for (int i = 0; i < 5; i++) {
      bot.use(area);
      Thread.sleep(200);
    }
    that(heard("right Tester") == 2, "right clicks: " + heard("right Tester"));
    Thread.sleep(300);
    bot.use(area);
    Thread.sleep(200);
    that(heard("right Tester") == 3, "right clicks: " + heard("right Tester"));
    that(heard("left Tester") == 0, "left clicks: " + heard("left Tester"));
    bot.attack(area);
    Thread.sleep(200);
    bot.attack(area);
    Thread.sleep(200);
    that(heard("left Tester") == 2, "left clicks: " + heard("left Tester"));
    that(heard("right Tester") == 3, "right clicks: " + heard("right Tester"));
    console("gamemode spectator Tester");
    Thread.sleep(300);
    bot.use(area);
    Thread.sleep(300);
    console("gamemode creative Tester");
    that(heard("right Tester") == 3, "spectators can click");
    Thread.sleep(300);
    step("unclick");
    bot.await("no area", b -> count("interaction") == 0);
    step("remove");
  }

  private static void otherClicks() throws Exception {
    step("broken");
    int broken = one("interaction");
    bot.attack(broken);
    bot.await("the second action", b -> b.heard("still works"));
    double before = number(broken, AREA_WIDTH);
    step("grown");
    bot.await("a wider area", b -> number(broken, AREA_WIDTH) > before + 0.5);
    that(number(broken, AREA_WIDTH) <= 2, "too wide");
    step("remove");
    step("secret");
    int secret = one("interaction");
    that(count("text_display") == 0, "visible");
    bot.attack(secret);
    bot.use(secret);
    Thread.sleep(300);
    that(!bot.heard("must not see this"), "clicked something hidden");
    step("remove");
    thereAre(0, 0, 0);
  }

  // ==========================================
  // Changes
  // ==========================================

  private static void changes() throws Exception {
    step("spin");
    int item = one("item_display");
    Vec3 start = bot.positionOf(item);
    Thread.sleep(300);
    step("size");
    bot.await("larger", b -> near(((Vector3fc) data(item, SCALE, new Vector3f())).x(), 2));
    Thread.sleep(600);
    that(near(((Vector3fc) data(item, SCALE, null)).x(), 2), "small again");
    step("open");
    Thread.sleep(300);
    step("jump");
    Thread.sleep(400);
    Vec3 now = bot.positionOf(item);
    // The larger item takes the same place, as only the lines below it move
    that(near(now, start.add(2, 0, 0)), "it is at " + now.subtract(start));
    Drawn drawn = new Drawn(item);
    drawn.draw(1500);
    even(drawn, 180);
    step("open");
    Thread.sleep(500);
    step("stopall");
    Thread.sleep(300);
    Vec3 stopped = bot.positionOf(item);
    drawn = new Drawn(item);
    drawn.draw(700);
    that(drawn.packets == 0 && near(stopped, bot.positionOf(item)), "still moves");
    double up = stopped.y - now.y;
    that(up > 0.5 && up < 2.8, "stopped at " + up);
    step("remove");
    thereAre(0, 0, 0);
  }

  private static void chunks() throws Exception {
    step("button");
    one("interaction");
    Vec3 home = bot.position;
    console("tp Tester " + (home.x + 5000) + " " + home.y + " " + home.z);
    bot.await("away", b -> b.position.x > home.x + 4000 && count("item_display") == 0);
    Thread.sleep(folia ? 12000 : 6000);
    console("tp Tester " + home.x + " " + home.y + " " + home.z);
    bot.await("back", 20, b -> b.position.x < home.x + 100 && count("item_display") == 1);
    int item = one("item_display");
    Thread.sleep(500);
    Drawn drawn = new Drawn(item);
    drawn.draw(4500);
    even(drawn, 90);
    bot.chat.clear();
    bot.use(one("interaction"));
    bot.await("a click", b -> b.heard("right Tester"));
    thereAre(0, 2, 1);
    step("remove");
    thereAre(0, 0, 0);
  }

  private static void far() throws Exception {
    step("far");
    Thread.sleep(3000);
    thereAre(0, 0, 0);
    thereAre(3000, 0, 0);
    thereAre(6000, 2, 1);
    step("clear");
    Thread.sleep(500);
    thereAre(6000, 0, 0);
  }

  private static void journey() throws Exception {
    step("journey");
    bot.await("the end", 30, b -> b.heard("there 1500.000 0.000 true"));
    Thread.sleep(500);
    thereAre(0, 0, 0);
    thereAre(1500, 2, 1);
    step("clear");
    Thread.sleep(500);
    thereAre(1500, 0, 0);
  }

  private static void world() throws Exception {
    step("world");
    bot.await("unloaded", 20, b -> b.heard("unloaded true"));
    bot.await("the end", b -> b.heard("world is gone"));
  }

  private static void reload() throws Exception {
    step("facade");
    step("button");
    step("pop");
    step("open");
    bot.await("all", b -> count("item_display") == 2 && count("text_display") == 3);
    console("js reload HologramTestScript");
    bot.await(
        "nothing left",
        b -> b.entities.values().stream().noneMatch(e -> e.matches(".*display|interaction")));
    Thread.sleep(1500);
    step("still");
    step("remove");
    thereAre(0, 0, 0);
  }

  // ==========================================
  // Helpers
  // ==========================================

  private static void step(String name) throws Exception {
    long before = heard("ran " + name);
    bot.command("holo " + name);
    bot.await("step " + name, b -> heard("ran " + name) > before);
  }

  /** What the server has at a place, hidden entities included. */
  private static void thereAre(int away, int displays, int areas) throws Exception {
    bot.chat.removeIf(line -> line.startsWith("there are"));
    bot.command("holo count " + away);
    bot.await("count", 20, b -> b.heard("there are"));
    String found = bot.chat.stream().filter(line -> line.startsWith("there are")).toList().getLast();
    that(found.equals("there are " + displays + " and " + areas), "at " + away + " " + found);
  }

  private static Object data(int entity, int key, Object otherwise) {
    Map<Integer, Object> data = bot.entityData.get(entity);
    Object value = data == null ? null : data.get(key);
    return value == null ? otherwise : value;
  }

  private static double number(int entity, int key) {
    return ((Number) data(entity, key, 1)).doubleValue();
  }

  private static List<Integer> all(String type) {
    return bot.entities.entrySet().stream()
        .filter(e -> e.getValue().equals(type))
        .map(Map.Entry::getKey)
        .sorted()
        .toList();
  }

  private static int count(String type) {
    return all(type).size();
  }

  /** The only one of a type. */
  private static int one(String type) throws Exception {
    bot.await("one " + type, b -> count(type) == 1);
    Thread.sleep(50);
    return all(type).getFirst();
  }

  private static long heard(String line) {
    return bot.chat.stream().filter(line::equals).count();
  }

  private static boolean near(double a, double b) {
    return Math.abs(a - b) < 0.01;
  }

  private static boolean near(Vec3 a, Vec3 b) {
    return a.distanceTo(b) < 0.01;
  }

  private interface Check {
    void run() throws Exception;
  }

  private static void check(String name, Check check) {
    if (!name.contains(System.getenv().getOrDefault("ONLY", ""))) {
      return;
    }
    bot.chat.clear();
    try {
      check.run();
      Bot.log("ok     " + name);
    } catch (Throwable t) {
      FAILED.add(name);
      Bot.log("FAILED " + name + ": " + t);
      bot.onPacket = packet -> {};
      try {
        step("clear");
      } catch (Throwable ignored) {
        // The next check shows it
      }
    }
  }

  private static void that(boolean right, String what) {
    if (!right) {
      throw new AssertionError(what);
    }
  }

  private static void console(String line) throws Exception {
    Files.writeString(console, line + "\n", StandardOpenOption.WRITE);
  }
}
