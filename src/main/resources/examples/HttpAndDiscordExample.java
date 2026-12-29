// Web requests and Discord messages. They run in the background and never slow the server down.

@FoliaSupport
public class HttpAndDiscordExample extends Script {

  @Override
  public void onEnable() {
    config.addDefault("webhook", "", "Discord webhook URL; empty = no messages");

    on(PlayerJoinEvent.class, e -> discord(e.getPlayer(), "joined", 0x55FF55));
    on(PlayerQuitEvent.class, e -> discord(e.getPlayer(), "left", 0xFF5555));

    command(
        "zen",
        player ->
            Http.get(
                "https://api.github.com/zen",
                (status, body) ->
                    send(player, status == 200 ? "<gray><italic>" + safe(body) : "<red>No answer")));
  }

  private void discord(Player player, String action, int color) {
    String webhook = config.getString("webhook", "");
    if (webhook.isEmpty()) {
      return;
    }
    Http.discord(webhook)
        .title(player.getName() + " " + action + " the server")
        .color(color)
        .field("Online", String.valueOf(Bukkit.getOnlinePlayers().size()), true)
        .timestamp()
        .send();
  }
}
