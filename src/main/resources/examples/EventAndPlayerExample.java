// Events in one line, with filters and limits, and shortcuts for players.

@FoliaSupport
public class EventAndPlayerExample extends Script {

  @Override
  public void onEnable() {
    on(
        PlayerJoinEvent.class,
        e -> {
          Players.title(e.getPlayer(), "<gold><bold>WELCOME", "<gray>Enjoy your stay!");
          Players.sound(e.getPlayer(), Sound.ENTITY_PLAYER_LEVELUP);
        });

    // Only when the condition is true
    events.on(
        BlockBreakEvent.class,
        e -> e.getBlock().getType().name().endsWith("DIAMOND_ORE"),
        e -> Players.actionBar(e.getPlayer(), "<aqua>You found diamonds!"));

    // Only the first time
    events.once(
        PlayerInteractEvent.class,
        e -> send(e.getPlayer(), "<green>You are the first to click something!"));

    // Until 50 hits were shown or 5 minutes are over
    on(EntityDamageByEntityEvent.class, this::showDamage)
        .maxExecutions(50)
        .expireAfter(Duration.ofMinutes(5))
        .onExpire(() -> broadcast("<gray>Damage is not shown anymore"));
  }

  private void showDamage(EntityDamageByEntityEvent e) {
    if (e.getDamager() instanceof Player player) {
      Players.actionBar(player, String.format("<red>⚔ %.1f damage", e.getFinalDamage()));
    }
  }
}
