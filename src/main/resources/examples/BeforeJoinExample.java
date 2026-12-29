// Asks new players a few things before they are in the world.
// Change it to what your server needs: every dialog type and input works here.

@FoliaSupport
public class BeforeJoinExample extends Script {

  @Override
  public void onEnable() {
    dialogs
        .beforeJoin(this::askRules)
        .skipIf(visitor -> data(visitor).getBoolean("welcomed"))
        .timeout(120, "<red>You took too long. Please join again.");
  }

  // Runs in the background: it may wait for a database or website, but must not touch the world.
  // Every dialog of the builders works with visitor.button(...)
  private void askRules(JoiningPlayer visitor) {
    visitor.show(
        dialogs
            .confirmation("<gold>Rules", "No cheating, no griefing, be nice.")
            .onYes(visitor.button("<green>I agree", () -> askDetails(visitor)))
            .onNo(visitor.button("<red>Leave", () -> visitor.kick("<red>See you another time!"))));
  }

  private void askDetails(JoiningPlayer visitor) {
    visitor
        .form("<gold>Welcome, " + visitor.name())
        .text("<gray>You can change this later")
        .textField("nick", "Nickname", visitor.name(), 16)
        .choice("team", "Team", "Red", "Blue")
        .slider("volume", "Music volume", 0, 100, 50, 5)
        .toggle("tips", "Show me tips", true)
        .button(
            Material.LIME_DYE,
            "<green>Join",
            answers -> {
              if (answers.text("nick").length() < 3) {
                answers.retry("<red>The nickname is too short"); // keeps what was typed
                return;
              }
              visitor.onJoin(this::welcome).allow();
            })
        .open();
  }

  // The real player, right after they joined
  private void welcome(Player player) {
    Answers answers = dialogs.joinAnswers(player);
    player.displayName(Component.text(answers.text("nick")));
    data(player).set("welcomed", true);
    data(player).set("volume", answers.whole("volume"));
    send(player, "<green>Welcome to team {team}!", "team", answers.text("team"));
  }
}
