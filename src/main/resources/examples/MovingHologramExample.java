// Holograms that move and can be clicked. Try /holodemo crate, door, coin, button and clear

@FoliaSupport
public class MovingHologramExample extends Script {

  private final Map<String, Consumer<Location>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("crate", this::crate);
    demos.put("door", this::door);
    demos.put("coin", this::coin);
    demos.put("button", this::button);
    demos.put("clear", place -> holograms.removeAll());

    commands
        .create("holodemo")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer(
            (player, ctx) -> {
              Vector ahead = player.getLocation().getDirection().setY(0).normalize().multiply(3);
              Location place = player.getLocation().toBlockLocation().add(ahead).add(0, 2, 0);
              place.setRotation(0, 0);
              demos.get(ctx.getString("demo")).accept(place);
            })
        .register();
  }

  // Spins until a player clicks it, then spins faster and gives a reward
  private void crate(Location place) {
    Hologram crate =
        holograms
            .create(place)
            .line("<gold><bold>Daily reward")
            .line("<gray>Click to open")
            .item(new ItemStack(Material.CHEST), 2.5)
            .spin()
            .bob();
    crate.onClick(
        player -> {
          crate.clearClicks(); // only once
          crate.setLine(1, "<gray>Opening...");
          crate.spin(0.5); // seconds for one turn
          crate
              .grow(1.5, 2)
              .then(
                  () -> {
                    crate.remove();
                    player.give(new ItemStack(Material.DIAMOND, 3));
                    send(player, "<gold>You found 3 diamonds!");
                  });
        });
    crate.spawn();
  }

  // Slides up when clicked and closes again by itself. Players can walk through displays
  private void door(Location place) {
    Hologram door =
        holograms
            .create(place)
            .blockFixed(Material.OAK_PLANKS, 1) // 1 is as large as a real block
            .blockFixed(Material.OAK_PLANKS, 1)
            .lineSpacing(0.5); // no gap between the blocks
    Location open = place.clone().add(0, 2, 0);
    door.onClick(
        player -> {
          door.slideTo(open, 1); // seconds
          scheduler.runLater(() -> door.slideTo(place, 1), 80);
        });
    door.spawn();
  }

  // Pops up out of nothing, floats to the side and shrinks until it is gone
  private void coin(Location place) {
    Hologram coin = holograms.create(place).item(new ItemStack(Material.GOLD_INGOT), 2);
    coin.grow(0, 0) // starts invisible
        .grow(1, 0.5)
        .spin(1)
        .then(() -> coin.slide(3, 1, 0, 2).then(() -> coin.grow(0, 0.5).then(coin::remove)))
        .spawn();
  }

  // Left and right click do different things
  private void button(Location place) {
    int[] votes = {0};
    Hologram button =
        holograms.create(place).line("<green>Votes: 0").line("<gray>Right click +1, left click -1");
    button.onRightClick(player -> button.setLine(0, "<green>Votes: " + ++votes[0]));
    button.onLeftClick(player -> button.setLine(0, "<green>Votes: " + --votes[0]));
    button.spawn();
  }
}
