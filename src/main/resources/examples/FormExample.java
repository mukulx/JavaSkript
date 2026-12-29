// Windows with icons, inputs and buttons. No import lines and no resource pack needed.

@FoliaSupport
public class FormExample extends Script {

  @Override
  public void onEnable() {
    command("hub", this::openHub);
    on(
        PlayerJoinEvent.class,
        e -> send(e.getPlayer(), "<icon:heart> <gold>Welcome! Type <white>/hub"));
  }

  private void openHub(Player player) {
    form("<icon:nether_star> <gold>Server Hub")
        .text(p -> "<icon:head:" + p.getName() + "> Hello <yellow>" + p.getName())
        .text(p -> "<icon:gold_ingot> <gray>Coins: <yellow>" + data(p).getInt("coins"))
        .button(Material.DIAMOND_SWORD, "Kits\nItems to start with", this::openKits)
        .button(Material.PLAYER_HEAD, "Players", this::openPlayers)
        .button(Material.COMPARATOR, "Settings", this::openSettings)
        .command("<icon:clock> Time", "/time query daytime")
        .link("<icon:link> Website", "https://papermc.io")
        .open(player);
  }

  private void openKits(Player player) {
    form("<gold>Kits")
        .item(Material.IRON_SWORD, "<white>Fighter\n<gray>A sword and some bread")
        .button(Material.IRON_SWORD, "<green>Take it", this::giveKit)
        .back(this::openHub)
        .open(player);
  }

  private void giveKit(Player player) {
    player.getInventory().addItem(new ItemStack(Material.IRON_SWORD));
    player.getInventory().addItem(new ItemStack(Material.BREAD, 8));
    send(player, "<icon:check> <green>Have fun!");
  }

  private void openPlayers(Player viewer) {
    form("<gold>Players")
        .list(
            Bukkit.getOnlinePlayers(),
            player -> player,
            Player::getName,
            (who, player) -> send(who, player.getName() + " has " + data(player).getInt("coins")))
        .back(this::openHub)
        .open(viewer);
  }

  private void openSettings(Player player) {
    form("<gold>Settings")
        .textField("nick", "Nickname", player.getName(), 16)
        .toggle("chat", "Show chat", true)
        .slider("volume", "Volume", 0, 100, 50, 5)
        .choice("color", "Color", "Red", "Green", "Blue")
        .button(Material.LIME_DYE, "<green>Save", this::save)
        .back(this::openHub)
        .open(player);
  }

  private void save(Player player, Answers answers) {
    String nick = answers.text("nick");
    if (nick.length() < 3) {
      answers.retry("<icon:warning> <red>The nickname is too short");
      return;
    }
    data(player).set("volume", answers.whole("volume"));
    player.displayName(Component.text(nick));
    send(player, "<green>Saved. Your color is {color}", "color", answers.text("color"));
  }
}
