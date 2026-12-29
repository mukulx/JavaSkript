// Items that do something: food, a sword that blocks, wings, a charm against death: /special

@FoliaSupport
public class ItemAbilitiesExample extends Script {

  private final Map<String, ItemBuilder> items = new TreeMap<>();

  @Override
  public void onEnable() {
    items.put(
        "snack",
        item(Material.STICK, "<gold>Crunchy stick\n<gray>Eat it for some speed")
            .food(5, 6) // as filling as bread
            .alwaysEdible()
            .consumeEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 30, 1))
            .cooldown(10, "special:snack")); // other sticks have no cooldown
    items.put(
        "tea",
        item(Material.FLOWER_POT, "<green>Calming tea\n<gray>Ends every effect")
            .drink()
            .consumeEffect(ConsumeEffect.clearAllStatusEffects())
            .remainder(Material.FLOWER_POT));
    items.put(
        "guard",
        item(Material.DIAMOND_SWORD, "<aqua>Guard\n<gray>Hold right click to block half")
            .blocks(0.5)
            .attackDamage(9)
            .fireproof());
    items.put(
        "crown",
        item(Material.GOLD_BLOCK, "<yellow>Crown\n<gray>Two more hearts")
            .wearable(EquipmentSlot.HEAD)
            .attribute(Attribute.MAX_HEALTH, 4, EquipmentSlotGroup.HEAD)
            .maxStack(1));
    items.put("wings", item(Material.FEATHER, "<white>Wings").glider().maxStack(1));
    items.put("charm", item(Material.EMERALD, "<green>Lucky charm").totem().glint(true));
    items.put(
        "drill",
        item(Material.IRON_PICKAXE, "<gray>Drill\n<dark_gray>Digs sand and dirt too")
            .mines(20, Tag.MINEABLE_SHOVEL)
            .maxDamage(5000));

    commands
        .create("special")
        .permission("special.use")
        .argument(CommandArgs.choice("item", items::keySet))
        .executesPlayer(
            (player, ctx) -> {
              items.get(ctx.getString("item")).give(player);
              ctx.replySuccess("Have fun!");
            })
        .register();
  }
}
