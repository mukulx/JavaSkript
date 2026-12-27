import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;

/**
 * Tests the helpers that no example uses, with MoreTestScript on the server.
 *
 * <p>Arguments: the port, and the file or pipe that the console of the server reads.
 */
public class MoreCheck {

  interface Check {
    void run() throws Exception;
  }

  private static final List<String> FAILED = new ArrayList<>();
  private static Path console;
  private static int port;
  private static boolean folia;
  private static Bot bot;
  private static Bot other;

  public static void main(String[] args) throws Exception {
    port = Integer.parseInt(args[0]);
    console = Path.of(args[1]);
    folia = args.length > 2 && args[2].equals("folia");
    console("js disable BeforeJoinExample");
    console("op Tester");
    Thread.sleep(1000);
    bot = new Bot("Tester", port).await("joining", 20, b -> b.playing);
    other = new Bot("Other", port).await("joining", 20, b -> b.playing);
    Thread.sleep(500);

    check(
        "effects, healing, messages",
        () -> {
          step("effects");
          bot.await("messages", b -> b.heard("first") && b.heard("second"));
        });
    check(
        "titles",
        () -> {
          step("titles");
          bot.await(
              "titles",
              b ->
                  b.titles.containsAll(
                      List.of("plain title", "mini title", "built", "to some", "to all")));
          other.await("broadcast", b -> b.titles.contains("to all"));
        });
    check(
        "sounds",
        () -> {
          step("sounds");
          bot.await(
              "sounds",
              b ->
                  b.sounds.containsAll(
                      List.of(
                          "entity.cat.ambient",
                          "block.anvil.land",
                          "block.bell.use",
                          "entity.cow.ambient",
                          "entity.pig.ambient")));
          bot.await("stopping", b -> b.all(ClientboundStopSoundPacket.class).size() >= 2);
        });
    check(
        "boss bar changes, timed bar",
        () -> {
          step("bars");
          bot.await(
              "changes", b -> b.bars.containsValue("Two") && b.barProgress.containsValue(0.25f));
          bot.await("timed bar", b -> b.bars.containsValue("Short"));
          bot.await("its end", b -> b.bars.isEmpty());
        });
    check(
        "progress, gradient and animated action bars",
        () -> {
          step("actionbars");
          bot.await(
              "progress",
              b -> b.actionBars.stream().anyMatch(t -> t.startsWith("P ") && t.contains("50")));
          bot.await("gradient", b -> b.actionBars.contains("rainbow"));
          bot.await(
              "frames", b -> b.actionBars.contains("frame 1") && b.actionBars.contains("frame 2"));
          Thread.sleep(1500);
          int now = bot.actionBars.size();
          Thread.sleep(700);
          that(bot.actionBars.size() == now, "the animation goes on");
        });
    check("item and player data", () -> step("data"));
    check(
        "giving, counting, taking items",
        () -> {
          step("items");
          bot.await(
              "items",
              b -> b.inventory.containsValue("4xGem") && b.inventory.containsValue("1xHead"));
        });
    check("variables", () -> step("variables"));
    check(
        "chat pages",
        () -> {
          step("pager");
          bot.await("page 1", b -> b.heard("entry 5"));
          that(!bot.heard("entry 6"), "too many entries");
          List<String> commands = clicks(bot);
          that(!commands.isEmpty(), "no buttons");
          bot.command(commands.getLast().replaceFirst("^/", ""));
          bot.await("page 2", b -> b.heard("entry 10"));
        });
    check(
        "questions in chat",
        () -> {
          step("number");
          bot.say("abc");
          Thread.sleep(400);
          bot.say("99");
          Thread.sleep(400);
          bot.say("7");
          bot.await("the number", b -> b.heard("number is 7"));
          that(!bot.heard("number is 99"), "took 99");
          Thread.sleep(300);
          that(!other.heard("abc") && !other.heard("99"), "others saw the answer");
          step("question");
          List<String> commands = clicks(bot);
          that(commands.size() >= 2, "buttons: " + commands);
          bot.command(commands.get(commands.size() - 2).replaceFirst("^/", ""));
          bot.await("the answer", b -> b.heard("accepted"));
          step("late");
          bot.await("the timeout", b -> b.heard("too late"));
        });
    check(
        "commands and buttons without operator",
        () -> {
          other.command("more question");
          other.await("the question", b -> b.heard("Sure?"));
          List<String> commands = clicks(other);
          other.command(commands.get(commands.size() - 2).replaceFirst("^/", ""));
          other.await("the answer", b -> b.heard("accepted"));
        });
    check(
        "typed command arguments",
        () -> {
          bot.command("moreargs Other 12 many words here");
          bot.await("the arguments", b -> b.heard("Other+12+many words here"));
          bot.command("moreargs Nobody 12 x");
          Thread.sleep(300);
          bot.command("moreargs Other 500 x");
          Thread.sleep(500);
          that(!bot.heard("+500+") && !bot.heard("Nobody+"), "took a wrong argument");
          that(bot.tab("moreargs Ot").contains("Other"), "no completions");
        });
    check("holograms: change, live, move, chunks", MoreCheck::hologram);
    check("npc: hide, attack, walk, teleport, chunks", MoreCheck::npc);
    check(
        "scheduler",
        () -> {
          step("scheduler");
          for (String text :
              List.of(
                  "timer ran 5",
                  "async on another thread",
                  "entity owned true",
                  "entity later true",
                  "far owned true",
                  "future done")) {
            bot.await(text, b -> b.heard(text));
          }
        });
    check(
        "events",
        () -> {
          step("events");
          bot.await("bus", b -> b.heard("bus x1") && b.heard("bus y2"));
          bot.await("expiry", b -> b.heard("expired"));
        });
    check(
        "dialog list, links, input, confirm",
        () -> {
          step("dialogList");
          bot.await("the list", b -> b.dialogText().startsWith("Pick"));
          step("links");
          bot.await("the links", b -> b.dialogText().startsWith("Links"));
          step("input");
          bot.await("the input", b -> b.dialogText().startsWith("Name"));
          String key =
              bot.dialog.getAsJsonArray("inputs").get(0).getAsJsonObject().get("key").getAsString();
          bot.press(firstButton(), Map.of(key, "Zed"));
          bot.await("the text", b -> b.heard("typed Zed"));
          step("confirm");
          bot.await("the question", b -> b.dialogText().startsWith("Sure?"));
          bot.press(firstButton());
          bot.await("yes", b -> b.heard("it is yes"));
          step("confirm");
          step("closeDialog");
          bot.await(
              "closing",
              b ->
                  !b.all(net.minecraft.network.protocol.common.ClientboundClearDialogPacket.class)
                      .isEmpty());
        });
    check(
        "menu: click types, live item, back, close",
        () -> {
          step("menu");
          bot.await("menu", b -> b.menuTitle.equals("First") && b.slotOf("Apple") >= 0);
          bot.click(bot.slotOf("Apple"), 1);
          bot.await("right click", b -> b.heard("click RIGHT"));
          int live =
              bot.menu.entrySet().stream()
                  .filter(e -> e.getValue().contains("tick "))
                  .findFirst()
                  .orElseThrow()
                  .getKey();
          String before = bot.menu.get(live);
          bot.await("live item", b -> !before.equals(b.menu.get(live)));
          Thread.sleep(250);
          bot.click(bot.slotOf("Next"), 0);
          bot.await("second", b -> b.menuTitle.equals("Second"));
          bot.await("the back button", b -> b.slotOf("Back") >= 0);
          int back = bot.slotOf("Back");
          Thread.sleep(250);
          bot.click(back, 0);
          bot.await("back", b -> b.menuTitle.equals("First"));
          bot.closeMenu();
          bot.await("closing", b -> b.heard("closed first"));
        });
    check("http and webhook", MoreCheck::http);
    check("team prefix, bank, full team, kick", MoreCheck::teams);
    check(
        "20 reloads",
        () -> {
          for (int i = 0; i < 20; i++) {
            console("js reload MoreTestScript");
            Thread.sleep(150);
          }
          Thread.sleep(2500);
          step("variables");
          step("holo");
          bot.await("hologram", b -> count("text_display") == 2);
          console("js reload MoreTestScript");
          bot.await(
              "cleaning up",
              b -> count("text_display") + count("item_display") + count("block_display") == 0);
        });
    check("unreadable packets", () -> that(bot.unreadable.isEmpty(), bot.unreadable.toString()));
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  private static void hologram() throws Exception {
    step("holo");
    bot.await(
        "the lines",
        b ->
            count("text_display") == 2
                && count("item_display") == 1
                && count("block_display") == 1);
    bot.await(
        "live line",
        b -> b.entityTexts.values().stream().anyMatch(t -> t.split("Uptime").length > 3));
    step("holo2");
    bot.await("a removed line", b -> count("block_display") == 0);
    bot.await(
        "a changed line",
        b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("Changed")));
    step("holo3");
    Thread.sleep(500);
    that(count("text_display") == 2 && count("item_display") == 1, "after moving: " + bot.entities);
    away();
    bot.await("leaving", b -> count("text_display") == 0);
    home();
    bot.await(
        "being there again", 10, b -> count("text_display") == 2 && count("item_display") == 1);
    Thread.sleep(500);
    that(count("text_display") == 2, "doubled: " + bot.entities);
    bot.entityTexts.clear();
    bot.await(
        "still live", b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("Uptime")));
    step("holo4");
    bot.await("removing", b -> count("text_display") + count("item_display") == 0);
  }

  private static void npc() throws Exception {
    step("npc");
    bot.await("the npc", b -> count("mannequin") == 1);
    Thread.sleep(300);
    bot.use(id());
    bot.await("a click", b -> b.heard("clicked bob"));
    bot.await("its command", b -> b.heard("done sidebar"));
    bot.attack(id());
    bot.await("a hit", b -> b.heard("ouch"));
    that(count("mannequin") == 1, "it died");
    step("npcHide");
    bot.await("hiding", b -> count("mannequin") == 0);
    that(other.entities.containsValue("mannequin"), "hidden for others too");
    step("npcShow");
    bot.await("showing", b -> count("mannequin") == 1);
    step("npcWalk");
    bot.await("arriving", 10, b -> b.heard("arrived"));
    step("npcTeleport");
    Thread.sleep(400);
    that(count("mannequin") == 1, "after the teleport: " + count("mannequin"));
    away();
    bot.await("leaving", b -> count("mannequin") == 0);
    Thread.sleep(1500);
    home();
    bot.await("being there again", 10, b -> count("mannequin") == 1);
    Thread.sleep(1000);
    bot.use(id());
    bot.await(
        "a click after coming back",
        b -> b.chat.stream().filter(l -> l.contains("clicked bob")).count() == 2);
    step("npcGone");
    bot.await("removing", b -> count("mannequin") == 0);
  }

  /** Far enough that the chunks of the spawn unload. */
  private static void away() throws Exception {
    bot.command("tp Tester 3000 100 3000");
    other.command("tp Other 3000 100 3000");
    console("tp Other 3000 100 3000");
    bot.await("the way there", b -> b.position.x > 2000);
    Thread.sleep(1500);
  }

  private static void home() throws Exception {
    console("tp Tester 0 -60 0");
    console("tp Other 0 -60 0");
    bot.await("the way back", b -> b.position.x < 1000);
  }

  private static void http() throws Exception {
    List<String> hooks = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String body = new String(exchange.getRequestBody().readAllBytes());
          if (path.equals("/hook")) {
            hooks.add(body);
          }
          byte[] answer =
              (path.equals("/json") ? "{\"a\":5}" : path.equals("/echo") ? body : "hello")
                  .getBytes();
          exchange.sendResponseHeaders(200, answer.length);
          exchange.getResponseBody().write(answer);
          exchange.close();
        });
    server.start();
    try {
      bot.command("morehttp " + server.getAddress().getPort());
      bot.await("get", b -> b.heard("got 200 hello"));
      bot.await("json", b -> b.heard("json 5"));
      bot.await("post", b -> b.heard("echo {\"k\":\"v\"}"));
      bot.await("webhook", b -> hooks.size() == 1 && hooks.get(0).contains("\"hi\""));
    } finally {
      server.stop(0);
    }
  }

  private static void teams() throws Exception {
    bot.command("team disband"); // of an earlier run
    Thread.sleep(300);
    bot.command("team create Owls");
    bot.await("team", b -> b.heard("Owls"));
    step("teamPrefix");
    other.await(
        "the tab list",
        b ->
            b.all(ClientboundPlayerInfoUpdatePacket.class).stream()
                .flatMap(p -> p.entries().stream())
                .anyMatch(
                    e ->
                        e.displayName() != null
                            && e.displayName().getString().equals("[O] Tester")));
    if (!folia) { // Folia has no scoreboards of its own
      other.await(
          "the name above the head",
          b -> b.prefixes.values().stream().anyMatch(t -> t.startsWith("[O] ")));
    }
    bot.command("team deposit 50");
    bot.command("eco give Tester 100");
    Thread.sleep(500);
    bot.command("team deposit 60");
    bot.await("deposit", b -> b.heard("Deposited"));
    bot.command("team withdraw 100");
    bot.await(
        "too much", b -> b.heard("does not have enough") || b.heard("nsufficient team funds"));
    bot.command("team withdraw 60");
    bot.await("withdraw", b -> b.heard("Withdrew"));
    bot.command("team invite Other");
    bot.await("a full team", b -> b.heard("This team is full"));
    step("teamSize");
    bot.command("team invite Other");
    other.await("the invite", b -> b.heard("invited to join Owls"));
    other.command("team join owls");
    bot.await("a member", b -> b.heard("Other has joined"));
    bot.command("team kick Other");
    other.await("the kick", b -> b.heard("kicked from Owls"));
    bot.command("team disband");
    bot.await("the end", b -> b.heard("disbanded"));
    that(
        bot.chat.stream().noneMatch(l -> l.matches(".*\\{\\w+}.*") && !l.contains("\"")),
        "placeholders: " + bot.chat);
  }

  private static String firstButton() {
    for (String place : List.of("yes", "action")) {
      if (bot.dialog.has(place)) {
        return Bot.plain(bot.dialog.getAsJsonObject(place).get("label"));
      }
    }
    return Bot.plain(bot.dialog.getAsJsonArray("actions").get(0).getAsJsonObject().get("label"));
  }

  /** Commands that the messages in chat run when they are clicked, the newest last. */
  private static List<String> clicks(Bot of) throws Exception {
    Thread.sleep(300);
    List<String> commands = new ArrayList<>();
    for (ClientboundSystemChatPacket packet : of.all(ClientboundSystemChatPacket.class)) {
      Component text = packet.content();
      Matcher found = Pattern.compile("RunCommand\\[command=([^\\]]+)]").matcher(text.toString());
      while (found.find()) {
        if (!commands.contains(found.group(1))) {
          commands.add(found.group(1));
        }
      }
    }
    return commands;
  }

  private static long count(String type) {
    return bot.entities.values().stream().filter(type::equals).count();
  }

  private static int id() {
    return bot.entities.entrySet().stream()
        .filter(e -> e.getValue().equals("mannequin"))
        .findFirst()
        .orElseThrow()
        .getKey();
  }

  /** Run a step of the script and wait until it is done without mistakes. */
  private static void step(String name) throws Exception {
    int before = bot.chat.size();
    bot.command("more " + name);
    Predicate<Bot> done = b -> b.chat.subList(before, b.chat.size()).contains("done " + name);
    bot.await("done " + name, done);
    List<String> bad =
        bot.chat.subList(before, bot.chat.size()).stream()
            .filter(l -> l.startsWith("BAD"))
            .toList();
    that(bad.isEmpty(), bad.toString());
  }

  private static void check(String name, Check check) {
    if (!name.contains(System.getenv().getOrDefault("ONLY", ""))) {
      return;
    }
    try {
      check.run();
      Bot.log("ok     " + name);
    } catch (Throwable t) {
      FAILED.add(name);
      Bot.log("FAILED " + name + ": " + t);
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
