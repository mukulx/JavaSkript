// Scripts cannot use each other's classes, but they can share variables and events.

@FoliaSupport
public class SharedVariablesAndEventsExample extends Script {

  private VariableHelper variables;

  @Override
  public void onEnable() {
    variables.set("motd", "Double XP weekend!"); // until the server stops
    if (!variables.hasPersistent("jackpot")) {
      variables.setPersistent("jackpot", 10_000); // saved to disk
    }

    // Any script can read them, for example with Variables.getString("motd", "")
    on(
        PlayerJoinEvent.class,
        e -> send(e.getPlayer(), "<yellow>" + Variables.getString("motd", "Welcome!")));

    // Any script can send an event with any values...
    command("quest", player -> events.fire("quest_done", player, "Dragon hunt", 50));

    // ...and any script can listen to it
    events.onCustom(
        "quest_done",
        ctx -> {
          long total = variables.increment("quests_done", 1);
          send(
              ctx.getPlayer(),
              "<green>Quest done: <gold>"
                  + ctx.get(1, String.class, "?")
                  + " <gray>(+$"
                  + ctx.get(2, Integer.class, 0)
                  + ", quest number "
                  + total
                  + ")");
        });
  }
}
