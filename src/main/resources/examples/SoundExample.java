// Play sounds. Try /soundexample and press Tab.

@FoliaSupport
public class SoundExample extends Script {

  private SoundHelper sounds;
  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("simple", p -> sounds.play(p, Sound.ENTITY_EXPERIENCE_ORB_PICKUP));
    demos.put("loud", p -> sounds.play(p, Sound.BLOCK_BELL_USE, SoundHelper.Volume.LOUD, 1));
    demos.put("place", p -> sounds.playAt(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER));
    demos.put("nearby", p -> sounds.playInRadius(p.getLocation(), 10, Sound.BLOCK_BELL_USE));
    demos.put("everyone", p -> sounds.broadcast(Sound.ENTITY_ENDER_DRAGON_GROWL));
    demos.put("success", p -> SoundHelper.Quick.success(p));
    demos.put("error", p -> SoundHelper.Quick.error(p));
    demos.put("melody", this::melody);
    demos.put("stop", p -> sounds.stopAll(p));

    commands
        .create("soundexample")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }

  private void melody(Player player) {
    float[] notes = {
      SoundHelper.Pitch.C, SoundHelper.Pitch.D, SoundHelper.Pitch.E, SoundHelper.Pitch.F
    };
    for (int i = 0; i < notes.length; i++) {
      float note = notes[i];
      // Never use Thread.sleep for a pause: it freezes the whole server
      later(player, 1 + i * 5, () -> sounds.play(player, Sound.BLOCK_NOTE_BLOCK_HARP, 1, note));
    }
  }
}
