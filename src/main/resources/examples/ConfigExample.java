// A config file with comments, defaults, versions and a second file. /configexample shows it.
// Changes made by hand and their comments are kept.

@FoliaSupport
public class ConfigExample extends Script {

  @Override
  public void onEnable() {
    config.setHeader("ConfigExample", "Edit this file and run /js reload ConfigExample");
    config.addDefault("enabled", true, "Enable or disable this feature");
    config.addDefault("cooldown", 60, "Cooldown in seconds between uses");

    // Runs once for files that are older than version 2
    config.migrate(2, c -> c.addDefault("multiplier", 1.5, "Added in version 2"));

    config.addFileDefault("messages.yml", "welcome", "Welcome to the server", "Join message");

    command("configexample", this::show);
  }

  private void show(Player player) {
    config.set("uses", config.getInt("uses", 0) + 1); // saved in the background

    send(player, "<gold>Enabled: <yellow>" + config.getBoolean("enabled", true));
    send(player, "<gold>Cooldown: <yellow>" + config.getInt("cooldown", 60) + "s");
    send(player, "<gold>Message: <yellow>" + config.getString("messages.yml", "welcome", ""));
    send(player, "<gold>Uses: <yellow>" + config.getInt("uses", 0));
  }
}
