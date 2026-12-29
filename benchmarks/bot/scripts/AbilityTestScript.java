// Items with every ability of ItemBuilder, for AbilityCheck: /ability <name>, /abilitystate, ...

@FoliaSupport
public class AbilityTestScript extends Script {

  private final Map<String, Supplier<ItemBuilder>> items = new LinkedHashMap<>();

  @Override
  public void onEnable() {
    PotionEffect speed = new PotionEffect(PotionEffectType.SPEED, 600, 1);
    items.put("snack", () -> plain(Material.STICK).food(5, 2).remainder(Material.BOWL)
        .consumeEffect(speed).cooldown(5, "test:snack"));
    items.put("fast", () -> plain(Material.STICK).food(3, 1).alwaysEdible().consumeSeconds(0.3));
    items.put("fast2", () -> plain(Material.STICK).alwaysEdible().food(3, 1).consumeSeconds(0.3));
    items.put("tea", () -> plain(Material.PAPER).drink().consumeSeconds(0.5)
        .consumeEffect(ConsumeEffect.clearAllStatusEffects()).consumeEffect(0, speed));
    items.put("notfood", () -> plain(Material.BREAD).removeData("food", "consumable"));
    items.put("guard", () -> plain(Material.DIAMOND_SWORD).blocks());
    items.put("halfguard", () -> plain(Material.DIAMOND_SWORD).blocks(0.5));
    items.put("charm", () -> plain(Material.GOLD_NUGGET).totem());
    items.put("charm2", () -> plain(Material.GOLD_NUGGET).totem(speed));
    items.put("crown", () -> plain(Material.PAPER).wearable(EquipmentSlot.HEAD)
        .attribute(Attribute.MAX_HEALTH, 4, EquipmentSlotGroup.HEAD));
    items.put("robe", () -> plain(Material.PAPER).wearable(EquipmentSlot.CHEST, "diamond"));
    items.put("wings", () -> plain(Material.FEATHER).glider());
    items.put("wingedplate", () -> plain(Material.IRON_CHESTPLATE).glider());
    items.put("blade", () -> plain(Material.STICK).attackDamage(9).attackSpeed(1.6)
        .maxDamage(50).weapon(3, 5).swing(SwingAnimation.Animation.STAB, 10));
    items.put("swords", () -> plain(Material.STONE_SWORD).damage(7).maxStack(16).amount(16));
    items.put("ruler", () -> plain(Material.DIAMOND_PICKAXE)
        .attribute(Attribute.BLOCK_BREAK_SPEED, 1, EquipmentSlotGroup.MAINHAND));
    items.put("spade", () -> plain(Material.STICK).mines(12, Tag.MINEABLE_SHOVEL)
        .mines(100, Material.STONE, Material.OAK_LOG));
    items.put("breaker", () -> plain(Material.STICK).mines(1000, Material.STONE)
        .canBreak(Material.STONE).canBreak(Tag.LOGS).canPlaceOn(Tag.DIRT));
    items.put("looks", () -> plain(Material.STICK).itemModel("minecraft:diamond").glint(true)
        .rarity(ItemRarity.EPIC).tooltipStyle("mypack:gold").hideInTooltip("lore", "enchantments")
        .hideInTooltip(DataComponentTypes.UNBREAKABLE).unbreakable().fireproof().enchantable(15)
        .repairableWith(Material.STICK, Material.DIAMOND));
    items.put("secret", () -> plain(Material.STICK).hideTooltip());
    items.put("byname", () -> plain(Material.STICK).data("jukebox_playable", "'minecraft:pigstep'")
        .data("minecraft:repair_cost", "7").data("intangible_projectile")
        .data(DataComponentTypes.MAX_STACK_SIZE, 5)
        .data(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor().color(Color.RED)));
    items.put("mixed", () -> item(Material.IRON_SWORD, "<red>Mixed\n<gray>one\n<gray>two").food(2, 1)
        .enchant(Enchantment.SHARPNESS, 3).pdc("a", "b").blocks().appendLore("three").damage(5)
        .cooldown(3).cooldown(0).name("<gold>" + safe("<red>x")).unbreakable());

    // Item_guard sees the item "guard" before joining
    dialogs.beforeJoin(visitor -> {
      if (visitor.name().startsWith("Item_")) {
        visitor.form("Items").item(items.get(visitor.name().substring(5)).get(), "look")
            .button("OK", visitor::allow).open();
      }
    });

    commands.create("ability").argument(CommandArgs.choice("item", items::keySet))
        .executesPlayer((player, ctx) -> {
          String name = ctx.getString("item");
          player.getInventory().clear();
          player.clearActivePotionEffects();
          player.closeInventory();
          player.getInventory().setItemInMainHand(items.get(name).get().build());
          send(player, "given " + name);
        }).register();
    command("abilitystate", (player, args) -> send(player, state(player)));
    command("abilityset", (player, args) -> set(player, args[0], Integer.parseInt(args[1])));
    command("abilityself", (player, args) -> check(player));
    command("abilitywarn", (player, args) -> {
      for (int i = 0; i < 3; i++) {
        ItemStack made = plain(Material.STICK).data("no_such_thing", "1").food(1, 1).build();
        send(player, "still food " + made.hasData(DataComponentTypes.FOOD));
      }
      try {
        plain(Material.STICK).data("food", "{nutrition:lots}");
      } catch (IllegalArgumentException e) {
        send(player, "says: " + safe(e.getMessage()));
      }
    });
    command("abilityfill", (player, args) -> {
      player.getInventory().clear();
      items.values().forEach(each -> player.getInventory().addItem(each.get().build()));
      send(player, "filled");
    });
    command("abilitysame", (player, args) -> {
      List<String> lost = new ArrayList<>();
      items.forEach((name, each) -> {
        ItemStack made = each.get().build();
        if (!player.getInventory().containsAtLeast(made, made.getAmount())) {
          lost.add(name);
        }
      });
      send(player, "lost " + lost + " of " + items.size());
    });
  }

