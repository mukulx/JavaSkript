// Bars at the top of the screen. Try /bossbarexample and press Tab.

@FoliaSupport
public class BossBarExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("simple", p -> bossBars.showMini(p, "<gradient:green:blue>Hello", 0.5f));
    demos.put("timed", p -> bossBars.showTimed(p, "Gone in 5 seconds", 100));
    demos.put("countdown", p -> bossBars.showCountdown(p, "Countdown", 10));
    demos.put("loading", this::loading);
    demos.put(
        "builder",
        p ->
            bossBars
                .builder()
                .mini("<gold>Custom bar")
                .progress(0.75f)
                .color(BossBar.Color.YELLOW)
                .style(BossBar.Overlay.NOTCHED_10)
                .duration(100)
                .show(p));
    demos.put("everyone", p -> bossBars.broadcastTimed("Hello everyone!", 100));
    demos.put("hide", p -> bossBars.hide(p));

    commands
        .create("bossbarexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }

  private void loading(Player player) {
    bossBars.show(player, "Loading...", 0, BossBar.Color.RED);
    for (int i = 1; i <= 10; i++) {
      int step = i;
      later(
          player,
          i * 10,
          () -> {
            bossBars.updateProgress(player, step / 10f);
            bossBars.updateText(player, "Loading " + step * 10 + "%");
          });
    }
    later(player, 140, () -> bossBars.hide(player));
  }
}
