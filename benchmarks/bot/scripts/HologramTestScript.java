// Moving and clickable holograms for HologramCheck: /holo <step>

@FoliaSupport
public class HologramTestScript extends Script {

  private final Map<String, Consumer<Player>> steps = new TreeMap<>();
  private final List<Hologram> many = new ArrayList<>();
  private Hologram holo;
  private Location place;

  @Override
  public void onEnable() {
    steps.put("spin", p -> holo = at(p).line("<gold>Daily reward").item(stick(), 1).spin(2).spawn());
    steps.put("faster", p -> holo.spin(1));
    steps.put("stopspin", p -> holo.stopSpin());
    steps.put("block", p -> holo = at(p).block(Material.STONE).spin(2).spawn());
    steps.put("bob", p -> holo = at(p).item(stick(), 1).bob(0.2, 1).spawn());
    steps.put("stopbob", p -> holo.stopBob());
    steps.put(
        "door",
        p ->
            holo =
                at(p)
                    .blockFixed(Material.IRON_BLOCK, 1)
                    .blockFixed(Material.IRON_BLOCK, 1)
                    .lineSpacing(0.5)
                    .onClick(who -> say(who, "door clicked"))
                    .spawn());
    steps.put("open", p -> holo.slide(0, 3, 0, 1).then(() -> say(p, "open " + where(p))));
    steps.put("close", p -> holo.slide(0, -3, 0, 1).then(() -> say(p, "closed " + where(p))));
    steps.put(
        "turn",
        p -> holo.turn(90, 0.5).then(() -> say(p, "turned")).then(() -> say(p, "in order")));
    steps.put(
        "pop",
        p ->
            holo =
                at(p)
                    .line("Prize")
                    .item(stick(), 1)
                    .grow(0, 0)
                    .grow(1, 0.5)
                    .then(() -> say(p, "popped"))
                    .spawn());
    steps.put("shrink", p -> holo.grow(0, 0.5).then(holo::remove).then(() -> say(p, "shrunk")));
    steps.put(
        "button",
        p ->
            holo =
                at(p)
                    .line("<gold>Daily reward")
                    .item(new ItemStack(Material.CHEST), 2)
                    .onLeftClick(who -> say(who, "left " + who.getName()))
                    .onRightClick(who -> say(who, "right " + who.getName()))
                    .onRightClick(who -> owned(who, "click"))
                    .spin()
                    .spawn());
    steps.put(
        "broken",
        p ->
            holo =
                at(p)
                    .line("x")
                    .onClick(
                        who -> {
                          throw new IllegalStateException("on purpose");
                        })
                    .onClick(who -> say(who, "still works"))
                    .spawn());
    steps.put("unclick", p -> holo.clearClicks());
    steps.put(
        "secret",
        p ->
            holo =
                at(p)
                    .line("secret")
                    .onSpawn(display -> display.setVisibleByDefault(false))
                    .onClick(who -> say(who, "must not see this"))
                    .spawn());
    steps.put("still", p -> holo = at(p).line("still").item(stick()).block(Material.STONE).spawn());
    steps.put("grown", p -> holo.setLine(0, "a much longer line of text"));
    steps.put("size", p -> ((ItemHologramLine) holo.getLines().get(1)).scale(2.0));
    steps.put("jump", p -> holo.teleport(place.clone().add(2, 0, 0)));
    steps.put("stopall", p -> holo.stopMoving());
    steps.put("facade", p -> Holograms.create(place(p), "shared").spin().spawn());
    steps.put(
        "far",
        p -> {
          // Twice in a row, while the first one is still on its way
          holo = at(p).line("far").item(stick()).spin().onClick(who -> {}).spawn();
          holo.teleport(place.clone().add(3000, 0, 0));
          holo.teleport(place.clone().add(6000, 0, 0));
        });
    steps.put(
        "journey",
        p -> {
          holo = at(p).line("far").item(stick()).spin().onClick(who -> {}).spawn();
          holo.slideTo(place.clone().add(1500, 0, 0), 3).then(() -> say(p, "there " + where(p)));
        });
    steps.put("remove", p -> holo.remove());
    steps.put("clear", p -> holograms.removeAll());
    steps.put(
        "list",
        p -> say(p, "listed " + holograms.getAll().size()));
    steps.put("world", this::otherWorld);
    steps.put("ticks", this::ticks);

    commands
        .create("holo")
        .argument(CommandArgs.greedyString("step"))
        .executesPlayer(
            (player, ctx) -> {
              String[] step = ctx.getString("step").split(" ");
              if (step[0].equals("count")) {
                count(player, place.clone().add(Integer.parseInt(step[1]), 0, 0));
              } else if (step[0].equals("many")) {
                many(player, step[1], Integer.parseInt(step[2]));
              } else {
                steps.get(step[0]).accept(player);
              }
              say(player, "ran " + step[0]);
            })
        .register();
  }

