// /announce <message> with a centered banner, a title and a sound for everyone.

@FoliaSupport
public class AnnounceCommand extends Script {

  private static final String LINE = "<gradient:#ff6464:#ffc864>" + "▬".repeat(40);

  @Override
  public void onEnable() {
    commands
        .create("announce")
        .permission("announce.use")
        .argument(CommandArgs.greedyString("message"))
        .executes(
            (sender, ctx) -> {
              String message = ctx.getString("message");
              Bukkit.getOnlinePlayers().forEach(player -> announce(player, message));
              send(sender, "<green>Announcement sent to all players!");
            })
        .register();
  }

  private void announce(Player player, String message) {
    chat.sendCentered(player, LINE);
    chat.sendCentered(player, "<gradient:#ff6464:#ffc864><bold>ANNOUNCEMENT");
    chat.sendCentered(player, "<white>" + message);
    chat.sendCentered(player, LINE);
    Players.title(player, "<gradient:#ff6464:#ffc864>ANNOUNCEMENT", "<white>" + message);
    Players.sound(player, Sound.BLOCK_NOTE_BLOCK_CHIME);
  }
}
