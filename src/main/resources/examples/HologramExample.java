// Floating text, items and blocks. They disappear when the script unloads. Try /hologramexample

@FoliaSupport
public class HologramExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put(
        "text",
        p ->
            above(p)
                .line("<gold><bold>✦ MY SERVER ✦")
                .line(() -> "<gray>Online: <green>" + Bukkit.getOnlinePlayers().size())
                .updateInterval(20) // text from () -> ... is refreshed every second
                .spawn());
    demos.put(
        "item",
        p ->
            above(p)
                .line("<light_purple>Excalibur")
                .item(new ItemStack(Material.NETHERITE_SWORD), 1.2, true)
                .glowing(true)
                .spawn());
    demos.put(
        "block",
        p ->
            above(p).line("<aqua>Altar").block(Material.ENCHANTING_TABLE).lineSpacing(0.4).spawn());
    demos.put("clear", p -> holograms.removeAll());

    commands
        .create("hologramexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }

  private Hologram above(Player player) {
    return holograms.create(player.getLocation().add(0, 2, 0));
  }
}
