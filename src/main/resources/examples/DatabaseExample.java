// Counts joins in a SQLite database without slowing the server down.
//
// For a few values per player, data(player) is shorter: see ShopExample.

@FoliaSupport
public class DatabaseExample extends Script {

  private DatabaseHelper database; // filled in before onEnable

  @Override
  public void onEnable() {
    // Async calls run one after another, so the table exists before the first player is saved
    database.executeUpdateAsync(
        """
        CREATE TABLE IF NOT EXISTS players (
          uuid TEXT PRIMARY KEY, name TEXT NOT NULL, join_count INTEGER, last_join INTEGER)
        """,
        null);
    on(PlayerJoinEvent.class, e -> count(e.getPlayer()));
  }

  private void count(Player player) {
    String uuid = player.getUniqueId().toString();
    database.executeUpdateAsync(
        """
        INSERT INTO players (uuid, name, join_count, last_join) VALUES (?, ?, 1, ?)
        ON CONFLICT(uuid) DO UPDATE SET
          name = excluded.name, join_count = join_count + 1, last_join = excluded.last_join
        """,
        null,
        uuid,
        player.getName(),
        System.currentTimeMillis());

    // The callback runs on the server again once the answer is there
    database.executeQueryAsync(
        "SELECT join_count FROM players WHERE uuid = ?",
        rows -> send(player, "<green>You joined " + rows.get(0).get("join_count") + " times"),
        uuid);
  }
}