  private void say(Player player, String text) {
    send(player, "{text}", "text", text);
  }

  private ItemStack stick() {
    return new ItemStack(Material.STICK);
  }

  private Location place(Player player) {
    Location at = player.getLocation().toBlockLocation().add(3.5, 2, 0.5);
    at.setRotation(0, 0);
    return at;
  }

  private Hologram at(Player player) {
    place = place(player);
    return holograms.create(place);
  }

  private String where(Player player) {
    Location now = holo.getLocation();
    boolean right = Bukkit.isOwnedByCurrentRegion(now);
    return String.format(
        Locale.ROOT, "%.3f %.3f %s", now.getX() - place.getX(), now.getY() - place.getY(), right);
  }

  private void owned(Player player, String what) {
    say(player, what + " owned " + Bukkit.isOwnedByCurrentRegion(holo.getLocation()));
  }

  /** Displays and click areas around a place, saved ones included. */
  private void count(Player player, Location at) {
    // Holograms come back a tick after their chunk has loaded
    at.getWorld()
        .getChunkAtAsync(at)
        .thenAccept(
            chunk -> {
              chunk.addPluginChunkTicket(Bukkit.getPluginManager().getPlugin("JavaSkript"));
              countLoaded(player, at);
            });
  }

  private void countLoaded(Player player, Location at) {
    Bukkit.getRegionScheduler()
        .runDelayed(
            Bukkit.getPluginManager().getPlugin("JavaSkript"),
            at,
            task -> {
              int displays = 0;
              int areas = 0;
              for (Entity entity : at.getWorld().getNearbyEntities(at, 8, 8, 8)) {
                displays += entity instanceof Display ? 1 : 0;
                areas += entity instanceof Interaction ? 1 : 0;
              }
              say(player, "there are " + displays + " and " + areas);
              at.getChunk()
                  .removePluginChunkTicket(Bukkit.getPluginManager().getPlugin("JavaSkript"));
            },
            10);
  }

  /** A row of holograms, to measure what they cost. */
  private void many(Player player, String kind, int count) {
    many.forEach(Hologram::remove);
    many.clear();
    Location corner = place(player).add(0, 1, -10);
    for (int i = 0; i < count; i++) {
      Location at = corner.clone().add(i % 20, i / 400, i / 20 % 20);
      Hologram one = holograms.create(at);
      switch (kind) {
        case "still" -> one.item(stick());
        case "items" -> one.item(stick()).spin();
        case "blocks" -> one.block(Material.STONE).spin();
        case "all" -> one.line("text").item(stick()).spin().bob().onClick(who -> {});
        default -> throw new IllegalArgumentException(kind);
      }
      many.add(one.spawn());
    }
  }

  /** Milliseconds a tick took on average over the last 5 seconds, on Paper. */
  private void ticks(Player player) {
    long[] times = Bukkit.getTickTimes();
    say(player, "tick " + Arrays.stream(times).average().orElse(0) / 1e6);
  }

  private void otherWorld(Player player) {
    World world = Bukkit.createWorld(new WorldCreator("holotest").type(WorldType.FLAT));
    Location at = new Location(world, 0.5, 0, 0.5);
    holo = holograms.create(at).item(stick()).spin().slide(0, 5, 0, 3).onClick(p -> {}).spawn();
    scheduler.runLater(
        () -> {
          say(player, "unloaded " + Bukkit.unloadWorld(world, false));
          scheduler.runLater(
              () -> {
                holo.spin(1);
                holo.remove();
                say(player, "world is gone");
              },
              20);
        },
        20);
  }
}
