// Minecraft's dialog windows: /dialogexample
//
// FormExample shows the shorter form(...), with icons and pages.

@FoliaSupport
public class DialogExample extends Script {

  @Override
  public void onEnable() {
    command("dialogexample", this::openMenu);
  }

  private void openMenu(Player player) {
    dialogs
        .multiAction("<gold>Server menu")
        .body("<gray>Hello <white>" + player.getName())
        .columns(2)
        .button("Notice", p -> dialogs.alert(p, "<gold>Notice", "<yellow>Just a message"))
        .button("Reset", p -> confirm(p, "<red>Reset everything?", () -> send(p, "<red>Reset!")))
        .button("Settings", this::openSettings)
        .button("Website", DialogActions.openUrl("https://papermc.io"))
        .exitAction("Close")
        .send(player);
  }

  private void openSettings(Player player) {
    dialogs
        .notice("<aqua>Settings")
        .textInput("nickname", "Nickname", player.getName(), 16)
        .booleanInput("notify", "Notifications?", true)
        .numberInput("volume", "Volume", 0f, 100f, 75f, 5f)
        .button(
            "<green>Save",
            (view, p) ->
                send(
                    p,
                    "<green>Saved "
                        + DialogResponses.text(view, "nickname").replace("<", "")
                        + ", volume "
                        + DialogResponses.number(view, "volume")))
        .send(player);
  }
}
