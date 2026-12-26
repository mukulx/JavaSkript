// Hidden data on items and mobs. It survives restarts, and players cannot see or change it.
// /hyperion gives a sword with extra damage, /titan spawns a boss with a special drop.

@FoliaSupport
public class PDCExample extends Script {

  private PDCHelper pdc;

  @Override
  public void onEnable() {
    command(
        "hyperion",
        player ->
            item(Material.NETHERITE_SWORD, "<gold>Hyperion Blade\n<red>+25 fire damage")
                .pdc("bonus_damage", 25.0)
                .give(player));

    command(
        "titan",
        player -> {
          Zombie zombie = player.getWorld().spawn(player.getLocation(), Zombie.class);
          zombie.customName(Players.parse("<red><bold>Inferno Titan"));
          pdc.set(zombie, "boss_drops", 3);
        });

    on(
        EntityDamageByEntityEvent.class,
        e -> {
          if (e.getDamager() instanceof Player player) {
            ItemStack weapon = player.getInventory().getItemInMainHand();
            double bonus = pdc.getDouble(weapon, "bonus_damage", 0);
            if (bonus > 0) {
              e.setDamage(e.getDamage() + bonus);
              e.getEntity().setFireTicks(100);
            }
          }
        });

    on(
        EntityDeathEvent.class,
        e -> {
          int drops = pdc.getInt(e.getEntity(), "boss_drops", 0);
          if (drops > 0) {
            e.getDrops().add(new ItemStack(Material.NETHERITE_INGOT, drops));
            broadcast("<gold>The <red>Inferno Titan</red> was defeated!");
          }
        });
  }
}
