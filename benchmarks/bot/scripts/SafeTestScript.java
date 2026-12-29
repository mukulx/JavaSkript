// Shows what a player typed in every kind of text, for SafeCheck: /safetext <text>

@FoliaSupport
public class SafeTestScript extends Script {

  private TitleHelper titles;
  private Sidebar sidebar;

  @Override
  public void onEnable() {
    commands
        .create("safetext")
        .argument(CommandArgs.greedyString("text"))
        .executesPlayer(
            (player, ctx) -> {
              show(player, ctx.getString("text"));
              ctx.replySuccess("reply " + safe(ctx.getString("text")) + "|");
            })
        .register();
    command("safemenu", (player, args) -> menuOf(player, String.join(" ", args)));
    command("safeform", (player, args) -> formOf(player, String.join(" ", args)));
    command("unsafe", (player, args) -> send(player, "unsafe " + String.join(" ", args)));
  }

  private void show(Player player, String text) {
    broadcast("<gold>{who}: <white>{text}|", "who", player, "text", text);
    send(player, "&alegacy &l{text}|", "text", text);
    send(player, "<hover:show_text:'{text}'><click:suggest_command:'{text}'>inside", "text", text);
    send(player, "<click:run_command:'/x {text}'>runs", "text", text);
    send(player, "<click:copy_to_clipboard:'{text}'>copies", "text", text);
    send(player, "<click:open_url:'https://example.com/{text}'>opens", "text", text);
    chat.send(player, "chat " + safe(text) + "|");
    chat.builder().text("built " + safe(text) + "|").send(player);
    Players.msg(player, "players <red>" + safe(text) + "|");
    titles.send(player, "<red>title " + safe(text) + "|", "<gray>sub " + safe(text) + "|");
    actionBars.send(player, "<aqua>bar " + safe(text) + "|");
    bossBars.show(player, "<aqua>boss " + safe(text) + "|");
    if (sidebar != null) {
      sidebar.hideAll();
    }
    sidebar = sidebar("Safe", who -> List.of("<gray>side " + safe(text) + "|"));
    holograms.removeAll();
    holograms.create(player.getLocation().add(0, 1, 2), "<gold>holo " + safe(text) + "|").spawn();
  }

  private void menuOf(Player player, String text) {
    menu("menu " + safe(text) + "|")
        .add(Material.PAPER, "<gold>item " + safe(text) + "|\n<gray>lore " + safe(text) + "|")
        .open(player);
  }

  private void formOf(Player player, String text) {
    form("form " + safe(text) + "|")
        .text("<gray>body " + safe(text) + "|")
        .button("button " + safe(text) + "|", who -> send(who, "pressed"))
        .open(player);
  }
}
