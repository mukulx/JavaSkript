package dev.mukulx.javaskript.api.economy;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.io.File;
import java.sql.*;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** High-performance, persistent SQLite-backed built-in Economy provider. */
public class BuiltinEconomyProvider implements EconomyProvider {

  // DecimalFormat is not thread-safe; use only through formatNumber
  private static final DecimalFormat FORMAT = new DecimalFormat("#,##0.00");
  private static final DecimalFormat SHORT_FORMAT = new DecimalFormat("#,##0.#");

  private final JavaSkriptPlugin plugin;
  private final String symbol;
  private final String singular;
  private final String plural;
  private final double startingBalance;
  private final File dbFile;
  private final Map<UUID, Double> cache;
  private Connection connection;

  public BuiltinEconomyProvider(
      JavaSkriptPlugin plugin,
      String symbol,
      String singular,
      String plural,
      double startingBalance) {
    this.plugin = plugin;
    this.symbol = symbol != null ? symbol : "$";
    this.singular = singular != null ? singular : "Coin";
    this.plural = plural != null ? plural : "Coins";
    this.startingBalance = Math.max(0.0, startingBalance);
    this.cache = new ConcurrentHashMap<>();

    File dataDir = new File(plugin.getDataFolder(), "data");
    if (!dataDir.exists()) {
      dataDir.mkdirs();
    }
    this.dbFile = new File(dataDir, "economy.db");
    initDatabase();
  }

  private synchronized void initDatabase() {
    try {
      String url = "jdbc:sqlite:" + dbFile.getAbsolutePath();
      this.connection = DriverManager.getConnection(url);

      try (Statement stmt = connection.createStatement()) {
        stmt.execute(
            "CREATE TABLE IF NOT EXISTS economy ("
                + "uuid VARCHAR(36) PRIMARY KEY, "
                + "balance DOUBLE NOT NULL DEFAULT 0.0);");
        // Enable WAL mode for performance
        stmt.execute("PRAGMA journal_mode=WAL;");
        stmt.execute("PRAGMA synchronous=NORMAL;");
      }
      plugin.debug("Built-in SQLite economy initialized at: " + dbFile.getName());
    } catch (SQLException e) {
      plugin.getLogger().log(Level.SEVERE, "Failed to initialize built-in SQLite economy", e);
    }
  }

  private synchronized Connection getConnection() throws SQLException {
    if (connection == null || connection.isClosed()) {
      initDatabase();
    }
    if (connection == null) {
      throw new SQLException("Economy database is not available");
    }
    return connection;
  }

  @Override
  public String getName() {
    return "JavaSkript";
  }

  @Override
  public String getCurrencySymbol() {
    return symbol;
  }

  @Override
  public String getCurrencySingular() {
    return singular;
  }

  @Override
  public String getCurrencyPlural() {
    return plural;
  }

  @Override
  public double getBalance(UUID uuid) {
    if (uuid == null) return 0.0;
    try {
      return loadBalance(uuid);
    } catch (SQLException e) {
      // Never fall back to the starting balance here: saving it would overwrite the real one
      plugin.getLogger().log(Level.SEVERE, "Error loading balance for " + uuid, e);
      return 0.0;
    }
  }

