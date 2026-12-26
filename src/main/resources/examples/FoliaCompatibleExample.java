// Works on Paper and Folia. @FoliaSupport tells JavaSkript so, and Folia shows no warning.
//
// On Folia every player and entity belongs to a region with its own thread. Inside an event or a
// command you are on the right one. To change a player afterwards, use later(player, ticks, ...).

@FoliaSupport
public class FoliaCompatibleExample extends Script {

  @Override
  public void onEnable() {
    on(
        PlayerJoinEvent.class,
        e -> {
          Player player = e.getPlayer();
          later(player, 40, () -> send(player, "<green>This script works on Paper and Folia!"));
        });
  }
}
