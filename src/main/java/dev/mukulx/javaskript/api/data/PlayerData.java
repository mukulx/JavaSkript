package dev.mukulx.javaskript.api.data;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Values stored for a player, shared by all scripts and saved automatically.
 *
 * <p>{@code PlayerData.of(player).add("kills", 1)}. Safe to use from any thread.
 */
public final class PlayerData {

  /** Where the player's last known name is kept. */
  static final String NAME = "~name";

  private static volatile PlayerDataStore store;

  private final PlayerDataStore owner;
  private final UUID uuid;
  private final Map<String, Object> values;
  private final Set<String> unsaved = ConcurrentHashMap.newKeySet();

  PlayerData(PlayerDataStore owner, UUID uuid, Map<String, Object> values) {
    this.owner = owner;
    this.uuid = uuid;
    this.values = new ConcurrentHashMap<>(values);
  }

  public static void setStore(PlayerDataStore newStore) {
    store = newStore;
  }

  private static PlayerDataStore store() {
    PlayerDataStore current = store;
    if (current == null) {
      throw new IllegalStateException("JavaSkript is not enabled");
    }
    return current;
  }

  /** The data of a player, who may be offline. */
  public static PlayerData of(OfflinePlayer player) {
    PlayerData data = of(player.getUniqueId());
    if (player instanceof Player && !player.getName().equals(data.values.get(NAME))) {
      data.put(NAME, player.getName());
    }
    return data;
  }

  public static PlayerData of(UUID uuid) {
    return store().get(uuid);
  }

  /**
   * The players with the highest value, best first. The ranking is up to a few seconds old, so it
   * can be read as often as a sidebar needs it.
   */
  public static List<Top> top(String key, int amount) {
    return store().top(key, amount);
  }

  /** One place of a ranking. */
  public record Top(int place, UUID uuid, String name, double value) {

    /** The value without a trailing .0 */
    public String text() {
      return format(value);
    }
  }

  static String format(double value) {
    return value == Math.rint(value) && Math.abs(value) < 1e15
        ? String.valueOf((long) value)
        : String.valueOf(value);
  }

  public UUID getUniqueId() {
    return uuid;
  }

  /** Store text, a number or a boolean. Null removes the value. */
  public PlayerData set(String key, Object value) {
    put(check(key), value);
    return this;
  }

  /** Add to a number, which starts at 0. Negative amounts subtract. Returns the new value. */
  public long add(String key, long amount) {
    Number result =
        (Number)
            change(
                key,
                old -> {
                  if (isDecimal(old)) {
                    return Double.valueOf(finite(toDouble(old) + amount));
                  }
                  return Long.valueOf(Math.addExact(toLong(old), amount));
                });
    return result.longValue();
  }

  /** Add to a number, which starts at 0. Negative amounts subtract. Returns the new value. */
  public double add(String key, double amount) {
    return ((Number) change(key, old -> finite(toDouble(old) + amount))).doubleValue();
  }

  /** Subtract if the player has that much. Returns false, and changes nothing, otherwise. */
  public boolean take(String key, double amount) {
    if (!(amount >= 0)) {
      throw new IllegalArgumentException("Amount must not be negative: " + amount);
    }
    boolean[] taken = {false};
    change(
        key,
        old -> {
          taken[0] = toDouble(old) >= amount;
          if (!taken[0]) {
            return old;
          }
          // Whole numbers stay whole
          return !isDecimal(old) && amount == Math.rint(amount)
              ? (Object) (toLong(old) - (long) amount)
              : (Object) (toDouble(old) - amount);
        });
    return taken[0];
  }

  public boolean has(String key) {
    return values.containsKey(key);
  }

  public PlayerData remove(String key) {
    return set(key, null);
  }

  /** The stored value, or null. Whole numbers are Longs, others are Doubles. */
  public Object get(String key) {
    return values.get(key);
  }

  public int getInt(String key) {
    return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, getLong(key)));
  }

  public long getLong(String key) {
    return toLong(values.get(key));
  }

  public double getDouble(String key) {
    return toDouble(values.get(key));
  }

  /** The value as text, or empty text when there is none. */
  public String getString(String key) {
    return getString(key, "");
  }

  public String getString(String key, String fallback) {
    Object value = values.get(key);
    return value != null ? value.toString() : fallback;
  }

  public boolean getBoolean(String key) {
    Object value = values.get(key);
    return value instanceof Boolean on
        ? on
        : value != null && Boolean.parseBoolean(value.toString());
  }

  public Set<String> keys() {
    Set<String> keys = new TreeSet<>(values.keySet());
    keys.remove(NAME);
    return keys;
  }

  private static String check(String key) {
    if (key == null || key.isBlank() || key.startsWith("~")) {
      throw new IllegalArgumentException("Invalid key: " + key);
    }
    return key;
  }

  private Object change(String key, UnaryOperator<Object> change) {
    boolean[] changed = {false};
    Object result =
        values.compute(
            check(key),
            (name, old) -> {
              Object next = change.apply(old);
              changed[0] = next != null && !next.equals(old);
              return next;
            });
    if (changed[0]) {
      markUnsaved(key);
    }
    return result;
  }

  private void put(String key, Object value) {
    Object stored = normalize(key, value);
    if (stored != null) {
      values.put(key, stored);
    } else {
      values.remove(key);
    }
    markUnsaved(key);
  }

  // Only after the value has changed: a save in between would write the old value and forget the
  // key
  private void markUnsaved(String key) {
    unsaved.add(key);
    owner.changed(this);
  }

  private static Object normalize(String key, Object value) {
    if (value == null || value instanceof String || value instanceof Boolean) {
      return value;
    }
    if (value instanceof Double || value instanceof Float) {
      return finite(((Number) value).doubleValue());
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    if (value instanceof Enum<?> || value instanceof UUID) {
      return value.toString();
    }
    throw new IllegalArgumentException(
        "'" + key + "' must be text, a number or a boolean, not " + value.getClass().getName());
  }

  private static double finite(double value) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("Not a number that can be saved: " + value);
    }
    return value;
  }

  private static boolean isDecimal(Object value) {
    return value instanceof Double;
  }

  private static long toLong(Object value) {
    return value instanceof Number number ? number.longValue() : (long) toDouble(value);
  }

  private static double toDouble(Object value) {
    if (value instanceof Number number) {
      return number.doubleValue();
    }
    try {
      return value != null ? Double.parseDouble(value.toString()) : 0;
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  /** The keys changed since the last call. Read each value only after this. */
  Set<String> takeUnsaved() {
    Set<String> keys = Set.copyOf(unsaved);
    unsaved.removeAll(keys);
    return keys;
  }

  void saveAgain(Set<String> keys) {
    unsaved.addAll(keys);
  }
}