  /** Cached balance, else the stored one, else a new account with the starting balance. */
  private synchronized double loadBalance(UUID uuid) throws SQLException {
    Double cached = cache.get(uuid);
    if (cached != null) {
      return cached;
    }

    try (PreparedStatement ps =
        getConnection().prepareStatement("SELECT balance FROM economy WHERE uuid = ?;")) {
      ps.setString(1, uuid.toString());
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          double bal = rs.getDouble("balance");
          cache.put(uuid, bal);
          return bal;
        }
      }
    }

    storeBalance(uuid, startingBalance);
    return startingBalance;
  }

  @Override
  public synchronized EconomyResult withdraw(UUID uuid, double amount) {
    if (uuid == null) {
      return EconomyResult.fail("UUID cannot be null", 0.0);
    }
    if (!Double.isFinite(amount) || amount < 0) {
      return EconomyResult.fail("Cannot withdraw negative amount", getBalance(uuid));
    }

    try {
      double current = loadBalance(uuid);
      if (current < amount) {
        return EconomyResult.fail("Insufficient funds", current);
      }
      double newBalance = current - amount;
      storeBalance(uuid, newBalance);
      return EconomyResult.success(amount, newBalance);
    } catch (SQLException e) {
      return databaseFailure(uuid, e);
    }
  }

  @Override
  public synchronized EconomyResult deposit(UUID uuid, double amount) {
    if (uuid == null) {
      return EconomyResult.fail("UUID cannot be null", 0.0);
    }
    if (!Double.isFinite(amount) || amount < 0) {
      return EconomyResult.fail("Cannot deposit negative amount", getBalance(uuid));
    }

    try {
      double current = loadBalance(uuid);
      double newBalance = current + amount;
      if (!Double.isFinite(newBalance)) {
        return EconomyResult.fail("Balance would be too large", current);
      }
      storeBalance(uuid, newBalance);
      return EconomyResult.success(amount, newBalance);
    } catch (SQLException e) {
      return databaseFailure(uuid, e);
    }
  }

  @Override
  public synchronized EconomyResult set(UUID uuid, double amount) {
    if (uuid == null) {
      return EconomyResult.fail("UUID cannot be null", 0.0);
    }
    if (!Double.isFinite(amount) || amount < 0) {
      return EconomyResult.fail("Balance cannot be negative", getBalance(uuid));
    }

    try {
      storeBalance(uuid, amount);
      return EconomyResult.success(amount, amount);
    } catch (SQLException e) {
      return databaseFailure(uuid, e);
    }
  }

  private EconomyResult databaseFailure(UUID uuid, SQLException e) {
    plugin.getLogger().log(Level.SEVERE, "Error saving balance for " + uuid, e);
    Double cached = cache.get(uuid);
    return EconomyResult.fail("Database error", cached != null ? cached : 0.0);
  }

  /** Write the balance, and cache it only once it is stored, so the two never disagree. */
  private void storeBalance(UUID uuid, double balance) throws SQLException {
    try (PreparedStatement ps =
        getConnection()
            .prepareStatement(
                "INSERT INTO economy (uuid, balance) VALUES (?, ?) "
                    + "ON CONFLICT(uuid) DO UPDATE SET balance = excluded.balance;")) {
      ps.setString(1, uuid.toString());
      ps.setDouble(2, balance);
      ps.executeUpdate();
    }
    cache.put(uuid, balance);
  }

  @Override
  public synchronized List<Map.Entry<UUID, Double>> getTopBalances(int limit) {
    List<Map.Entry<UUID, Double>> top = new ArrayList<>();
    try {
      Connection conn = getConnection();
      try (PreparedStatement ps =
          conn.prepareStatement(
              "SELECT uuid, balance FROM economy ORDER BY balance DESC LIMIT ?;")) {
        ps.setInt(1, Math.max(1, limit));
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            UUID id = UUID.fromString(rs.getString("uuid"));
            double bal = rs.getDouble("balance");
            top.add(Map.entry(id, bal));
          }
        }
      }
    } catch (SQLException e) {
      plugin.getLogger().log(Level.SEVERE, "Error querying top balances", e);
    }
    return top;
  }

  @Override
  public String format(double amount) {
    return symbol + formatNumber(FORMAT, amount);
  }

  @Override
  public String formatShort(double amount) {
    if (amount >= 1_000_000_000_000L) {
      return symbol + formatNumber(SHORT_FORMAT, amount / 1_000_000_000_000.0) + "T";
    }
    if (amount >= 1_000_000_000L) {
      return symbol + formatNumber(SHORT_FORMAT, amount / 1_000_000_000.0) + "B";
    }
    if (amount >= 1_000_000L) {
      return symbol + formatNumber(SHORT_FORMAT, amount / 1_000_000.0) + "M";
    }
    if (amount >= 1_000L) {
      return symbol + formatNumber(SHORT_FORMAT, amount / 1_000.0) + "k";
    }
    return format(amount);
  }

  private static String formatNumber(DecimalFormat format, double amount) {
    synchronized (format) {
      return format.format(amount);
    }
  }

  public synchronized void close() {
    try {
      if (connection != null && !connection.isClosed()) {
        connection.close();
      }
    } catch (SQLException ignored) {
    }
  }
}
