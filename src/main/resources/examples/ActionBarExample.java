// Text above the hotbar. Try /actionbarexample and press Tab.

@FoliaSupport
public class ActionBarExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("simple", p -> actionBars.sendMini(p, "<gold>Hello <red>❤"));
    demos.put("timed", p -> actionBars.sendMini(p, "<aqua>Five seconds", Duration.ofSeconds(5)));
    demos.put(
        "health", p -> actionBars.send(p, ActionBarHelper.Quick.healthBar(p.getHealth(), 20)));
    demos.put(
        "progress",
        p ->
            actionBars
                .progressBar()
                .current(75)
                .max(100)
                .prefix("<gold>⚡ Power: ")
                .showPercentage(true)
                .filledColor(NamedTextColor.YELLOW)
                .send(p, Duration.ofSeconds(5)));
    demos.put(
        "rainbow",
        p ->
            actionBars.sendAnimated(
                p,
                ActionBarHelper.Quick.rainbowAnimation("Rainbow text!"),
                5,
                Duration.ofSeconds(10)));
    demos.put("stay", p -> actionBars.sendPersistentMini(p, "<green>Until you use: clear"));
    demos.put("clear", p -> actionBars.clear(p));

    commands
        .create("actionbarexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }
}
