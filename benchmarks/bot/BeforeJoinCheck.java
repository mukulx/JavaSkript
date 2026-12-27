import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Joins with bots and answers every kind of dialog before joining. Needs JoinTestScript and
 * JoinTestSecond on the server.
 *
 * <p>Arguments: the port, and the file or pipe that the console of the server reads.
 */
public class BeforeJoinCheck {

  interface Check {
    void run() throws Exception;
  }

  private static int port;
  private static Path console;
  private static final List<String> FAILED =
      java.util.Collections.synchronizedList(new ArrayList<>());

  public static void main(String[] args) throws Exception {
    port = Integer.parseInt(args[0]);
    console = Path.of(args[1]);

    try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
      List<Future<?>> running = new ArrayList<>();
      running.add(pool.submit(() -> check("not asked: joins directly", () -> joins("Nobody"))));
      running.add(pool.submit(() -> check("skipIf", () -> joins("Skipped"))));
      running.add(pool.submit(() -> check("form with every input", BeforeJoinCheck::allInputs)));
      running.add(pool.submit(() -> check("steps, back, answers of both", BeforeJoinCheck::steps)));
      running.add(
          pool.submit(() -> check("notice, then a second script", BeforeJoinCheck::notice)));
      running.add(pool.submit(() -> check("confirmation: yes and no", BeforeJoinCheck::confirm)));
      running.add(pool.submit(() -> check("many buttons with inputs", BeforeJoinCheck::multi)));
      running.add(pool.submit(() -> check("dialog list", BeforeJoinCheck::list)));
      running.add(pool.submit(() -> check("server links", BeforeJoinCheck::links)));
      running.add(pool.submit(() -> check("a finished dialog", BeforeJoinCheck::raw)));
      running.add(pool.submit(() -> check("timeout", BeforeJoinCheck::timeout)));
      running.add(pool.submit(() -> check("timeout while a script hangs", BeforeJoinCheck::hangs)));
      running.add(pool.submit(() -> check("error in the handler", BeforeJoinCheck::errorFirst)));
      running.add(pool.submit(() -> check("error in a button", BeforeJoinCheck::errorButton)));
      running.add(pool.submit(() -> check("form that was not opened", BeforeJoinCheck::forgets)));
      running.add(pool.submit(() -> check("dialog without a way on", BeforeJoinCheck::noButton)));
      running.add(
          pool.submit(() -> check("dialog the game can't read", BeforeJoinCheck::unreadable)));
      running.add(
          pool.submit(() -> check("leaving with the last button", BeforeJoinCheck::leaves)));
      running.add(pool.submit(() -> check("pages of a list", BeforeJoinCheck::pages)));
      running.add(
          pool.submit(() -> check("deciding later from elsewhere", BeforeJoinCheck::later)));
      running.add(
          pool.submit(() -> check("quitting while waiting, then again", BeforeJoinCheck::quits)));
      for (Future<?> one : running) {
        one.get();
      }
    }
    check("40 players at once", BeforeJoinCheck::crowd);
    check("reload while waiting", BeforeJoinCheck::reload);
    check("reload of all scripts while joining", BeforeJoinCheck::reloadAll);
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  private static void check(String name, Check check) {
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

  static void console(String line) throws Exception {
    Files.writeString(console, line + "\n", java.nio.file.StandardOpenOption.WRITE);
  }

  private static Bot asked(String name, String title) throws Exception {
    Bot bot = new Bot(name, port);
    bot.await("dialog " + title, b -> b.dialogText().startsWith(title));
    that(!bot.playing, "joined before the answer");
    return bot;
  }

  private static void joined(Bot bot) throws Exception {
    bot.await("joining", b -> b.playing && b.heard("ANSWERS"));
    that(bot.unreadable.isEmpty(), "unreadable packets " + bot.unreadable);
  }

  private static void kicked(Bot bot, String message) throws Exception {
    bot.await("kick " + message, 8, b -> b.kicked != null);
    that(bot.kicked.contains(message), "kicked with " + bot.kicked);
    that(!bot.playing, "still joined");
  }

  private static void joins(String name) throws Exception {
    try (Bot bot = new Bot(name, port)) {
      joined(bot);
      that(bot.dialogs == 0, "was asked");
    }
  }

  private static void allInputs() throws Exception {
    try (Bot bot = asked("AllInputs", "Welcome")) {
      that(bot.dialogText().contains("Hello AllInputs en_US"), bot.dialogText());
      that(bot.dialogText().contains("Shiny"), bot.dialogText());
      that(bot.dialogText().contains("Sharp"), bot.dialogText());
      that(bot.dialog.getAsJsonArray("inputs").size() == 6, "inputs " + bot.dialog);
      bot.press("Join", Map.of("nick", "Taken", "age", 33));
      bot.await("the error", b -> b.dialogText().contains("Name is taken"));
      that(
          bot.dialog.toString().contains("\"initial\":\"Taken\""), "typed text lost " + bot.dialog);
      that(bot.dialog.toString().contains("33"), "slider lost " + bot.dialog);
      int shown = bot.dialogs;
      bot.press("Join", Map.of("nick", "Alex", "rules", false));
      bot.await("the form again", b -> b.dialogs > shown);
      that(!bot.playing, "joined without the rules");
      // Values a changed client could send
      bot.press(
          "Join",
          Map.of(
              "nick",
              "Alexander the very Great",
              "about",
              "secret",
              "rules",
              true,
              "age",
              9000,
              "half",
              0.7f,
              "team",
              "Hacked"));
      joined(bot);
      that(
          bot.heard("ANSWERS nick=Alexander the ve rules=true age=60.0 half=0.7 team=Red extra=7"),
          bot.chat.toString());
      bot.await("onJoin", b -> b.heard("ONJOIN Alexander the ve"));
      that(bot.dialog == null, "dialog left open");
    }
  }

  private static void steps() throws Exception {
    try (Bot bot = asked("Steps", "Step 1")) {
      bot.press("Next", Map.of("a", "one"));
      bot.await("step 2", b -> b.dialogText().startsWith("Step 2"));
      bot.press("Back", Map.of("b", "tw"));
      bot.await("step 1", b -> b.dialogText().startsWith("Step 1"));
      that(bot.dialog.toString().contains("\"initial\":\"one\""), "typed text lost " + bot.dialog);
      com.google.gson.JsonObject old = bot.dialog;
      bot.press("Next");
      bot.press(old, "Next", Map.of("a", "late")); // a double click
      bot.await("step 2 again", b -> b.dialogText().startsWith("Step 2"));
      Thread.sleep(200);
      bot.press(old, "Next", Map.of("a", "late")); // a click on a window that is gone
      Thread.sleep(200);
      bot.press("Done", Map.of("b", "two"));
      joined(bot);
      that(bot.heard("a=one b=two"), bot.chat.toString());
    }
  }

  private static void notice() throws Exception {
    try (Bot bot = asked("Notice", "News")) {
      bot.press("Continue");
      bot.await("the second script", b -> b.dialogText().startsWith("Second"));
      that(!bot.playing, "joined too early");
      bot.press("Fine");
      joined(bot);
    }
  }

  private static void confirm() throws Exception {
    try (Bot bot = asked("Confirm", "Rules")) {
      bot.press("Leave");
      kicked(bot, "Rules are needed");
    }
    try (Bot bot = asked("Confirm", "Rules")) {
      bot.press("I agree");
      joined(bot);
    }
  }

  private static void multi() throws Exception {
    try (Bot bot = asked("Multi", "Team")) {
      bot.press("Blue", Map.of("note", "much too long", "size", 0.3f));
      joined(bot);
      that(
          bot.heard("team=Blue note=much  news=true size=0.3 color=b")
              || bot.heard("team=Blue note=much news=true size=0.3 color=b"),
          bot.chat.toString());
    }
  }

  private static void list() throws Exception {
    try (Bot bot = asked("ListDialog", "More")) {
      com.google.gson.JsonObject inner =
          bot.dialog.get("dialogs").isJsonArray()
              ? bot.dialog.getAsJsonArray("dialogs").get(0).getAsJsonObject()
              : bot.dialog.getAsJsonObject("dialogs");
      int shown = bot.dialogs;
      bot.press(inner, "Send", Map.of("code", "wrong"));
      bot.await("the list again", b -> b.dialogs > shown);
      bot.press(inner, "Send", Map.of("code", "secret"));
      joined(bot);
      that(bot.heard("code=secret"), bot.chat.toString());
    }
  }

  private static void links() throws Exception {
    try (Bot bot = asked("Links", "Links")) {
      that(bot.dialog.get("type").getAsString().contains("server_links"), bot.dialog.toString());
      bot.press("Continue");
      joined(bot);
    }
  }

  private static void raw() throws Exception {
    try (Bot bot = asked("RawDialog", "Raw")) {
      bot.press("Send", Map.of("word", "x"));
      joined(bot);
      that(bot.heard("word=x"), bot.chat.toString());
    }
  }

  private static void timeout() throws Exception {
    long start = System.nanoTime();
    try (Bot bot = asked("Waits", "Wait here")) {
      kicked(bot, "Too slow");
      double seconds = (System.nanoTime() - start) / 1e9;
      that(seconds > 3.5 && seconds < 6, "after " + seconds);
    }
  }

  private static void hangs() throws Exception {
    try (Bot bot = asked("Hangs", "Hang")) {
      bot.press("Hang");
      kicked(bot, "Too slow");
      bot.await("the end", b -> b.closed);
    }
  }

  private static void errorFirst() throws Exception {
    try (Bot bot = new Bot("ErrorFirst", port)) {
      kicked(bot, "Something went wrong");
    }
  }

  private static void errorButton() throws Exception {
    try (Bot bot = asked("ErrorButton", "Oops")) {
      bot.press("Break");
      bot.await("a message", b -> b.dialogText().contains("Please try again"));
      bot.press("Join");
      joined(bot);
    }
  }

  private static void forgets() throws Exception {
    try (Bot bot = asked("Forgets", "Not opened")) {
      bot.press("Join");
      joined(bot);
    }
  }

  private static void noButton() throws Exception {
    try (Bot bot = new Bot("NoButton", port)) {
      kicked(bot, "Something went wrong");
    }
  }

  private static void unreadable() throws Exception {
    try (Bot bot = new Bot("Unreadable", port)) {
      kicked(bot, "Something went wrong");
    }
  }

  private static void leaves() throws Exception {
    try (Bot bot = asked("Leaves", "Leave?")) {
      that(bot.hasButton("Leave"), bot.dialog.toString());
      bot.escape();
      kicked(bot, "Disconnected");
    }
  }

  private static void pages() throws Exception {
    try (Bot bot = asked("Pages", "Pages")) {
      that(bot.dialogText().contains("Page 1 of 3") && !bot.hasButton("Item 12"), "page 1");
      bot.press("Next »");
      bot.await("page 2", b -> b.dialogText().contains("Page 2 of 3"));
      bot.press("Item 17");
      joined(bot);
      that(bot.heard("item=17"), bot.chat.toString());
    }
  }

  private static void later() throws Exception {
    try (Bot bot = asked("Later", "Checking")) {
      bot.press("Check");
      joined(bot);
    }
  }

  private static void quits() throws Exception {
    asked("Quits", "Wait here").close();
    Thread.sleep(300);
    try (Bot bot = asked("Quits", "Wait here")) {
      bot.press("Join");
      joined(bot);
    }
    Thread.sleep(500);
    try (Bot bot = asked("Quits", "Wait here")) {
      that(bot.dialogs == 1, "not asked again");
    }
  }

  private static void crowd() throws Exception {
    List<Bot> bots = new ArrayList<>();
    try {
      for (int i = 0; i < 40; i++) {
        bots.add(new Bot("Crowd" + i, port));
        Thread.sleep(10);
      }
      // Folia lets five players in each second, not in the order they came
      try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
        List<Future<?>> pressing = new ArrayList<>();
        for (Bot bot : bots) {
          pressing.add(
              pool.submit(
                  () -> {
                    bot.await("the question", 25, b -> b.dialogText().startsWith("Crowd"));
                    bot.press("Join", Map.of("who", bot.name));
                    return null;
                  }));
        }
        for (Future<?> one : pressing) {
          one.get();
        }
      }
      for (Bot bot : bots) {
        bot.await("joining", 20, b -> b.playing);
      }
    } finally {
      bots.forEach(Bot::close);
    }
    Thread.sleep(500);
  }

  private static void reload() throws Exception {
    try (Bot bot = asked("Reloads", "Wait here");
        Bot online = asked("Leaves", "Leave?")) {
      online.press("Join");
      joined(online);
      console("js reload JoinTestScript");
      kicked(bot, "Please join again");
      that(online.playing && !online.closed, "an online player was disconnected");
    }
    Thread.sleep(500);
    try (Bot bot = asked("Reloads", "Wait here")) {
      bot.press("Join");
      joined(bot);
    }
  }

  private static void reloadAll() throws Exception {
    console("js reload all");
    // Nobody may slip in while the scripts are not there
    for (int i = 0; i < 12; i++) {
      try (Bot bot = new Bot("Waits", port)) {
        bot.await("dialog or kick", b -> b.playing || b.dialog != null || b.kicked != null);
        that(!bot.playing, "slipped in during the reload, try " + i);
      }
      Thread.sleep(40);
    }
  }
}
