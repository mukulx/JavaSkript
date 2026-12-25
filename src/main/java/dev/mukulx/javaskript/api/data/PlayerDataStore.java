package dev.mukulx.javaskript.api.data;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.data.PlayerData.Top;
import java.io.File;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Keeps {@link PlayerData} in memory while it is used and writes changes in the background. */
public final class PlayerDataStore implements Listener {

  private static final long SAVE_DELAY_MILLIS = 1000;
  private static final long TOP_AGE_NANOS = TimeUnit.SECONDS.toNanos(3);

  private final JavaSkriptPlugin plugin;
  private final File file;
  // The only thread that touches the connection. It never waits for anything else.
  private final ScheduledExecutorService database =
      Executors.newSingleThreadScheduledExecutor(
          task -> {
            Thread thread = new Thread(task, "JavaSkript-PlayerData");
            thread.setDaemon(true);
            return thread;
          });
  private Connection connection;

  // Weak, so that data stays the same object for as long as anyone uses it: online players and
  // unsaved changes below, and scripts that hold on to it
  private final Map<UUID, WeakReference<PlayerData>> loaded = new ConcurrentHashMap<>();
  private final Map<UUID, PlayerData> online = new ConcurrentHashMap<>();
  private final Set<PlayerData> unsaved = ConcurrentHashMap.newKeySet();
  private final AtomicBoolean saveQueued = new AtomicBoolean();
  private final Map<String, Ranking> rankings = new ConcurrentHashMap<>();
  private volatile boolean used;

  private record Ranking(List<Top> places, long time, AtomicBoolean refreshing) {}

