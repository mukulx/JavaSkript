// Placeholders for other plugins. Needs PlaceholderAPI.
//
//   %placeholderexample_server%   %placeholderexample_health%   %placeholderexample_online%

@FoliaSupport
public class PlaceholderExample extends Script {

  private PlaceholderHelper placeholders;

  @Override
  public void onEnable() {
    if (!placeholders.isPlaceholderAPIAvailable()) {
      Bukkit.getLogger().info("[PlaceholderExample] Install PlaceholderAPI to use this example");
      return;
    }
    placeholders.registerPlaceholder("server", "My Awesome Server");
    placeholders.registerPlaceholder(
        "online", (player, params) -> String.valueOf(Bukkit.getOnlinePlayers().size()));
    placeholders.registerPlaceholder(
        "health",
        (player, params) -> {
          Player online = player == null ? null : player.getPlayer();
          return online == null ? "offline" : String.format("%.1f", online.getHealth());
        });

    // Placeholders of other plugins work in your own text
    command(
        "status",
        player ->
            send(
                player,
                placeholders.parsePlaceholders(
                    player, "<gold>Health: <red>%placeholderexample_health%")));
  }
}
