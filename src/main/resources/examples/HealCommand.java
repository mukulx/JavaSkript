// A command in one line: /heal

@FoliaSupport
public class HealCommand extends Script {

  @Override
  public void onEnable() {
    command(
        "heal",
        player -> {
          Players.heal(player);
          Players.feed(player);
          send(player, "<green>You have been healed");
        });
  }
}
