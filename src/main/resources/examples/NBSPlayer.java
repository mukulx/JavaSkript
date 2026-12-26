import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

// Plays Note Block Studio songs: put .nbs files into plugins/JavaSkript/songs/ and use
// /nbsplayer play <name>, /nbsplayer stop or /nbsplayer reload.

public class NBSPlayer extends Script {

  private static final Path FOLDER = Path.of("plugins/JavaSkript/songs");
  private static final Sound[] INSTRUMENTS = {
    Sound.BLOCK_NOTE_BLOCK_HARP,
    Sound.BLOCK_NOTE_BLOCK_BASS,
    Sound.BLOCK_NOTE_BLOCK_BASEDRUM,
    Sound.BLOCK_NOTE_BLOCK_SNARE,
    Sound.BLOCK_NOTE_BLOCK_HAT,
    Sound.BLOCK_NOTE_BLOCK_GUITAR,
    Sound.BLOCK_NOTE_BLOCK_FLUTE,
    Sound.BLOCK_NOTE_BLOCK_BELL,
    Sound.BLOCK_NOTE_BLOCK_CHIME,
    Sound.BLOCK_NOTE_BLOCK_XYLOPHONE,
    Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE,
    Sound.BLOCK_NOTE_BLOCK_COW_BELL,
    Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO,
    Sound.BLOCK_NOTE_BLOCK_BIT,
    Sound.BLOCK_NOTE_BLOCK_BANJO,
    Sound.BLOCK_NOTE_BLOCK_PLING
  };

  private final Map<String, Song> songs = new ConcurrentSkipListMap<>();
  private final Map<UUID, TaskHandle> playing = new ConcurrentHashMap<>();

  /** Tempo is in song ticks per second; the notes are sorted by song tick. */
  record Song(String author, float tempo, NavigableMap<Integer, List<Note>> notes) {}

  record Note(int instrument, int key) {}

  @Override
  public void onEnable() {
    loadSongs();
    commands
        .create("nbsplayer")
        .subcommand(
            "play",
            sub ->
                sub.argument(CommandArgs.choice("song", songs::keySet))
                    .executesPlayer((player, ctx) -> play(player, ctx.getString("song"))))
        .subcommand("stop", sub -> sub.executesPlayer((player, ctx) -> stop(player)))
        .subcommand(
            "reload",
            sub ->
                sub.executes(
                    (sender, ctx) -> {
                      loadSongs();
                      send(sender, "<green>Songs: " + String.join(", ", songs.keySet()));
                    }))
        .register();
    on(PlayerQuitEvent.class, e -> stop(e.getPlayer()));
  }

  private void play(Player player, String name) {
    stop(player);
    Song song = songs.get(name);
    send(player, "<green>♪ " + name + " <gray>by " + song.author());
    double[] position = {0};
    playing.put(
        player.getUniqueId(),
        every(
            1,
            () -> {
              double from = position[0];
              position[0] += song.tempo() / 20;
              song.notes()
                  .subMap((int) Math.ceil(from), (int) Math.ceil(position[0]))
                  .values()
                  .forEach(notes -> notes.forEach(note -> playNote(player, note)));
              if (from > song.notes().lastKey()) {
                stop(player);
              }
            }));
  }

  private void stop(Player player) {
    TaskHandle task = playing.remove(player.getUniqueId());
    if (task != null) {
      task.cancel();
    }
  }

  private void playNote(Player player, Note note) {
    int instrument = note.instrument() < INSTRUMENTS.length ? note.instrument() : 0;
    double pitch = Math.pow(2, (note.key() - 45) / 12.0); // key 45 is the middle, pitch 1
    Players.sound(player, INSTRUMENTS[instrument], 1, (float) Math.clamp(pitch, 0.5, 2));
  }

  // ---------- Reading .nbs files: https://noteblock.studio/nbs ----------

  private void loadSongs() {
    songs.clear();
    FOLDER.toFile().mkdirs();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(FOLDER, "*.nbs")) {
      for (Path file : files) {
        try {
          String name = file.getFileName().toString().replace(".nbs", "").replace(' ', '_');
          songs.put(name, read(ByteBuffer.wrap(Files.readAllBytes(file))));
        } catch (RuntimeException e) {
          Bukkit.getLogger().warning("[NBSPlayer] " + file + " is not a valid song: " + e);
        }
      }
    } catch (IOException e) {
      Bukkit.getLogger().warning("[NBSPlayer] Could not read the songs: " + e);
    }
  }

  private static Song read(ByteBuffer in) {
    in.order(ByteOrder.LITTLE_ENDIAN);
    int version = 0;
    if (in.getShort() == 0) { // old files start with their length instead
      version = in.get();
      in.get(); // number of instruments
      if (version >= 3) {
        in.getShort(); // length
      }
    }
    in.getShort(); // layers
    text(in); // title
    String author = text(in);
    text(in); // original author
    text(in); // description
    float tempo = in.getShort() / 100f;
    skip(in, 3 + 5 * 4); // auto-save, time signature and statistics
    text(in); // imported file
    if (version >= 4) {
      skip(in, 4); // loop
    }

    NavigableMap<Integer, List<Note>> notes = new TreeMap<>();
    int tick = -1;
    for (int jump = in.getShort(); jump != 0; jump = in.getShort()) {
      tick += jump;
      while (in.getShort() != 0) { // the layer does not matter
        notes.computeIfAbsent(tick, t -> new ArrayList<>()).add(new Note(in.get(), in.get()));
        if (version >= 4) {
          skip(in, 4); // volume, panning and fine pitch
        }
      }
    }
    if (notes.isEmpty() || tempo <= 0) {
      throw new IllegalArgumentException("it has no notes");
    }
    return new Song(author, tempo, notes);
  }

  private static String text(ByteBuffer in) {
    byte[] bytes = new byte[in.getInt()];
    in.get(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static void skip(ByteBuffer in, int bytes) {
    in.position(in.position() + bytes);
  }
}
