// Commands with subcommands, checked arguments and Tab completion: /mywarp

@FoliaSupport
public class CommandAPIExample extends Script {

  private final Map<String, Location> warps = new ConcurrentHashMap<>();

  @Override
  public void onEnable() {
    commands
        .create("mywarp")
        .aliases("mywarps")
        .description("Teleport to a warp")
        // /mywarp <name>
        .argument(CommandArgs.choice("name", warps::keySet))
        .executesPlayer(
            (player, ctx) -> {
              player.teleportAsync(warps.get(ctx.getString("name")));
              ctx.replySuccess("Welcome to " + safe(ctx.getString("name")));
            })
        // /mywarp set <name>
        .subcommand(
            "set",
            sub ->
                sub.permission("mywarp.admin")
                    .argument(CommandArgs.string("name"))
                    .executesPlayer(
                        (player, ctx) -> {
                          warps.put(ctx.getString("name"), player.getLocation());
                          ctx.replySuccess("Warp saved");
                        }))
        // /mywarp delete <name>
        .subcommand(
            "delete",
            sub ->
                sub.permission("mywarp.admin")
                    .argument(CommandArgs.choice("name", warps::keySet))
                    .executes(
                        (sender, ctx) -> {
                          warps.remove(ctx.getString("name"));
                          ctx.replySuccess("Warp deleted");
                        }))
        .register();

    // Numbers have a range, players have to be online: /givexp <player> <1-1000>
    commands
        .create("givexp")
        .permission("givexp.use")
        .argument(CommandArgs.player("player"))
        .argument(CommandArgs.integer("amount", 1, 1000))
        .executes(
            (sender, ctx) -> {
              Player target = ctx.getPlayer("player");
              later(target, 1, () -> target.giveExp(ctx.getInt("amount")));
              ctx.replySuccess("Gave " + ctx.getInt("amount") + " XP to " + target.getName());
            })
        .register();
  }
}
