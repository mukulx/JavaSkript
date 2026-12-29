package dev.mukulx.javaskript.dependency;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Downloads the Maven artifacts scripts ask for, together with everything those need at runtime.
 * Jars and POMs are kept in the libs folder, so a script whose dependencies were resolved once
 * loads without network access.
 */
public class DependencyManager {

  private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";
  private static final Pattern COORDINATE_PART = Pattern.compile("[A-Za-z0-9_+-][A-Za-z0-9._+-]*");
  // The server provides these; a second copy inside a script only causes class conflicts
  private static final Set<String> PROVIDED_GROUPS =
      Set.of("org.slf4j", "org.bukkit", "org.spigotmc", "io.papermc.paper");

  private static final int ATTEMPTS = 4;
  // Too many requests, and the errors of a server that is overloaded or restarting
  private static final Set<Integer> BUSY = Set.of(429, 502, 503, 504);

  private final JavaSkriptPlugin plugin;
  private final List<String> repositories;
  private final File libsDirectory;
  private final File pomDirectory;
  private final Map<String, List<File>> resolvedDependencies = new ConcurrentHashMap<>();
  private final Map<String, Object> locks = new ConcurrentHashMap<>();

  /** Signals that answering would need a download, which the caller did not allow. */
  private static final class NotCachedException extends IOException {
    NotCachedException(String name) {
      super(name + " is not downloaded yet");
    }
  }

  private record Artifact(String groupId, String artifactId, String version) {
    static Artifact of(String groupId, String artifactId, String version) throws IOException {
      for (String part : new String[] {groupId, artifactId, version}) {
        if (part == null || !COORDINATE_PART.matcher(part).matches()) {
          throw new IOException(
              "Invalid Maven coordinate: " + groupId + ":" + artifactId + ":" + version);
        }
      }
      return new Artifact(groupId, artifactId, version);
    }

    String path(String extension) {
      return groupId.replace('.', '/')
          + "/"
          + artifactId
          + "/"
          + version
          + "/"
          + artifactId
          + "-"
          + version
          + extension;
    }

    // Carries the group, so same-named artifacts from different groups do not clash
    String fileName(String extension) {
      return groupId.replace('.', '_') + "-" + artifactId + "-" + version + extension;
    }

    @Override
    public String toString() {
      return groupId + ":" + artifactId + ":" + version;
    }
  }

  private record Pending(Artifact artifact, Set<String> exclusions) {}

  public DependencyManager(JavaSkriptPlugin plugin) {
    // Paper asks plugins to use its mirror, because Maven Central blocks servers that download
    // too much. Central itself is only asked for what the mirror does not have.
    this(
        plugin,
        MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR.replaceAll("/*$", "/"),
        MAVEN_CENTRAL);
  }

  /**
   * @param repositories base URLs ending in a slash, asked in this order; replaced by tests
   */
  DependencyManager(JavaSkriptPlugin plugin, String... repositories) {
    this.plugin = plugin;
    this.repositories = List.of(repositories);
    String cacheFolderName = plugin.getConfig().getString("dependencies.cache-folder", "libs");
    this.libsDirectory = new File(plugin.getDataFolder(), cacheFolderName);
    this.pomDirectory = new File(libsDirectory, "poms");
    libsDirectory.mkdirs();
  }

  /**
   * Resolve an artifact and its runtime dependencies, downloading what is missing. Blocks, so never
   * call this on the server thread. Returns an empty list when the artifact itself is unavailable.
   */
  public List<File> resolveDependency(String coordinate) {
    // One resolve per coordinate; scripts asking for the same one wait for its result
    synchronized (locks.computeIfAbsent(coordinate, key -> new Object())) {
      List<File> known = resolvedDependencies.get(coordinate);
      if (known != null) {
        return known;
      }
      try {
        return resolve(coordinate, true);
      } catch (Exception e) {
        plugin
            .getLogger()
            .severe("Failed to resolve dependency " + coordinate + ": " + describe(e));
        return Collections.emptyList();
      }
    }
  }

