package dev.mukulx.javaskript.api.variable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe shared variable storage engine for JavaSkript scripts.
 *
 * <p>Provides in-memory key-value caching accessible across all isolated script ClassLoaders, as
 * well as optional disk-persisted variables that survive server restarts.
 */
public class VariableHelper {

  // Whole numbers come back as the Integer or Long that was stored; Gson makes them Doubles
  private static final Gson GSON =
      new GsonBuilder()
          .setPrettyPrinting()
          .setObjectToNumberStrategy(VariableHelper::readNumber)
          .create();
  private static final long SAVE_DELAY_MILLIS = 250;

  private final JavaSkriptPlugin plugin;
  private final File persistentFile;
  private final Map<String, Object> memoryStore = new ConcurrentHashMap<>();
  private final Map<String, Object> persistentStore = new ConcurrentHashMap<>();
  private final AtomicBoolean dirty = new AtomicBoolean(false);
  // Set when an unreadable file could not be moved aside; saving would destroy it
  private volatile boolean savingBlocked;

  private static Number readNumber(JsonReader reader) throws IOException {
    String text = reader.nextString();
    if (text.indexOf('.') < 0 && text.indexOf('e') < 0 && text.indexOf('E') < 0) {
      try {
        long value = Long.parseLong(text);
        if (value == (int) value) {
          return (int) value;
        }
        return value;
      } catch (NumberFormatException ignored) {
        // Larger than a long
      }
    }
    return Double.valueOf(text);
  }

