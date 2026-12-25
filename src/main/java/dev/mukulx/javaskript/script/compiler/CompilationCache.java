package dev.mukulx.javaskript.script.compiler;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Compiled bytecode kept on disk, one file per script, so unchanged scripts are not compiled again
 * after a restart. An entry is only used when its fingerprint (source, classpath and Java version)
 * matches. Anything unreadable counts as a miss, so deleting the folder is always safe.
 */
public final class CompilationCache {

  private static final int MAGIC = 0x4A534B31; // "JSK1"
  private static final String SUFFIX = ".bin";

  private final JavaSkriptPlugin plugin;
  private final Path folder;

  public CompilationCache(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    this.folder = new File(plugin.getDataFolder(), "cache/scripts").toPath();
  }

  /** The cached classes of a script, or null when there is no entry for this fingerprint. */
  public Map<String, byte[]> get(String scriptKey, String fingerprint) {
    Path file = file(scriptKey);
    if (file == null || !Files.isRegularFile(file)) {
      return null;
    }
    try {
      return read(Files.readAllBytes(file), fingerprint);
    } catch (IOException | RuntimeException e) {
      plugin.debug("Ignoring unreadable cache entry of " + scriptKey + ": " + e.getMessage());
      return null;
    }
  }

  public void put(String scriptKey, String fingerprint, Map<String, byte[]> classes) {
    Path file = file(scriptKey);
    if (file == null) {
      return;
    }
    Path temp = null;
    try {
      Files.createDirectories(folder);
      temp = Files.createTempFile(folder, "script", ".tmp");
      Files.write(temp, write(fingerprint, classes));
      try {
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException e) {
      plugin.debug("Could not cache " + scriptKey + ": " + e.getMessage());
      try {
        if (temp != null) {
          Files.deleteIfExists(temp);
        }
      } catch (IOException ignored) {
      }
    }
  }

  /** Delete the entries of scripts that no longer exist. */
  public void retainOnly(Collection<String> scriptKeys) {
    File[] entries = folder.toFile().listFiles();
    if (entries == null) {
      return;
    }
    Set<String> keep = new HashSet<>();
    for (String key : scriptKeys) {
      Path file = file(key);
      if (file != null) {
        keep.add(file.getFileName().toString());
      }
    }
    for (File entry : entries) {
      if (entry.getName().endsWith(SUFFIX) && !keep.contains(entry.getName())) {
        entry.delete();
      }
    }
  }

  private Path file(String scriptKey) {
    try {
      return folder.resolve(ScriptStorage.id(scriptKey) + SUFFIX);
    } catch (IllegalArgumentException e) {
      return null; // not a name that is safe to use as a file; the script just is not cached
    }
  }

  private static byte[] write(String fingerprint, Map<String, byte[]> classes) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(bytes);
    out.writeInt(MAGIC);
    out.writeUTF(fingerprint);
    out.writeInt(classes.size());
    for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
      out.writeUTF(entry.getKey());
      out.writeInt(entry.getValue().length);
      out.write(entry.getValue());
    }
    out.writeLong(checksum(bytes.toByteArray(), bytes.size()));
    return bytes.toByteArray();
  }

  private static Map<String, byte[]> read(byte[] data, String fingerprint) throws IOException {
    int body = data.length - Long.BYTES;
    if (body <= 0) {
      throw new IOException("truncated");
    }
    DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
    if (in.readInt() != MAGIC) {
      throw new IOException("unknown format");
    }
    if (!in.readUTF().equals(fingerprint)) {
      return null;
    }
    long expected =
        new DataInputStream(new ByteArrayInputStream(data, body, Long.BYTES)).readLong();
    if (checksum(data, body) != expected) {
      throw new IOException("checksum mismatch");
    }
    int count = in.readInt();
    Map<String, byte[]> classes = new LinkedHashMap<>();
    for (int i = 0; i < count; i++) {
      String name = in.readUTF();
      byte[] bytecode = new byte[in.readInt()];
      in.readFully(bytecode);
      classes.put(name, bytecode);
    }
    return classes.isEmpty() ? null : classes;
  }

  private static long checksum(byte[] data, int length) {
    CRC32 crc = new CRC32();
    crc.update(data, 0, length);
    return crc.getValue();
  }
}
