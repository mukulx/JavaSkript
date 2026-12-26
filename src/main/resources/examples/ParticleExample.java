// Every particle of Minecraft, in one line. Try /particledemo and press Tab.
//
// /showparticle <text> shows any particle you type, e.g.  dust red size:2 circle:2

@FoliaSupport
public class ParticleExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    // The name and any options, once
    demos.put("hearts", p -> particle(p, "heart", 5));
    demos.put("dust", p -> particle(p, "dust #ff8800 size:2 count:30 spread:1"));
    demos.put("fade", p -> particle(p, "dust red blue size:2 count:30 spread:1"));
    demos.put("item", p -> particle(p, "item diamond count:20 speed:0.2"));
    demos.put("block", p -> particle(p, "block gold_block count:40"));
    demos.put("ring", p -> particle(p, "flame circle:2"));
    demos.put("burst", p -> particle(p, "end_rod sphere:1 outward:0.2 up:1"));

    // Again and again, until the time is over or the player leaves
    demos.put("helix", p -> particle(p, "dust rainbow helix:1,2 spin:10 duration:100"));
    demos.put("heart", p -> particle(p, "dust red heart:2 up:3 facing duration:100"));
    demos.put("halo", p -> particle(p, "end_rod circle:0.4 up:2.1 gap:0.4 name:halo every:5"));
    demos.put("halo_off", p -> particles.remove("halo"));

    // With code: shapes together, and changes while it runs
    demos.put(
        "portal",
        p ->
            particle("dust purple")
                .shape(Shape.circle(1.5).and(Shape.star(5, 1.5)).rotate(90, 0, 0).move(0, 1.5, 3))
                .facing(true)
                .duration(100)
                .spawn(p.getLocation()));
    demos.put(
        "wave",
        p ->
            particle("flame")
                .every(1)
                .duration(20)
                .each(wave -> wave.shape(Shape.circle(0.5 + wave.runs() * 0.3)))
                .onEnd(() -> send(p, "<gold>Boom!"))
                .spawn(p.getLocation()));
    demos.put(
        "beam",
        p ->
            particle("electric_spark")
                .line(
                    p.getEyeLocation(),
                    p.getEyeLocation().add(p.getLocation().getDirection().multiply(10))));

    // Only in newer versions of Minecraft, with another particle for the old ones
    demos.put("geyser", p -> particle("geyser").orElse("splash").spawn(p.getLocation()));
    demos.put("clear", p -> particles.removeAll());

    commands
        .create("particledemo")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
    commands
        .create("showparticle")
        .permission("particle.show")
        .argument(CommandArgs.greedyString("particle"))
        .executesPlayer(
            (player, ctx) -> {
              try {
                particle(player, ctx.getString("particle"));
              } catch (IllegalArgumentException e) {
                ctx.replyError(e.getMessage()); // says what is wrong with the text
              }
            })
        .register();
  }
}
