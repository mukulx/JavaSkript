import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Opens dialogs, reloads their script before anyone presses a button, and checks that the old
 * version leaves memory and that its buttons do nothing. Needs LeakTestScript on the server.
 *
 * <p>Arguments: the port, and the file or pipe that the console of the server reads.
 */
public class LeakCheck {

  private static final List<String> FAILED = new ArrayList<>();
  private static Path console;
  private static Bot bot;

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(args[0]);
    console = Path.of(args[1]);
    console("js disable BeforeJoinExample");
    console("op Leaker"); // others are kicked for so many commands
    Thread.sleep(1000);
    bot = new Bot("Leaker", port).await("joining", 20, b -> b.playing);
    Thread.sleep(500);
    // Without any dialog: threads that a script starts keep it for a while on Java 21
    int before = 0;
    List<Integer> counts = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      reload();
      before = Math.max(before, alive());
      counts.add(before);
    }
    Bot.log("without dialogs: " + counts);

    for (String way :
        List.of(
            "notice",
            "confirmation",
            "multi",
            "list",
            "custom",
            "chained",
            "confirm",
            "input",
            "form")) {
      int opened = bot.dialogs;
      bot.command("leak " + way);
      bot.await(way, b -> b.dialogs > opened);
      JsonObject old = bot.dialog;
      Thread.sleep(150);
      reload();
      int now = alive();
      press(old);
      Thread.sleep(200);
      boolean ran = bot.heard("pressed");
      result(way, now <= before && !ran && !bot.closed, now + " versions, pressed: " + ran);
      before = Math.max(before, now);
      bot.chat.clear();

      // A button that is still in use has to work
      int again = bot.dialogs;
      bot.command("leak " + way);
      bot.await(way, b -> b.dialogs > again);
      press(bot.dialog);
      bot.await("the button", b -> way.equals("list") || b.heard("pressed"));
      bot.chat.clear();
    }

    for (String name : List.of("LeakShow", "LeakForm")) {
      try (Bot joining = new Bot(name, port)) {
        joining.await("the question", b -> b.dialogText().startsWith("before"));
        reload();
        joining.await("the message", b -> b.kicked != null);
      }
      int now = alive();
      result("before joining, " + name, now <= before, now + " versions");
      before = Math.max(before, now);
    }
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  /** Press the first button, also of a dialog that is long gone. */
  private static void press(JsonObject dialog) throws Exception {
    JsonObject button = null;
    for (String place : List.of("yes", "action")) {
      if (button == null && dialog.has(place)) {
        button = dialog.getAsJsonObject(place);
      }
    }
    if (button == null && dialog.has("actions")) {
      button = dialog.getAsJsonArray("actions").get(0).getAsJsonObject();
    }
    if (button != null) { // a list only opens other dialogs
      bot.press(dialog, Bot.plain(button.get("label")), java.util.Map.of());
    }
  }

  private static int alive() throws Exception {
    bot.chat.removeIf(line -> line.startsWith("alive "));
    bot.command("leak alive");
    bot.await("the count", 10, b -> b.heard("alive "));
    String line = bot.chat.stream().filter(l -> l.startsWith("alive ")).findFirst().orElseThrow();
    return Integer.parseInt(line.substring(6));
  }

  private static void reload() throws Exception {
    console("js reload LeakTestScript");
    Thread.sleep(700);
  }

  private static void result(String name, boolean right, String what) {
    if (!right) {
      FAILED.add(name);
    }
    Bot.log((right ? "ok     " : "FAILED ") + name + ": " + what);
  }

  private static void console(String line) throws Exception {
    Files.writeString(console, line + "\n", StandardOpenOption.WRITE);
  }
}