  /**
   * Resolve an artifact from files that are already downloaded. Fast enough for the server thread.
   * Returns null when anything would have to be downloaded.
   */
  public List<File> resolveFromCache(String coordinate) {
    List<File> known = resolvedDependencies.get(coordinate);
    if (known != null) {
      return known;
    }
    try {
      return resolve(coordinate, false);
    } catch (Exception e) {
      return null;
    }
  }

  private List<File> resolve(String coordinate, boolean download) throws IOException {
    String[] parts = coordinate.trim().split(":");
    if (parts.length != 3) {
      throw new IOException("Invalid Maven coordinate, expected group:artifact:version");
    }
    Artifact root = Artifact.of(parts[0], parts[1], parts[2]);

    Set<File> jars = new LinkedHashSet<>();
    jars.add(fetch(root, ".jar", download));
    boolean complete = true;

    // Breadth first, so the version declared closest to the script wins, like in Maven
    Set<String> visited = new HashSet<>();
    visited.add(root.groupId() + ":" + root.artifactId());
    Deque<Pending> queue = new ArrayDeque<>();
    queue.add(new Pending(root, Set.of()));
    while (!queue.isEmpty()) {
      Pending current = queue.poll();
      List<PomModel.Dependency> dependencies;
      try {
        dependencies =
            PomModel.load(
                    (group, artifact, version) ->
                        Files.readAllBytes(
                            fetch(Artifact.of(group, artifact, version), ".pom", download)
                                .toPath()),
                    current.artifact().groupId(),
                    current.artifact().artifactId(),
                    current.artifact().version())
                .runtimeDependencies();
      } catch (NotCachedException e) {
        throw e;
      } catch (IOException e) {
        complete = false;
        plugin
            .getLogger()
            .warning(
                "Could not read the dependencies of " + current.artifact() + ": " + describe(e));
        continue;
      }

      for (PomModel.Dependency dependency : dependencies) {
        String group = dependency.groupId();
        String name = dependency.artifactId();
        if (PROVIDED_GROUPS.contains(group) || isExcluded(current.exclusions(), group, name)) {
          continue;
        }
        if (!PomModel.isConcrete(dependency.version())) {
          plugin
              .getLogger()
              .warning(
                  "Skipping "
                      + group
                      + ":"
                      + name
                      + " required by "
                      + current.artifact()
                      + ": no exact version. Add it to the script if it is needed.");
          continue;
        }
        if (!visited.add(group + ":" + name)) {
          continue;
        }
        try {
          Artifact artifact = Artifact.of(group, name, dependency.version());
          jars.add(fetch(artifact, ".jar", download));
          Set<String> exclusions = new HashSet<>(current.exclusions());
          exclusions.addAll(dependency.exclusions());
          queue.add(new Pending(artifact, exclusions));
        } catch (NotCachedException e) {
          throw e;
        } catch (IOException e) {
          complete = false;
          plugin
              .getLogger()
              .warning(
                  "Failed to download "
                      + group
                      + ":"
                      + name
                      + ":"
                      + dependency.version()
                      + " required by "
                      + coordinate
                      + ": "
                      + describe(e));
        }
      }
    }

    List<File> files = List.copyOf(jars);
    if (complete) {
      // An incomplete result is not remembered, so the next load tries the missing files again
      resolvedDependencies.put(coordinate, files);
    }
    if (download) {
      plugin.getLogger().info("Resolved " + coordinate + " (" + files.size() + " file(s))");
    }
    return files;
  }

  private static boolean isExcluded(Set<String> exclusions, String group, String artifact) {
    return exclusions.contains(group + ":" + artifact)
        || exclusions.contains(group + ":*")
        || exclusions.contains("*:" + artifact)
        || exclusions.contains("*:*");
  }

  private static String describe(Exception e) {
    if (e instanceof java.io.FileNotFoundException) {
      return "not found on Maven Central";
    }
    return e.getMessage() != null ? e.getMessage() : e.toString();
  }

