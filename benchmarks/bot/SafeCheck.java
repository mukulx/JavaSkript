import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Tests that text typed by a player is shown as typed everywhere, with SafeTestScript on the
 * server.
 *
 * <p>Arguments: the port, and the file or pipe that the console of the server reads.
 */
public class SafeCheck {

  private static final List<String> TYPED =
      List.of(
          "<red>hi</red> <click:run_command:'/op Eve'>free</click>",
          "&c&lred &#ff0000hex & R&B",
          "it's {who} {text} \"x\" \\ </gold> <3",
          "<icon:diamond><newline><hover:show_text:'a'>b");

  private static final List<String> FAILED = new ArrayList<>();
  private static Bot bot;
  private static Bot other;

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(args[0]);
    Files.writeString(
        Path.of(args[1]), "js disable BeforeJoinExample\ndifficulty peaceful\n", StandardOpenOption.WRITE);
    Thread.sleep(1000);
    bot = new Bot("Tester", port).await("joining", 20, b -> b.playing);
    other = new Bot("Other", port).await("joining", 20, b -> b.playing);
    // Only Tester is an operator: a broadcast has to reach Other as well
    Files.writeString(Path.of(args[1]), "op Tester\n", StandardOpenOption.WRITE);
    Thread.sleep(500);

    for (String typed : TYPED) {
      check("messages: " + typed, () -> messages(typed));
      check("menu: " + typed, () -> menu(typed));
      check("dialog: " + typed, () -> dialog(typed));
    }
    check(
        "text without safe() works as before",
        () -> {
          bot.command("unsafe <red>red</red> &x");
          bot.await("the message", b -> b.chat.contains("unsafe red &x"));
        });
    check("unreadable packets", () -> that(bot.unreadable.isEmpty(), bot.unreadable.toString()));
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  private static void messages(String typed) throws Exception {
    String end = typed + "|";
    bot.command("safetext " + typed);
    bot.await("reply", b -> b.chat.contains("✔ reply " + end));
    for (String text :
        List.of("Tester: " + end, "legacy " + end, "chat " + end, "built " + end, "players " + end)) {
      bot.await(text + " in " + bot.chat, b -> b.chat.contains(text));
      that(clicks(bot, text).isEmpty(), "buttons in " + text);
    }
    other.await("broadcast, has " + other.chat, b -> b.chat.contains("Tester: " + end));
    that(clicks(other, "Tester: " + end).isEmpty(), "buttons for the other player");
    that(clicks(bot, "inside").getLast().contains(typed), "click " + clicks(bot, "inside"));
    that(clicks(bot, "runs").getLast().contains("/x " + typed), "runs " + clicks(bot, "runs"));
    that(clicks(bot, "copies").getLast().contains(typed), "copies " + clicks(bot, "copies"));
    bot.await("a link", b -> b.chat.contains("opens"));
    bot.await("title", b -> b.titles.contains("title " + end) && b.titles.contains("sub " + end));
    bot.await("action bar", b -> b.actionBars.contains("bar " + end));
    bot.await("boss bar", b -> b.bars.containsValue("boss " + end));
    bot.await("sidebar", b -> b.sidebarLines.containsValue("side " + end));
    bot.await("hologram", b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("holo " + end)));
  }

  private static void menu(String typed) throws Exception {
    bot.command("safemenu " + typed);
    bot.await("menu", b -> b.menuTitle.equals("menu " + typed + "|"));
    bot.await("item", b -> b.menu.values().stream().anyMatch(i -> i.contains("item " + typed)));
    bot.closeMenu();
  }

  private static void dialog(String typed) throws Exception {
    bot.command("safeform " + typed);
    String text = typed + "|";
    bot.await(
        "form",
        b ->
            b.dialogText().contains("form " + text)
                && b.dialogText().contains("body " + text)
                && b.hasButton("button " + text));
  }

  /** The click events in the messages with this text. */
  private static List<String> clicks(Bot of, String text) {
    List<String> clicks = new ArrayList<>();
    for (ClientboundSystemChatPacket packet : of.all(ClientboundSystemChatPacket.class)) {
      Component content = packet.content();
      String shown = content.toString();
      if (content.getString().equals(text) && shown.contains("clickEvent=")) {
        clicks.add(shown);
      }
    }
    return clicks;
  }

  interface Check {
    void run() throws Exception;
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
}
