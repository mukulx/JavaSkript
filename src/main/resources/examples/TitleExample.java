// Big text in the middle of the screen. Try /titleexample and press Tab.

@FoliaSupport
public class TitleExample extends Script {

  private TitleHelper titles;
  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("simple", p -> Players.title(p, "<gold>Title", "<gray>and subtitle"));
    demos.put("success", p -> p.showTitle(TitleHelper.Quick.success("It worked!")));
    demos.put("error", p -> p.showTitle(TitleHelper.Quick.error("Something went wrong!")));
    demos.put(
        "slow", // times are in ticks
        p ->
            titles
                .builder()
                .titleMini("<gradient:green:aqua>Take your time")
                .fadeIn(20)
                .stay(100)
                .fadeOut(20)
                .send(p));
    demos.put("everyone", p -> titles.broadcastMini("<red>Hello", "<white>everyone"));
    demos.put("clear", p -> titles.clear(p));

    commands
        .create("titleexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }
}
