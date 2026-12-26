// Several classes in one file. The public class is the script, the others help it.
// Other scripts may use the same names: every script is on its own.

@FoliaSupport
public class MultiClassExample extends Script {

  private final Visits visits = new Visits();

  @Override
  public void onEnable() {
    on(PlayerJoinEvent.class, e -> visits.add(e.getPlayer()));
    on(PlayerQuitEvent.class, e -> visits.remove(e.getPlayer()));
    command("multiclassexample", player -> visits.lines().forEach(line -> send(player, line)));
  }
}

/** Remembers who came when. */
class Visits {

  private final Map<UUID, Visit> visits = new ConcurrentHashMap<>();

  void add(Player player) {
    visits.put(player.getUniqueId(), new Visit(player.getName(), Instant.now()));
  }

  void remove(Player player) {
    visits.remove(player.getUniqueId());
  }

  List<String> lines() {
    return visits.values().stream()
        .map(visit -> "<yellow>" + visit.name() + " <gray>is here for " + visit.minutes() + " min")
        .toList();
  }
}

record Visit(String name, Instant since) {

  long minutes() {
    return Duration.between(since, Instant.now()).toMinutes();
  }
}