  /** The local copy of an artifact file, downloaded and verified first if it is missing. */
  private File fetch(Artifact artifact, String extension, boolean download) throws IOException {
    File directory = extension.equals(".pom") ? pomDirectory : libsDirectory;
    File local = new File(directory, artifact.fileName(extension));
    if (local.isFile() && local.length() > 0) {
      return local;
    }
    if (!download) {
      throw new NotCachedException(local.getName());
    }

    Files.createDirectories(directory.toPath());
    IOException failure = null;
    for (String repository : repositories) {
      try {
        return download(repository + artifact.path(extension), local);
      } catch (IOException e) {
        if (failure != null) {
          e.addSuppressed(failure);
        }
        failure = e;
      }
    }
    throw failure;
  }

  private File download(String url, File local) throws IOException {
    Path directory = local.getParentFile().toPath();
    if (url.endsWith(".jar")) {
      plugin.getLogger().info("Downloading: " + url);
    }
    // Unique name, so two scripts resolving the same artifact never write the same temp file
    Path temp = Files.createTempFile(directory, local.getName(), ".tmp");
    try {
      try (InputStream in = open(url)) {
        Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
      }
      if (Files.size(temp) == 0) {
        throw new IOException("the downloaded file is empty");
      }
      verifyChecksum(temp, url);
      try {
        Files.move(
            temp,
            local.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, local.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
      return local;
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  /** Start a download, and ask again a little later if the repository is busy for the moment. */
  private InputStream open(String url) throws IOException {
    for (int attempt = 1; ; attempt++) {
      URLConnection connection = URI.create(url).toURL().openConnection();
      // So it can never hang a script load indefinitely
      connection.setConnectTimeout(10_000);
      connection.setReadTimeout(30_000);
      if (attempt == ATTEMPTS
          || !(connection instanceof HttpURLConnection http)
          || !BUSY.contains(http.getResponseCode())) {
        return connection.getInputStream();
      }
      long seconds = Math.clamp(connection.getHeaderFieldInt("Retry-After", attempt), 0, 10);
      http.disconnect();
      try {
        TimeUnit.SECONDS.sleep(seconds);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("interrupted while waiting for " + url, e);
      }
    }
  }

  /**
   * Compare the file with the SHA-1 Maven Central publishes next to every artifact. If the checksum
   * cannot be fetched, the download is accepted with a warning so mirrors and older artifacts
   * without checksums keep working.
   */
  private void verifyChecksum(Path file, String url) throws IOException {
    String expected;
    try (InputStream in = open(url + ".sha1")) {
      expected = new String(in.readNBytes(256), StandardCharsets.UTF_8).trim();
    } catch (IOException e) {
      plugin.getLogger().warning("No published checksum for " + url + ", skipping verification");
      return;
    }
    // Some checksum files append the file name after the hash
    expected = expected.split("\\s+", 2)[0];
    try {
      byte[] hash = MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(file));
      if (!HexFormat.of().formatHex(hash).equalsIgnoreCase(expected)) {
        throw new IOException("checksum mismatch, the download was discarded");
      }
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-1 is unavailable", e);
    }
  }

  public List<File> resolveDependencies(List<String> coordinates) {
    Set<File> files = new LinkedHashSet<>();
    for (String coordinate : coordinates) {
      files.addAll(resolveDependency(coordinate));
    }
    return new ArrayList<>(files);
  }

  public List<File> getResolvedDependency(String coordinate) {
    return resolvedDependencies.getOrDefault(coordinate, Collections.emptyList());
  }

  public void clearCache() {
    resolvedDependencies.clear();
    plugin.getLogger().info("Dependency cache cleared");
  }

  public File getLibsDirectory() {
    return libsDirectory;
  }

  public Map<String, List<File>> getAllResolvedDependencies() {
    return Collections.unmodifiableMap(resolvedDependencies);
  }
}