  /** The value as the requested type, converting between number types; null if it is not one. */
  private static <T> T convert(Object value, Class<T> type) {
    if (value == null || type == null) {
      return null;
    }
    if (type.isInstance(value)) {
      return type.cast(value);
    }
    if (value instanceof Number number) {
      Object converted = null;
      if (type == Integer.class) converted = number.intValue();
      else if (type == Long.class) converted = number.longValue();
      else if (type == Double.class) converted = number.doubleValue();
      else if (type == Float.class) converted = number.floatValue();
      else if (type == Short.class) converted = number.shortValue();
      else if (type == Byte.class) converted = number.byteValue();
      return converted != null ? type.cast(converted) : null;
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private static <T> T valueOrDefault(Object value, T defaultValue) {
    if (value == null) return defaultValue;
    if (defaultValue == null) return (T) value;
    Object converted = convert(value, defaultValue.getClass());
    // Another implementation of the same thing, e.g. a List that was stored as an ArrayList
    return converted != null ? (T) converted : (T) value;
  }

  public VariableHelper(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    File dataFolder = new File(plugin.getDataFolder(), "script-data");
    if (!dataFolder.exists()) {
      dataFolder.mkdirs();
    }
    this.persistentFile = new File(dataFolder, "variables.json");
    loadPersistent();
  }

  // ==========================================
  // In-Memory Shared Variables
  // ==========================================

  public void set(String key, Object value) {
    if (key == null) return;
    if (value == null) {
      memoryStore.remove(key);
    } else {
      memoryStore.put(key, value);
    }
  }

  public Object get(String key) {
    if (key == null) return null;
    return memoryStore.get(key);
  }

  public <T> T get(String key, Class<T> type) {
    return convert(get(key), type);
  }

  public <T> T get(String key, T defaultValue) {
    return valueOrDefault(get(key), defaultValue);
  }

  public String getString(String key, String defaultValue) {
    Object val = get(key);
    return val != null ? String.valueOf(val) : defaultValue;
  }

  public String getString(String key) {
    return getString(key, null);
  }

  public int getInt(String key, int defaultValue) {
    Object val = get(key);
    if (val instanceof Number num) {
      return num.intValue();
    }
    if (val instanceof String str) {
      try {
        return Integer.parseInt(str);
      } catch (NumberFormatException ignored) {
      }
    }
    return defaultValue;
  }

  public int getInt(String key) {
    return getInt(key, 0);
  }

  public long getLong(String key, long defaultValue) {
    Object val = get(key);
    if (val instanceof Number num) {
      return num.longValue();
    }
    if (val instanceof String str) {
      try {
        return Long.parseLong(str);
      } catch (NumberFormatException ignored) {
      }
    }
    return defaultValue;
  }

  public long getLong(String key) {
    return getLong(key, 0L);
  }

  public double getDouble(String key, double defaultValue) {
    Object val = get(key);
    if (val instanceof Number num) {
      return num.doubleValue();
    }
    if (val instanceof String str) {
      try {
        return Double.parseDouble(str);
      } catch (NumberFormatException ignored) {
      }
    }
    return defaultValue;
  }

  public double getDouble(String key) {
    return getDouble(key, 0.0);
  }

  public boolean getBoolean(String key, boolean defaultValue) {
    Object val = get(key);
    if (val instanceof Boolean b) {
      return b;
    }
    if (val instanceof String str) {
      return Boolean.parseBoolean(str);
    }
    return defaultValue;
  }

  public boolean getBoolean(String key) {
    return getBoolean(key, false);
  }

  public long increment(String key, long amount) {
    if (key == null) return 0;
    // compute() is atomic against set() and remove() as well, not only against other increments
    return (long) memoryStore.compute(key, (k, current) -> toNumber(current).longValue() + amount);
  }

  public double increment(String key, double amount) {
    if (key == null) return 0.0;
    return (double)
        memoryStore.compute(key, (k, current) -> toNumber(current).doubleValue() + amount);
  }

  private static Number toNumber(Object value) {
    if (value instanceof Number number) {
      return number;
    }
    if (value instanceof String text) {
      try {
        return Long.parseLong(text);
      } catch (NumberFormatException notWhole) {
        try {
          return Double.parseDouble(text);
        } catch (NumberFormatException ignored) {
        }
      }
    }
    return 0L;
  }

  public long decrement(String key, long amount) {
    return increment(key, -amount);
  }

  public double decrement(String key, double amount) {
    return increment(key, -amount);
  }

  public boolean has(String key) {
    return key != null && memoryStore.containsKey(key);
  }

  public Object remove(String key) {
    if (key == null) return null;
    return memoryStore.remove(key);
  }

  public void clear() {
    memoryStore.clear();
  }

  public Set<String> keys() {
    return Collections.unmodifiableSet(memoryStore.keySet());
  }

  public Map<String, Object> asMap() {
    return Collections.unmodifiableMap(memoryStore);
  }

  // ==========================================
  // Persistent Shared Variables (Survive Restarts)
  // ==========================================

  public void setPersistent(String key, Object value) {
    if (key == null) return;
    if (value == null) {
      persistentStore.remove(key);
    } else {
      persistentStore.put(key, value);
    }
    savePersistentAsync();
  }

  public Object getPersistent(String key) {
    if (key == null) return null;
    return persistentStore.get(key);
  }

  public <T> T getPersistent(String key, Class<T> type) {
    return convert(getPersistent(key), type);
  }

  public <T> T getPersistent(String key, T defaultValue) {
    return valueOrDefault(getPersistent(key), defaultValue);
  }

  public String getPersistentString(String key, String defaultValue) {
    Object val = getPersistent(key);
    return val != null ? String.valueOf(val) : defaultValue;
  }

  public int getPersistentInt(String key, int defaultValue) {
    Object val = getPersistent(key);
    if (val instanceof Number num) {
      return num.intValue();
    }
    if (val instanceof String str) {
      try {
        return Integer.parseInt(str);
      } catch (NumberFormatException ignored) {
      }
    }
    return defaultValue;
  }

  public double getPersistentDouble(String key, double defaultValue) {
    Object val = getPersistent(key);
    if (val instanceof Number num) {
      return num.doubleValue();
    }
    if (val instanceof String str) {
      try {
        return Double.parseDouble(str);
      } catch (NumberFormatException ignored) {
      }
    }
    return defaultValue;
  }

  public boolean hasPersistent(String key) {
    return key != null && persistentStore.containsKey(key);
  }

  public Object removePersistent(String key) {
    if (key == null) return null;
    Object old = persistentStore.remove(key);
    if (old != null) {
      savePersistentAsync();
    }
    return old;
  }

  public Set<String> persistentKeys() {
    return Collections.unmodifiableSet(persistentStore.keySet());
  }

  private void savePersistentAsync() {
    // One write covers every change made within the delay, instead of one per change
    if (dirty.compareAndSet(false, true)) {
      CompletableFuture.delayedExecutor(SAVE_DELAY_MILLIS, TimeUnit.MILLISECONDS)
          .execute(
              () -> {
                if (dirty.compareAndSet(true, false)) {
                  savePersistent();
                }
              });
    }
  }

  /** The store as JSON. A value that cannot be written is reported and left out. */
  private JsonObject serialize() {
    JsonObject json = new JsonObject();
    for (Map.Entry<String, Object> entry : persistentStore.entrySet()) {
      Throwable failure = null;
      for (int attempt = 0; attempt < 3; attempt++) {
        try {
          json.add(entry.getKey(), GSON.toJsonTree(entry.getValue()));
          failure = null;
          break;
        } catch (ConcurrentModificationException e) {
          failure = e; // a script is changing this list or map right now
        } catch (RuntimeException | StackOverflowError e) {
          failure = e;
          break;
        }
      }
      if (failure != null && plugin != null) {
        plugin
            .getLogger()
            .warning(
                "[Variables] '"
                    + entry.getKey()
                    + "' cannot be saved ("
                    + entry.getValue().getClass().getName()
                    + "). Store text, numbers, lists or maps instead: "
                    + failure);
      }
    }
    return json;
  }

  public synchronized void savePersistent() {
    if (savingBlocked) {
      if (plugin != null) {
        plugin
            .getLogger()
            .severe("[Variables] Not saving: " + persistentFile.getName() + " could not be read");
      }
      return;
    }
    try {
      File tmpFile = new File(persistentFile.getParentFile(), persistentFile.getName() + ".tmp");
      try (FileWriter writer = new FileWriter(tmpFile)) {
        GSON.toJson(serialize(), writer);
      }

      try {
        Files.move(
            tmpFile.toPath(),
            persistentFile.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
      } catch (Exception fallback) {
        Files.move(tmpFile.toPath(), persistentFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (Exception e) {
      if (plugin != null) {
        plugin
            .getLogger()
            .warning("[Variables] Failed to save persistent variables: " + e.getMessage());
      }
    }
  }

  public synchronized void loadPersistent() {
    if (!persistentFile.exists()) {
      return;
    }
    try (FileReader reader = new FileReader(persistentFile)) {
      Type type = new TypeToken<Map<String, Object>>() {}.getType();
      Map<String, Object> loaded = GSON.fromJson(reader, type);
      if (loaded != null) {
        persistentStore.clear();
        loaded.values().removeIf(java.util.Objects::isNull);
        persistentStore.putAll(loaded);
      }
    } catch (Exception e) {
      // Move the unreadable file aside, or the next save would replace it with an empty store
      File backup =
          new File(
              persistentFile.getParentFile(),
              persistentFile.getName() + ".corrupt-" + System.currentTimeMillis());
      boolean kept = persistentFile.renameTo(backup);
      savingBlocked = !kept;
      if (plugin != null) {
        plugin
            .getLogger()
            .severe(
                "[Variables] Failed to load persistent variables: "
                    + e.getMessage()
                    + (kept
                        ? ". The file was kept as " + backup.getName()
                        : ". Could not back up the file"));
      }
    }
  }

  /**
   * Always writes: an async save may have cleared the dirty flag without having written yet, and
   * its thread does not outlive the server.
   */
  public void shutdown() {
    dirty.set(false); // a delayed save must not write this store after a plugin reload
    savePersistent();
  }
}
