package dev.mukulx.javaskript.api;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptStorage;
import dev.mukulx.javaskript.util.ServerUtil;
import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;

/** Easy database access for scripts Supports SQLite out of the box */
public class DatabaseHelper {

  private final JavaSkriptPlugin plugin;
  private final String scriptName;
  private Connection connection;
  private boolean closed; // guarded by this
  // Statements that are used again, without preparing them each time; guarded by this
  private static final int KEPT_STATEMENTS = 32;
  private final Map<String, PreparedStatement> statements =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PreparedStatement> eldest) {
          if (size() <= KEPT_STATEMENTS) {
            return false;
          }
          closeQuietly(eldest.getValue());
          return true;
        }
      };
  private final Set<String> warnedStatements = ConcurrentHashMap.newKeySet();
  // Async statements run one after another in the order they were issued
  private final Object queueLock = new Object();
  private CompletableFuture<?> lastAsync = CompletableFuture.completedFuture(null);
  private final File dbFile;

  public DatabaseHelper(JavaSkriptPlugin plugin, String scriptName) {
    this.plugin = plugin;
    this.scriptName = ScriptStorage.id(scriptName);

    File dataFolder = new File(plugin.getDataFolder(), "script-data/" + this.scriptName);
    this.dbFile = new File(dataFolder, "database.db");

    // Don't create folder until connect() is called
  }

  /**
   * Connect to the SQLite database
   *
   * @return true if successful
   */
  public synchronized boolean connect() {
    try {
      if (connection != null && !connection.isClosed()) {
        return true;
      }
      if (closed) {
        plugin
            .getLogger()
            .warning("[" + scriptName + "] Database used after the script was unloaded");
        return false;
      }

      // Create folder only when actually connecting to database
      File parentFolder = dbFile.getParentFile();
      if (!parentFolder.exists()) {
        parentFolder.mkdirs();
      }

      String url = "jdbc:sqlite:" + dbFile.getAbsolutePath();
      connection = DriverManager.getConnection(url);
      // Without these every single write waits for the disk several times
      try (java.sql.Statement settings = connection.createStatement()) {
        settings.execute("PRAGMA journal_mode=WAL");
        settings.execute("PRAGMA synchronous=NORMAL");
      } catch (SQLException e) {
        plugin.debug("[" + scriptName + "] Using the default journal mode: " + e.getMessage());
      }

      plugin.getLogger().info("[" + scriptName + "] Connected to database");
      return true;

    } catch (SQLException e) {
      plugin.getLogger().log(Level.SEVERE, "[" + scriptName + "] Failed to connect to database", e);
      return false;
    }
  }

  /**
   * Finish the statements already queued, then disconnect for good. Called when the script unloads,
   * so writes issued from onDisable are kept and nothing reconnects afterwards.
   */
  public void close() {
    CompletableFuture<?> pending;
    synchronized (queueLock) {
      pending = lastAsync;
    }
    try {
      pending.get(5, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      plugin
          .getLogger()
          .warning("[" + scriptName + "] Database is still busy after 5 seconds, closing it");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception ignored) {
      // The failed statement was already reported
    }
    synchronized (this) {
      closed = true;
      disconnect();
    }
  }

  private <T> CompletableFuture<T> queue(Supplier<T> statement) {
    // Its own lock: a running statement holds "this", and queueing must not wait for it
    synchronized (queueLock) {
      CompletableFuture<T> next = lastAsync.handleAsync((previous, error) -> statement.get());
      lastAsync = next;
      return next;
    }
  }

  /** Close the database connection */
  public synchronized void disconnect() {
    try {
      forgetStatements();
      if (connection != null && !connection.isClosed()) {
        connection.close();
        plugin.getLogger().info("[" + scriptName + "] Disconnected from database");
      }
    } catch (SQLException e) {
      plugin.getLogger().log(Level.WARNING, "[" + scriptName + "] Error closing database", e);
    }
  }

  /**
   * Execute an update query (INSERT, UPDATE, DELETE, CREATE TABLE, etc.)
   *
   * @param sql The SQL query
   * @param params Parameters for the query
   * @return Number of rows affected
   */
  public synchronized int executeUpdate(String sql, Object... params) {
    warnIfBlocking(sql);
    if (!connect()) {
      return -1;
    }

    boolean kept = CHANGES_ROWS.matcher(sql).lookingAt();
    if (!kept) {
      forgetStatements(); // they may use the table that this one alters
    }
    try {
      PreparedStatement stmt = prepare(sql, kept);
      try {
        setParameters(stmt, params);
        return stmt.executeUpdate();
      } finally {
        release(sql, stmt, kept);
      }
    } catch (SQLException e) {
      forget(sql);
      plugin
          .getLogger()
          .log(Level.SEVERE, "[" + scriptName + "] Error executing update: " + sql, e);
      return -1;
    }
  }

  /**
   * Execute a query and return results
   *
   * @param sql The SQL query
   * @param params Parameters for the query
   * @return List of rows (each row is a Map of column name to value)
   */
  public synchronized List<Map<String, Object>> executeQuery(String sql, Object... params) {
    warnIfBlocking(sql);
    List<Map<String, Object>> results = new ArrayList<>();
    if (!connect()) {
      return results;
    }

    // Not with *, whose columns change if someone else alters the table
    boolean kept = READS_ROWS.matcher(sql).lookingAt() && sql.indexOf('*') < 0;
    try {
      PreparedStatement stmt = prepare(sql, kept);
      try {
        setParameters(stmt, params);
        try (ResultSet rs = stmt.executeQuery()) {
          readRows(rs, results);
        }
      } finally {
        release(sql, stmt, kept);
      }
    } catch (SQLException e) {
      forget(sql);
      plugin.getLogger().log(Level.SEVERE, "[" + scriptName + "] Error executing query: " + sql, e);
    }

    return results;
  }

  private static void readRows(ResultSet rs, List<Map<String, Object>> results)
      throws SQLException {
    ResultSetMetaData meta = rs.getMetaData();
    String[] names = new String[meta.getColumnCount()];
    for (int i = 0; i < names.length; i++) {
      names[i] = meta.getColumnName(i + 1);
    }

    while (rs.next()) {
      Map<String, Object> row = new LinkedHashMap<>(); // keeps the column order
      for (int i = 0; i < names.length; i++) {
        row.put(names[i], rs.getObject(i + 1));
      }
      results.add(row);
    }
  }

  private static final java.util.regex.Pattern CHANGES_ROWS =
      java.util.regex.Pattern.compile("(?i)\\s*(?:insert|update|delete|replace)\\s");
  private static final java.util.regex.Pattern READS_ROWS =
      java.util.regex.Pattern.compile("(?i)\\s*select\\s");

  private PreparedStatement prepare(String sql, boolean kept) throws SQLException {
    // Taken out while it runs, so nothing closes it meanwhile
    PreparedStatement known = kept ? statements.remove(sql) : null;
    return known != null ? known : connection.prepareStatement(sql);
  }

  private void release(String sql, PreparedStatement statement, boolean keep) throws SQLException {
    if (!keep) {
      statement.close();
      return;
    }
    statement.clearParameters();
    statements.put(sql, statement);
  }

  private void forget(String sql) {
    closeQuietly(statements.remove(sql));
  }

  private void forgetStatements() {
    statements.values().forEach(DatabaseHelper::closeQuietly);
    statements.clear();
  }

  private static void closeQuietly(PreparedStatement statement) {
    try {
      if (statement != null) {
        statement.close();
      }
    } catch (SQLException ignored) {
      // It is not used anymore
    }
  }

  /** Execute a query off-thread and deliver its result on the global server scheduler. */
  public CompletableFuture<List<Map<String, Object>>> executeQueryAsync(
      String sql, Consumer<List<Map<String, Object>>> callback, Object... params) {
    CompletableFuture<List<Map<String, Object>>> future = queue(() -> executeQuery(sql, params));
    if (callback != null) {
      future.thenAccept(rows -> runGlobal(() -> callback.accept(rows)));
    }
    return future;
  }

  /** Execute an update off-thread and deliver its affected-row count on the global scheduler. */
  public CompletableFuture<Integer> executeUpdateAsync(
      String sql, Consumer<Integer> callback, Object... params) {
    CompletableFuture<Integer> future = queue(() -> executeUpdate(sql, params));
    if (callback != null) {
      future.thenAccept(result -> runGlobal(() -> callback.accept(result)));
    }
    return future;
  }

  private void runGlobal(Runnable action) {
    if (ServerUtil.isFolia()) {
      plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> action.run());
    } else {
      plugin.getServer().getScheduler().runTask(plugin, action);
    }
  }

  /**
   * Execute a query and return a single value
   *
   * @param sql The SQL query
   * @param params Parameters for the query
   * @return The first column of the first row, or null
   */
  public Object querySingle(String sql, Object... params) {
    List<Map<String, Object>> results = executeQuery(sql, params);
    if (results.isEmpty()) {
      return null;
    }

    Map<String, Object> firstRow = results.get(0);
    return firstRow.values().iterator().next();
  }

  /**
   * Check if a table exists
   *
   * @param tableName The table name
   * @return true if exists
   */
  public synchronized boolean tableExists(String tableName) {
    if (!connect()) {
      return false;
    }

    // Not from the driver's metadata, which takes the name for a pattern where _ is any character
    try (PreparedStatement query =
        connection.prepareStatement(
            "SELECT 1 FROM (SELECT type, name FROM sqlite_master"
                + " UNION ALL SELECT type, name FROM sqlite_temp_master)"
                + " WHERE type IN ('table', 'view') AND name = ? COLLATE NOCASE")) {
      query.setString(1, tableName);
      try (ResultSet rs = query.executeQuery()) {
        return rs.next();
      }
    } catch (SQLException e) {
      plugin
          .getLogger()
          .log(Level.WARNING, "[" + scriptName + "] Error checking table existence", e);
      return false;
    }
  }

  /**
   * Create a table if it doesn't exist
   *
   * @param tableName The table name
   * @param columns Column definitions (e.g., "id INTEGER PRIMARY KEY", "name TEXT")
   * @return true if successful
   */
  private static final java.util.regex.Pattern SAFE_IDENTIFIER =
      java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

  private static boolean isSafeIdentifier(String name) {
    return name != null && SAFE_IDENTIFIER.matcher(name).matches();
  }

  private void warnIfBlocking(String sql) {
    try {
      // Once per statement: repeating it on every call would lag the server even more
      if (org.bukkit.Bukkit.isPrimaryThread()
          && warnedStatements.size() < 100
          && warnedStatements.add(sql)) {
        plugin
            .getLogger()
            .warning(
                "["
                    + scriptName
                    + "] Database call on the main thread will lag players, use executeQueryAsync/executeUpdateAsync. SQL: "
                    + sql);
      }
    } catch (Throwable ignored) {
      // Unit tests have no Bukkit server
    }
  }

  public boolean createTable(String tableName, String... columns) {
    if (!isSafeIdentifier(tableName)) {
      plugin.getLogger().warning("[" + scriptName + "] Refused unsafe table name: " + tableName);
      return false;
    }
    if (tableExists(tableName)) {
      return true;
    }

    String sql = "CREATE TABLE " + tableName + " (" + String.join(", ", columns) + ")";
    return executeUpdate(sql) >= 0;
  }

  /**
   * Insert a row into a table
   *
   * @param tableName The table name
   * @param data Map of column names to values
   * @return true if successful
   */
  public boolean insert(String tableName, Map<String, Object> data) {
    if (data.isEmpty()) {
      return false;
    }
    if (!isSafeIdentifier(tableName)) {
      plugin.getLogger().warning("[" + scriptName + "] Refused unsafe table name: " + tableName);
      return false;
    }

    List<String> columns = new ArrayList<>(data.keySet());
    for (String col : columns) {
      if (!isSafeIdentifier(col)) {
        plugin.getLogger().warning("[" + scriptName + "] Refused unsafe column name: " + col);
        return false;
      }
    }
    List<Object> values = new ArrayList<>(data.values());

    String columnStr = String.join(", ", columns);
    String placeholders = String.join(", ", columns.stream().map(c -> "?").toList());

    String sql = "INSERT INTO " + tableName + " (" + columnStr + ") VALUES (" + placeholders + ")";
    return executeUpdate(sql, values.toArray()) > 0;
  }

  /**
   * Update rows in a table
   *
   * @param tableName The table name
   * @param data Map of column names to new values
   * @param where WHERE clause (e.g., "id = ?")
   * @param whereParams Parameters for the WHERE clause
   * @return Number of rows updated
   */
  public int update(
      String tableName, Map<String, Object> data, String where, Object... whereParams) {
    if (data.isEmpty()) {
      return 0;
    }
    if (!isSafeIdentifier(tableName)) {
      plugin.getLogger().warning("[" + scriptName + "] Refused unsafe table name: " + tableName);
      return 0;
    }
    for (String col : data.keySet()) {
      if (!isSafeIdentifier(col)) {
        plugin.getLogger().warning("[" + scriptName + "] Refused unsafe column name: " + col);
        return 0;
      }
    }

    List<String> setClauses = new ArrayList<>();
    List<Object> allParams = new ArrayList<>();

    for (Map.Entry<String, Object> entry : data.entrySet()) {
      setClauses.add(entry.getKey() + " = ?");
      allParams.add(entry.getValue());
    }

    for (Object param : whereParams) {
      allParams.add(param);
    }

    String sql =
        "UPDATE " + tableName + " SET " + String.join(", ", setClauses) + " WHERE " + where;
    return executeUpdate(sql, allParams.toArray());
  }

  /**
   * Delete rows from a table
   *
   * @param tableName The table name
   * @param where WHERE clause (e.g., "id = ?")
   * @param params Parameters for the WHERE clause
   * @return Number of rows deleted
   */
  public int delete(String tableName, String where, Object... params) {
    if (!isSafeIdentifier(tableName)) {
      plugin.getLogger().warning("[" + scriptName + "] Refused unsafe table name: " + tableName);
      return 0;
    }
    String sql = "DELETE FROM " + tableName + " WHERE " + where;
    return executeUpdate(sql, params);
  }

  private void setParameters(PreparedStatement stmt, Object... params) throws SQLException {
    for (int i = 0; i < params.length; i++) {
      stmt.setObject(i + 1, params[i]);
    }
  }

  /**
   * Get the database file
   *
   * @return The database file
   */
  public File getDatabaseFile() {
    return dbFile;
  }
}
