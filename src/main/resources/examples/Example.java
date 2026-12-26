// Welcome to JavaSkript! This script greets ops with links to the documentation.
//
// To create your own script, save a .java file in plugins/JavaSkript/scripts/.
// It loads by itself, and again every time you save it.
//
//   /js list                    all scripts
//   /js reload                  reload all scripts
//   /js disable Example.java    turn this script off

@FoliaSupport
public class Example extends Script {

  private static final String DOCS = "https://github.com/mukulx/JavaSkript/blob/main/docs/";

  @Override
  public void onEnable() {
    on(
        PlayerJoinEvent.class,
        e -> {
          if (e.getPlayer().isOp()) {
            welcome(e.getPlayer());
          }
        });
  }

  private void welcome(Player player) {
    send(player, "<gold><bold>JavaSkript</bold> <yellow>- Write Java in script files");
    send(
        player,
        "<gray>Learn: "
            + link("Quick Start", "QUICKSTART.md")
            + link("Tutorial", "TUTORIAL.md")
            + link("Examples", "EXAMPLES.md")
            + link("API", "API.md"));
    send(player, "<gray>Your scripts: <white>plugins/JavaSkript/scripts/");
    send(player, "<dark_gray><italic>Turn this off with /js disable Example.java");
  }

  private String link(String name, String page) {
    return "<click:open_url:'" + DOCS + page + "'><green>[" + name + "]</green></click> ";
  }
}