  private static ItemBuilder plain(Material material) {
    return ItemBuilder.of(material);
  }

  private String state(Player player) {
    ItemStack hand = player.getInventory().getItemInMainHand();
    ItemStack head = player.getInventory().getHelmet();
    ItemStack chest = player.getInventory().getChestplate();
    return "state food=" + player.getFoodLevel()
        + " health=" + Math.round(player.getHealth() * 10) / 10.0
        + " max=" + player.getAttribute(Attribute.MAX_HEALTH).getValue()
        + " damage=" + player.getAttribute(Attribute.ATTACK_DAMAGE).getValue()
        + " speed=" + Math.round(player.getAttribute(Attribute.ATTACK_SPEED).getValue() * 10) / 10.0
        + " hand=" + hand.getAmount() + "x" + hand.getType() + ":" + hand.getDataOrDefault(DataComponentTypes.DAMAGE, 0)
        + " head=" + (head == null ? "none" : head.getType())
        + " chest=" + (chest == null ? "none" : chest.getType())
        + " cooldown=" + (player.getCooldown(items.get("snack").get().build()) > 0)
        + " stickcooldown=" + (player.getCooldown(Material.STICK) > 0)
        + " blocking=" + player.isBlocking() + " gliding=" + player.isGliding()
        + " effects=" + player.getActivePotionEffects().stream().map(e -> e.getType().getKey().getKey()).sorted().toList()
        + " dead=" + player.isDead() + ";";
  }

