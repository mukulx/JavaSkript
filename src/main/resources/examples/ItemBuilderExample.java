// Items with names, enchantments, colors, effects and hidden data: /customitem

@FoliaSupport
public class ItemBuilderExample extends Script {

  private final Map<String, ItemBuilder> items = new TreeMap<>();

  @Override
  public void onEnable() {
    items.put(
        "sword",
        item(Material.NETHERITE_SWORD, "<gold><bold>EXCALIBUR\n<gray>Pulled from stone")
            .enchant(Enchantment.SHARPNESS, 6)
            .unbreakable()
            .flags(ItemFlag.HIDE_ATTRIBUTES)
            .pdc("ability", "lightning") // hidden data, see PDCExample
            .glow());
    items.put(
        "tunic",
        item(Material.LEATHER_CHESTPLATE, "<light_purple>Royal tunic").color(140, 20, 220));
    items.put(
        "potion",
        item(Material.POTION, "<aqua>Elixir of the wind")
            .potionColor(Color.AQUA)
            .addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 30, 2)));
    items.put(
        "book",
        item(Material.WRITTEN_BOOK, "<gold>Ancient tome")
            // For everything the builder has no method for
            .meta(
                BookMeta.class,
                book -> {
                  book.setTitle("Ancient tome");
                  book.setAuthor("JavaSkript");
                  book.addPage("In the beginning there was only bytecode...");
                }));

    commands
        .create("customitem")
        .permission("customitem.use")
        .argument(CommandArgs.choice("item", items::keySet))
        .executesPlayer(
            (player, ctx) -> {
              items.get(ctx.getString("item")).give(player);
              ctx.replySuccess("Have fun!");
            })
        .register();
  }
}
