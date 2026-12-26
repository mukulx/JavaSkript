// Menus with pages, a back button and buttons that do something: /guiexample
//
// Items cannot be taken out. ShopExample shows prices and live items.

@FoliaSupport
public class GUIExample extends Script {

  private Menu main;

  @Override
  public void onEnable() {
    main =
        menu("<gold>Menu examples", 3)
            .border(Material.GRAY_STAINED_GLASS_PANE)
            .item(11, Material.CHEST, "<green>Kits", this::openKits)
            .item(13, Material.ENDER_CHEST, "<aqua>All blocks\n<gray>With pages", this::openBlocks)
            .item(15, Material.BARRIER, "<red>Close", Player::closeInventory);
    command("guiexample", main::open);
  }

  private void openKits(Player viewer) {
    menu("<green>Kits", 3)
        .item(
            13,
            item(Material.IRON_SWORD, "<white>Fighter\n<gray>Click to take it").glow(),
            player -> {
              Players.give(player, new ItemStack(Material.IRON_SWORD));
              player.closeInventory();
              send(player, "<green>Have fun!");
            })
        .back(main)
        .open(viewer);
  }

  private void openBlocks(Player viewer) {
    menu("<aqua>Blocks", 6)
        .list(
            Stream.of(Material.values()).filter(m -> m.isItem() && m.isSolid()).limit(200).toList(),
            block -> item(block, "<white>" + block.name()),
            (player, block) -> send(player, "<gray>You clicked " + block.name()))
        .back(main)
        .open(viewer);
  }
}