  private void set(Player player, String what, int value) {
    switch (what) {
      case "food" -> player.setFoodLevel(value);
      case "health" -> player.setHealth(value);
      case "speed" -> player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 600, 0));
      case "hurt" -> {
        player.setNoDamageTicks(0);
        player.damage(value);
      }
      case "hit" -> {
        // From the front, as shields only help there
        Location front = player.getLocation().add(player.getLocation().getDirection().setY(0).multiply(1.5));
        Pig pig = player.getWorld().spawn(front, Pig.class, each -> each.setAI(false));
        player.setNoDamageTicks(0);
        player.damage(value, pig);
        pig.remove();
      }
      case "pig" -> player.getWorld().spawn(player.getLocation().add(1, 0, 0), Cow.class, each -> {
        each.setAI(false);
        each.getAttribute(Attribute.MAX_HEALTH).setBaseValue(100);
        each.setHealth(100);
      });
      case "piglife" -> player.getNearbyEntities(5, 5, 5).stream().filter(Cow.class::isInstance).forEach(each -> {
        send(player, "cow " + ((Cow) each).getHealth());
        each.remove();
      });
      case "mode" -> player.setGameMode(value == 2 ? GameMode.ADVENTURE : GameMode.SURVIVAL);
      case "blocks" -> {
        Block below = player.getLocation().getBlock().getRelative(2, 0, 0);
        below.setType(Material.STONE);
        below.getRelative(0, 0, 1).setType(Material.GLASS);
        send(player, "blocks " + below.getX() + " " + below.getY() + " " + below.getZ());
      }
      case "blockstate" -> {
        Block below = player.getLocation().getBlock().getRelative(2, 0, 0);
        send(player, "now " + below.getType() + " " + below.getRelative(0, 0, 1).getType());
      }
      case "up" -> player.teleportAsync(player.getLocation().add(0, 60, 0));
      case "ground" -> player.teleportAsync(player.getWorld().getSpawnLocation());
      default -> {}
    }
    send(player, "done " + what + " " + value);
  }

  /** What needs no player: saving, stacking, and changes made before and after through the meta. */
  private void check(Player player) {
    List<String> wrong = new ArrayList<>();
    items.forEach((name, each) -> {
      ItemStack made = each.get().build();
      ItemStack again = each.get().build();
      if (!made.isSimilar(again)) wrong.add(name + " does not stack");
      if (!ItemStack.deserializeBytes(made.serializeAsBytes()).equals(made)) wrong.add(name + " changes when saved");
      if (!ItemBuilder.from(made).build().equals(made)) wrong.add(name + " changes in from()");
      if (!each.get().clone().build().equals(made)) wrong.add(name + " changes in clone()");
      ItemStack named = ItemBuilder.from(made).name("n").lore("l").build();
      for (var type : made.getDataTypes()) {
        String key = type.getKey().getKey();
        if (key.equals("custom_name") || key.equals("lore")) continue;
        if (!named.hasData(type)) wrong.add(name + " loses " + key + " with a name");
        else if (type instanceof DataComponentType.Valued<?> valued
            && !made.getData(valued).equals(named.getData(valued))) wrong.add(name + " changes " + key);
      }
    });

    // Every component that some material has, moved to a stick and through the meta
    Set<String> seen = new TreeSet<>();
    for (Material material : Material.values()) {
      if (material.isLegacy() || !material.isItem() || material.isAir()) continue;
      ItemStack from = new ItemStack(material);
      for (var type : material.getDefaultDataTypes()) {
        if (!seen.add(type.getKey().getKey())) continue;
        ItemStack stick = new ItemStack(Material.STICK);
        // The default of the item itself is not copied, so write it into the item first
        if (type instanceof DataComponentType.Valued<?> valued) move(from, stick, valued);
        else if (type instanceof DataComponentType.NonValued flag) stick.setData(flag);
        else continue; // Paper has no way to write this one yet
        ItemStack built = ItemBuilder.from(stick).name("n").glint(true).build();
        if (type instanceof DataComponentType.Valued<?> valued
            ? !Objects.equals(stick.getData(valued), built.getData(valued)) && !type.getKey().getKey().equals("enchantment_glint_override")
            : !built.hasData(type)) {
          wrong.add("component " + type.getKey().getKey() + " is lost, from " + material);
        }
        ItemStack without = ItemBuilder.of(material).removeData(type).name("n").build();
        if (without.hasData(type)) wrong.add("component " + type.getKey().getKey() + " stays on " + material);
      }
    }
    ItemStack pick = items.get("ruler").get().build();
    int modifiers = pick.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS).modifiers().size();
    if (modifiers != 3) wrong.add("the pickaxe has " + modifiers + " attributes instead of 3");
    ItemStack spade = items.get("spade").get().build();
    BlockData stone = Material.STONE.createBlockData();
    if (stone.getDestroySpeed(spade) != 100f) wrong.add("stone speed " + stone.getDestroySpeed(spade));
    if (!stone.isPreferredTool(spade)) wrong.add("no drops of stone");
    if (Material.DIRT.createBlockData().getDestroySpeed(spade) != 12f) wrong.add("dirt speed");
    if (Material.GLASS.createBlockData().getDestroySpeed(spade) != 1f) wrong.add("glass speed");
    for (Runnable mistake : List.<Runnable>of(
        () -> plain(Material.STICK).canBreak(Material.DIAMOND),
        () -> plain(Material.STICK).itemModel("Not A Key"),
        () -> plain(Material.STICK).cooldown(2, "Not A Key"))) {
      try {
        mistake.run();
        wrong.add("a mistake is not reported");
      } catch (IllegalArgumentException expected) {
        // As it should be
      }
    }
    send(player, "self {n} components, wrong {wrong}", "n", seen.size(), "wrong", wrong);
  }

  private static <T> void move(ItemStack from, ItemStack to, DataComponentType.Valued<T> type) {
    to.setData(type, from.getData(type));
  }
}
