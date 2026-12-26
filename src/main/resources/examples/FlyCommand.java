// /fly for yourself, /fly <player> for others. Names are completed with Tab.

@FoliaSupport
public class FlyCommand extends Script {

  @Override
  public void onEnable() {
    commands
        .create("fly")
        .optionalArgument(CommandArgs.player("player"))
        .executesPlayer(
            (player, ctx) -> {
              Player target = ctx.getOrDefault("player", player);
              if (!target.equals(player) && !player.hasPermission("fly.others")) {
                send(player, "<red>You may not change flight for others");
                return;
              }
              later(target, 1, () -> toggle(target, player));
            })
        .register();
  }

  private void toggle(Player target, Player sender) {
    boolean fly = !target.getAllowFlight();
    target.setAllowFlight(fly); // also stops flying when it is turned off
    String state = fly ? "<green><bold>ENABLED" : "<red><bold>DISABLED";
    send(target, "<aqua>✈ Flight " + state);
    if (!target.equals(sender)) {
      send(sender, "<gray>Flight of " + target.getName() + ": " + state);
    }
  }
}
