import io.papermc.paper.advancement.AdvancementDisplay;

// Your own advancement tab and pop-ups, without a data pack. Try /advancementexample

public class AdvancementExample extends Script {

  private AdvancementHelper advancements;
  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    advancements
        .createRoot("quests", CustomAdvancement.Backgrounds.ADVENTURE)
        .title("<gold>Server quests")
        .description("Begin your journey")
        .icon(Material.BOOK)
        .register();
    advancements
        .create("dragon_slayer")
        .title("<dark_purple>Dragon Slayer")
        .description("Defeat the dragon")
        .icon(Material.DRAGON_HEAD)
        .challenge()
        .parent(advancements.createKey("quests"))
        .onComplete((player, advancement) -> player.giveExp(1000))
        .register();
    advancements
        .create("geologist")
        .title("<aqua>Geologist")
        .description("Find diamond and netherite")
        .icon(Material.DIAMOND)
        .goal()
        .parent(advancements.createKey("quests"))
        .criteria("diamond", "netherite")
        .requireAll()
        .register();

    demos.put("grant", p -> advancements.grant(p, "dragon_slayer"));
    demos.put("revoke", p -> advancements.revoke(p, "dragon_slayer"));
    demos.put("diamond", p -> advancements.grant(p, "geologist", "diamond"));
    demos.put("netherite", p -> advancements.grant(p, "geologist", "netherite"));
    demos.put(
        "progress",
        p ->
            send(
                p,
                "<gray>Geologist: "
                    + (int) advancements.getProgressPercent(p, advancements.createKey("geologist"))
                    + "%"));
    demos.put(
        "toast",
        p ->
            advancements.toast(
                p,
                Material.NETHER_STAR,
                "<gold>Level 100 reached!",
                AdvancementDisplay.Frame.CHALLENGE));

    commands
        .create("advancementexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }
}
