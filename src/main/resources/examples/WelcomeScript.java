// The smallest useful script: greet players when they join.

@FoliaSupport
public class WelcomeScript extends Script {

  @Override
  public void onEnable() {
    on(
        PlayerJoinEvent.class,
        e -> send(e.getPlayer(), "<gold>Welcome, " + e.getPlayer().getName()));
  }
}
