import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Measures what many holograms cost a Paper server and one player, with HologramTestScript.
 *
 * <p>Arguments: the port, the pipe that the console of the server reads, and how many holograms.
 */
public class HologramLoad {

  private static Bot bot;

  public static void main(String[] args) throws Exception {
    bot = new Bot("Tester", Integer.parseInt(args[0])).await("joining", 20, b -> b.playing);
    int count = Integer.parseInt(args[args.length - 1]);
    Files.writeString(Path.of(args[1]), "op Tester\n", StandardOpenOption.WRITE);
    Thread.sleep(8000);
    measure("none", 0);
    for (String kind : new String[] {"still", "items", "blocks", "all"}) {
      measure(kind, count);
    }
    Files.writeString(Path.of(args[1]), "tp Tester 5000 -60 0\n", StandardOpenOption.WRITE);
    Thread.sleep(3000);
    measure("nobody near", -1);
    System.exit(0);
  }

  private static void measure(String kind, int count) throws Exception {
    if (count >= 0) {
      bot.command("holo many " + (count == 0 ? "still" : kind) + " " + count);
    }
    Thread.sleep(2000);
    long bytes = bot.received;
    int packets = bot.packets.size();
    Thread.sleep(6000);
    double kilobytes = (bot.received - bytes) / 6000.0;
    double perSecond = (bot.packets.size() - packets) / 6.0;
    bot.chat.clear();
    bot.command("holo ticks");
    bot.await("the time", b -> b.chat.stream().anyMatch(line -> line.startsWith("tick ")));
    double tick =
        Double.parseDouble(
            bot.chat.stream().filter(l -> l.startsWith("tick ")).findFirst().get().substring(5));
    Bot.log(
        String.format(
            "%-12s %.2f ms a tick, %.1f KB and %.0f packets a second", kind, tick, kilobytes, perSecond));
  }
}
