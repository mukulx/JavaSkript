// NPCs without another plugin. They disappear when the script unloads. Try /mannequinexample

@FoliaSupport
public class MannequinExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put(
        "trader",
        p ->
            mannequins
                .create(p.getLocation())
                .name("<gold>Trader")
                .description("<gray>Right-click to talk")
                .skin(p) // or the name of a player
                .mainHandItem(Material.EMERALD)
                .immovable()
                .invulnerable()
                .onClick((who, npc) -> send(who, "<gold>[Trader] <white>Hello " + who.getName()))
                .spawn());
    demos.put(
        "statue",
        p ->
            mannequins
                .create(p.getLocation())
                .name("<aqua>Statue")
                .pose(Pose.SNEAKING)
                .chestplate(Material.NETHERITE_CHESTPLATE)
                .immovable()
                .invulnerable()
                .spawn());
    demos.put(
        "guard",
        p ->
            mannequins
                .create(p.getLocation())
                .name("<aqua>Guard")
                .lookAtPlayers(5)
                .walk(p.getLocation().add(8, 0, 0), p.getLocation())
                .talk(
                    Conversation.say("Halt!", "What brings you here?")
                        .answer("Just visiting", Conversation.say("Then enjoy your stay."))
                        .answer("Trouble!", (who, guard) -> guard.swingMainHand()))
                .spawn());
    demos.put("clear", p -> mannequins.removeAll());

    commands
        .create("mannequinexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }
}
