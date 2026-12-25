// Everything common is imported automatically: this file needs no import lines.

@FoliaSupport
public class ShopExample extends Script {

  private Menu shop;

  @Override
  public void onEnable() {
    shop =
        menu("<gold>Shop")
            .border(Material.GRAY_STAINED_GLASS_PANE)
            .add(
                Material.DIAMOND,
                "<aqua>Diamond\n<gray>100 coins",
                p -> buy(p, Material.DIAMOND, 100))
            .add(Material.BREAD, "<gold>Bread\n<gray>5 coins", p -> buy(p, Material.BREAD, 5))
            .live(
                4, p -> item(Material.SUNFLOWER, "<yellow>" + data(p).getInt("coins") + " coins"));

    command("shop", player -> shop.open(player));
    command("players", this::openPlayers);
    command("nick", player -> ask(player, "Your new name?", name -> rename(player, name)));

    on(
        EntityDeathEvent.class,
        e -> {
          Player killer = e.getEntity().getKiller();
          if (killer != null) {
            data(killer).add("kills", 1);
            data(killer).add("coins", 10);
          }
        });

    sidebar("<gold><bold>My Server", this::lines);
  }

  private List<String> lines(Player player) {
    List<String> lines = new ArrayList<>();
    lines.add("");
    lines.add("<gray>Coins: <yellow>" + data(player).getInt("coins"));
    lines.add("<gray>Kills: <red>" + data(player).getInt("kills"));
    lines.add("");
    lines.add("<gold>Best players");
    top("kills", 3)
        .forEach(
            best ->
                lines.add(
                    "<gray>" + best.place() + ". <white>" + best.name() + " <red>" + best.text()));
    return lines;
  }

  private void buy(Player player, Material item, int price) {
    if (!data(player).take("coins", price)) {
      send(player, "<red>You need " + price + " coins");
      return;
    }
    player.getInventory().addItem(new ItemStack(item));
    send(player, "<green>Bought for " + price + " coins");
  }

  private void openPlayers(Player viewer) {
    menu("<gold>Players", 6)
        .list(
            Bukkit.getOnlinePlayers(),
            player -> ItemBuilder.skull(player).name("<yellow>" + player.getName()),
            (who, player) -> send(who, player.getName() + " has " + data(player).getInt("coins")))
        .refresh(20)
        .back(shop)
        .open(viewer);
  }

  private void rename(Player player, String name) {
    player.displayName(Component.text(name));
    send(player, "<green>You are now " + name.replace("<", ""));
  }
}
