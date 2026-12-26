// Right-click a blaze rod to throw a fireball every 10 seconds. The action bar shows the wait.

@FoliaSupport
public class CooldownExample extends Script {

  @Override
  public void onEnable() {
    on(
        PlayerInteractEvent.class,
        e -> {
          if (e.getAction().isRightClick()
              && e.getHand() == EquipmentSlot.HAND
              && e.getPlayer().getInventory().getItemInMainHand().getType() == Material.BLAZE_ROD) {
            fireball(e.getPlayer());
          }
        });
    command("fireball", this::fireball);

    // One cooldown for the whole server
    command(
        "party",
        player -> {
          if (cooldowns.isGlobalOnCooldown("party")) {
            send(player, "<red>Wait " + cooldowns.getGlobalRemainingSeconds("party") + "s");
            return;
          }
          cooldowns.setGlobal("party", Duration.ofSeconds(30));
          broadcast("<light_purple>" + player.getName() + " starts a party!");
        });
  }

  private void fireball(Player player) {
    if (cooldowns.isOnCooldown(player, "fireball")) {
      send(player, "<red>Wait " + cooldowns.getRemainingSeconds(player, "fireball") + "s");
      return;
    }
    cooldowns.set(player, "fireball", Duration.ofSeconds(10));
    cooldowns.startActionBarTicker(player, "fireball", "Fireball");
    player.launchProjectile(Fireball.class).setIsIncendiary(false);
  }
}
