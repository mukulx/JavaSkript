// /restarttimer <seconds> shows a countdown to everyone and then kicks them for the restart.

@FoliaSupport
public class RestartTimerCommand extends Script {

  @Override
  public void onEnable() {
    commands
        .create("restarttimer")
        .permission("restarttimer.use")
        .argument(CommandArgs.integer("seconds", 1, 3600))
        .executes(
            (sender, ctx) -> {
              start(ctx.getInt("seconds"));
              send(sender, "<green>The restart timer is running");
            })
        .register();
  }

  private void start(int seconds) {
    for (Player player : Bukkit.getOnlinePlayers()) {
      bossBars.showCountdown(
          player, "Server restart", seconds, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
    }
    later(
        seconds * 20L,
        () -> {
          for (Player player : Bukkit.getOnlinePlayers()) {
            later(player, 1, () -> player.kick(Players.parse("<red><bold>Server is restarting")));
          }
        });
  }
}
