// Repeat, delay and do slow work in the background. 20 ticks are one second.

@FoliaSupport
public class SchedulerExample extends Script {

  @Override
  public void onEnable() {
    every(20 * 60, () -> broadcast("<yellow>This message appears every minute"));

    command("countdown", this::countdown);
    command("calculate", this::calculate);
  }

  private void countdown(Player player) {
    for (int i = 0; i < 5; i++) {
      int left = 5 - i;
      later(player, 1 + i * 20, () -> actionBars.sendMini(player, "<gold>Countdown: " + left));
    }
    later(player, 101, () -> actionBars.sendMini(player, "<green>Go!"));
  }

  private void calculate(Player player) {
    send(player, "<gray>Calculating...");
    async(
        () -> {
          long sum = LongStream.rangeClosed(1, 100_000_000).sum(); // the server keeps running
          later(player, 1, () -> send(player, "<aqua>Result: " + sum)); // back to the player
        });
  }
}