  public PlayerDataStore(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "data/players.db");
    this.used = file.exists();
  }

  PlayerData get(UUID uuid) {
    used = true;
    WeakReference<PlayerData> existing = loaded.get(uuid);
    PlayerData data = existing != null ? existing.get() : null;
    if (data != null) {
      return data;
    }
    PlayerData[] result = new PlayerData[1];
    loaded.compute(
        uuid,
        (key, reference) -> {
          result[0] = reference != null ? reference.get() : null;
          if (result[0] != null) {
            return reference;
          }
          result[0] = new PlayerData(this, uuid, run(() -> read(uuid)));
          return new WeakReference<>(result[0]);
        });
    return result[0];
  }

  void changed(PlayerData data) {
    unsaved.add(data);
    if (!database.isShutdown() && saveQueued.compareAndSet(false, true)) {
      database.schedule(
          () -> {
            saveQueued.set(false);
            save();
          },
          SAVE_DELAY_MILLIS,
          TimeUnit.MILLISECONDS);
    }
  }

  List<Top> top(String key, int amount) {
    int limit = Math.max(1, Math.min(amount, 1000));
    String id = limit + ":" + key;
    Ranking ranking = rankings.get(id);
    if (ranking == null) {
      ranking = run(() -> rank(id, key, limit));
    } else if (System.nanoTime() - ranking.time() > TOP_AGE_NANOS
        && ranking.refreshing().compareAndSet(false, true)) {
      Ranking old = ranking;
      CompletableFuture.runAsync(() -> run(() -> rank(id, key, limit)))
          .whenComplete((done, error) -> old.refreshing().set(false));
    }
    return ranking.places();
  }

  private <T> T run(Callable<T> work) {
    CompletableFuture<T> result = new CompletableFuture<>();
    database.execute(
        () -> {
          try {
            result.complete(work.call());
          } catch (Throwable t) {
            result.completeExceptionally(t);
          }
        });
    try {
      return result.join();
    } catch (CompletionException e) {
      // Never continue with empty data: saving it would replace the real values
      throw new IllegalStateException("Player data is unavailable: " + e.getCause(), e.getCause());
    }
  }

  // ==========================================
  // Database thread
  // ==========================================

  private Connection connect() throws SQLException {
    if (connection == null || connection.isClosed()) {
      file.getParentFile().mkdirs();
      connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
      try (Statement statement = connection.createStatement()) {
        statement.execute("PRAGMA journal_mode=WAL");
        statement.execute("PRAGMA synchronous=NORMAL");
        statement.execute(
            "CREATE TABLE IF NOT EXISTS data (uuid TEXT NOT NULL, name TEXT NOT NULL,"
                + " value NOT NULL, bool INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (uuid, name))"
                + " WITHOUT ROWID");
        statement.execute("CREATE INDEX IF NOT EXISTS ranking ON data (name, value)");
      }
    }
    return connection;
  }

  private Map<String, Object> read(UUID uuid) throws SQLException {
    Map<String, Object> values = new HashMap<>();
    try (PreparedStatement query =
        connect().prepareStatement("SELECT name, value, bool FROM data WHERE uuid = ?")) {
      query.setString(1, uuid.toString());
      try (ResultSet rows = query.executeQuery()) {
        while (rows.next()) {
          Object value = rows.getObject(2);
          if (rows.getInt(3) != 0) {
            value = rows.getLong(2) != 0;
          } else if (value instanceof Integer number) {
            value = number.longValue();
          }
          values.put(rows.getString(1), value);
        }
      }
    }
    return values;
  }

  private void save() {
    Map<PlayerData, Set<String>> changes = new HashMap<>();
    for (PlayerData data : Set.copyOf(unsaved)) {
      // Removed first: a change made from here on adds it again
      unsaved.remove(data);
      changes.put(data, data.takeUnsaved());
    }
    if (changes.isEmpty()) {
      return;
    }
    try {
      write(changes);
    } catch (SQLException e) {
      plugin.getLogger().log(Level.SEVERE, "Could not save player data, trying again", e);
      changes.forEach(
          (data, keys) -> {
            data.saveAgain(keys);
            changed(data);
          });
    }
  }

  private void write(Map<PlayerData, Set<String>> changes) throws SQLException {
    Connection open = connect();
    open.setAutoCommit(false);
    try (PreparedStatement put =
            open.prepareStatement("INSERT OR REPLACE INTO data VALUES (?, ?, ?, ?)");
        PreparedStatement delete =
            open.prepareStatement("DELETE FROM data WHERE uuid = ? AND name = ?")) {
      for (Map.Entry<PlayerData, Set<String>> change : changes.entrySet()) {
        String uuid = change.getKey().getUniqueId().toString();
        for (String key : change.getValue()) {
          Object value = change.getKey().get(key);
          PreparedStatement statement = value != null ? put : delete;
          statement.setString(1, uuid);
          statement.setString(2, key);
          if (value != null) {
            statement.setObject(3, value instanceof Boolean on ? (Object) (on ? 1 : 0) : value);
            statement.setInt(4, value instanceof Boolean ? 1 : 0);
          }
          statement.addBatch();
        }
      }
      put.executeBatch();
      delete.executeBatch();
      open.commit();
    } catch (SQLException e) {
      open.rollback();
      throw e;
    } finally {
      open.setAutoCommit(true);
    }
  }

  private Ranking rank(String id, String key, int limit) throws SQLException {
    save();
    List<Top> places = new ArrayList<>();
    try (PreparedStatement query =
        connect()
            .prepareStatement(
                "SELECT d.uuid, d.value, n.value FROM data d"
                    + " LEFT JOIN data n ON n.uuid = d.uuid AND n.name = ?"
                    + " WHERE d.name = ? AND d.bool = 0 AND typeof(d.value) <> 'text'"
                    + " ORDER BY d.value DESC, d.uuid LIMIT ?")) {
      query.setString(1, PlayerData.NAME);
      query.setString(2, key);
      query.setInt(3, limit);
      try (ResultSet rows = query.executeQuery()) {
        while (rows.next()) {
          String name = rows.getString(3);
          places.add(
              new Top(
                  places.size() + 1,
                  UUID.fromString(rows.getString(1)),
                  name != null ? name : "Unknown",
                  rows.getDouble(2)));
        }
      }
    }
    Ranking ranking = new Ranking(List.copyOf(places), System.nanoTime(), new AtomicBoolean());
    rankings.put(id, ranking);
    return ranking;
  }

  // ==========================================
  // Players
  // ==========================================

  // Loads while the player is still connecting, so that joining never waits for the disk
  @EventHandler(priority = EventPriority.MONITOR)
  public void onLogin(AsyncPlayerPreLoginEvent event) {
    if (used && event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
      try {
        get(event.getUniqueId());
      } catch (RuntimeException e) {
        plugin.getLogger().log(Level.WARNING, "Could not load data of " + event.getName(), e);
      }
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onJoin(PlayerJoinEvent event) {
    if (used) {
      try {
        online.put(event.getPlayer().getUniqueId(), PlayerData.of(event.getPlayer()));
      } catch (RuntimeException e) {
        plugin.getLogger().log(Level.WARNING, "Could not load data of a joining player", e);
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onQuit(PlayerQuitEvent event) {
    online.remove(event.getPlayer().getUniqueId());
    // Not on the database thread: it would wait for a load that waits for the database
    loaded.values().removeIf(reference -> reference.get() == null);
  }

  /** Write everything and close the file. */
  public void shutdown() {
    if (database.isShutdown()) {
      return;
    }
    Future<?> closed =
        database.submit(
            () -> {
              save();
              if (connection != null) {
                connection.close();
              }
              return null;
            });
    try {
      closed.get(15, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException | TimeoutException e) {
      plugin.getLogger().log(Level.SEVERE, "Player data was not saved completely", e);
    }
    database.shutdownNow();
  }
}
