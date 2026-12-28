package dev.mukulx.javaskript.api.resourcepack;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/**
 * Keeps every registered resource pack, hosts the generated ones over HTTP and sends them to
 * players. Scripts use their own {@link ResourcePackHelper}; plugins and addons use {@link
 * ResourcePacks}.
 *
 * <p>Packs are merged into one, so scripts can each ship their own without hiding each other's
 * files. Packs hosted elsewhere and packs marked {@link ResourcePackBuilder#separate} are sent on
 * their own. The HTTP server only starts once a pack needs hosting.
 */
public final class ResourcePackManager implements Listener {

  /** Largest pack the client downloads. */
  static final int MAX_PACK_BYTES = 250 * 1024 * 1024;

  /** How long a reloading script has to register its pack again before players lose it. */
  private static final long RELEASE_DELAY_TICKS = 40L;

  /** Packs registered shortly after each other, e.g. at startup, are merged once. */
  private static final long MERGE_DELAY_TICKS = 10L;

  /** Players who were just told to download an old version can still finish. */
  private static final long RETIRE_DELAY_TICKS = 1200L;

  private static final String MERGED_ID = "javaskript:merged";

  private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");
  private static final Set<Status> FAILURES =
      EnumSet.of(Status.DECLINED, Status.FAILED_DOWNLOAD, Status.INVALID_URL, Status.FAILED_RELOAD);

  private final JavaSkriptPlugin plugin;
  private final Path folder;
  private final Map<String, ResourcePack> packs = new ConcurrentHashMap<>();
  private final Map<String, Object> pendingRemovals = new ConcurrentHashMap<>();
  private final Map<UUID, Map<UUID, Status>> statuses = new ConcurrentHashMap<>();
  private final Map<UUID, Map<String, String>> loadedParts = new ConcurrentHashMap<>();
  private final Map<String, Plugin> pluginPacks = new ConcurrentHashMap<>();
  private final File choicesFile;
  private final Map<String, String> choices = new ConcurrentHashMap<>();
  private volatile Settings settings;
  private volatile Merged merged; // null while no pack is merged
  private volatile List<ResourcePack> outgoing = List.of(); // what players get, bottom first
  private Object pendingMerge; // guarded by this
  private PackHttpServer server; // guarded by this
  private boolean serverFailed; // guarded by this; retried after a reload
  private volatile boolean warnedNoAddress;

  /** The merged pack, with the hash of each pack in it by id. */
  record Merged(ResourcePack pack, Map<String, String> parts, List<PackConflict> conflicts) {}

  private record Settings(
      boolean enabled,
      int port,
      String bindAddress,
      String publicAddress,
      boolean required,
      String prompt,
      boolean merge,
      boolean leaveOutTies) {}

  public ResourcePackManager(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    this.folder = plugin.getDataFolder().toPath().resolve("resourcepacks");
    this.folder.toFile().mkdirs();
    this.settings = readSettings();
    this.choicesFile = new File(plugin.getDataFolder(), "pack-choices.yml");
    loadChoices();
  }

  /** {@code plugins/JavaSkript/resourcepacks/}, where relative pack paths are resolved. */
  public Path getFolder() {
    return folder;
  }

  Path resolve(Path path) {
    return path.isAbsolute() ? path : folder.resolve(path).normalize();
  }

  /** Whether resource packs are enabled in config.yml. */
  public boolean isEnabled() {
    return settings.enabled();
  }

  /**
   * Start building a pack that stays until {@link #unregister} is called. Plugins should use {@link
   * ResourcePacks} and scripts their injected {@link ResourcePackHelper}, which remove it for them.
   *
   * @param owner who the pack belongs to; also its default namespace
   */
  public ResourcePackBuilder builder(String owner, String name) {
    return new ResourcePackBuilder(this, checkOwner(owner), name);
  }

  /**
   * Register a pack hosted elsewhere, e.g. on a CDN.
   *
   * @param sha1 the zip's SHA-1 as hex; clients reject the pack if it does not match
   */
  public ResourcePack registerExternal(
      String owner, String name, String url, String sha1, int priority, Boolean required) {
    URI uri = checkUrl(url);
    String hash = sha1 != null ? sha1.toLowerCase(Locale.ROOT) : "";
    if (!SHA1.matcher(hash).matches()) {
      throw new IllegalArgumentException("Invalid SHA-1 for pack " + name + ": " + sha1);
    }
    String id = ResourcePackBuilder.packId(checkOwner(owner), name);
    ResourcePack pack =
        new ResourcePack(
            id,
            ResourcePackBuilder.toNamespace(owner),
            hash,
            null,
            uri,
            priority,
            required,
            null,
            null,
            true,
            Set.of(),
            List.of());
    register(pack);
    return pack;
  }

  /** Register a pack hosted elsewhere, downloading it once in the background to hash it. */
  public CompletableFuture<ResourcePack> registerExternal(
      String owner, String name, String url, int priority, Boolean required) {
    URI uri = checkUrl(url);
    String id = ResourcePackBuilder.packId(checkOwner(owner), name);
    return ResourcePackInfo.resourcePackInfo()
        .id(ResourcePack.uuidFor(id, ""))
        .uri(uri)
        .computeHashAndBuild()
        .thenApply(info -> registerExternal(owner, name, url, info.hash(), priority, required));
  }

  synchronized void register(ResourcePack pack) {
    pendingRemovals.remove(pack.getId());
    ResourcePack old = packs.put(pack.getId(), pack);
    PackText.use(getAll());
    plugin.debug("Registered resource pack " + pack.getId() + " (" + pack.getHash() + ")");
    // A reloading script registering an unchanged pack: players already have it
    if (old == null || !old.looksLike(pack)) {
      changed(old, pack);
    }
  }

  /** Remove a pack and take it off every online player. Returns whether it was registered. */
  public synchronized boolean unregister(String id) {
    pendingRemovals.remove(id);
    pluginPacks.remove(id);
    ResourcePack pack = packs.remove(id);
    if (pack == null) {
      return false;
    }
    PackText.use(getAll());
    changed(pack, null);
    plugin.debug("Unregistered resource pack " + id);
    return true;
  }

  /** Remove the pack when this plugin is disabled. */
  void own(Plugin owner, String name) {
    if (owner != plugin) {
      pluginPacks.put(ResourcePackBuilder.packId(checkOwner(owner.getName()), name), owner);
    }
  }

  @EventHandler
  public void onPluginDisable(PluginDisableEvent event) {
    pluginPacks.forEach(
        (id, owner) -> {
          if (owner == event.getPlugin()) {
            unregister(id);
          }
        });
  }

  // ── Merging ────────────────────────────────────────────

  /** Whether the files of a pack are merged with those of others. */
  private boolean isMerged(ResourcePack pack) {
    return settings.merge() && !pack.isSeparate() && !pack.isExternal();
  }

  private void changed(ResourcePack old, ResourcePack now) {
    boolean merge = false;
    boolean direct = false;
    for (ResourcePack pack : new ResourcePack[] {old, now}) {
      if (pack != null) {
        // Text effects are always merged, because there can be only one text shader
        merge |= isMerged(pack) || !pack.effects().isEmpty();
        direct |= !isMerged(pack);
      }
    }
    if (direct) {
      refresh();
    }
    if (merge) {
      mergeSoon();
    }
  }

  private synchronized void mergeSoon() {
    if (!settings.enabled() || !plugin.isEnabled()) {
      return;
    }
    Object token = new Object();
    pendingMerge = token;
    ServerUtil.runLaterSync(
        plugin, () -> ServerUtil.runAsync(plugin, () -> mergeNow(token)), MERGE_DELAY_TICKS);
  }

  private void mergeNow(Object token) {
    synchronized (this) {
      if (pendingMerge != token) {
        return; // changed again since; a newer merge is on its way
      }
    }
    Merged result;
    try {
      result = merge();
    } catch (RuntimeException | OutOfMemoryError e) {
      plugin.getLogger().log(Level.SEVERE, "Could not merge the resource packs", e);
      return;
    }
    synchronized (this) {
      if (pendingMerge != token || !plugin.isEnabled()) {
        return;
      }
      pendingMerge = null;
      if (result != null && result.pack().getSize() > MAX_PACK_BYTES) {
        plugin
            .getLogger()
            .severe(
                "The merged resource pack is "
                    + (result.pack().getSize() / (1024 * 1024))
                    + " MiB, more than clients accept. Mark big packs with .separate() or set"
                    + " modules.resource-packs.merge to false in config.yml");
        return;
      }
      List<PackConflict> known = getConflicts();
      merged = result;
      reportConflicts(known);
      refresh();
    }
  }

  /** Merge the registered packs as they are now, or null if there is nothing to merge. */
  Merged merge() {
    Settings current = settings;
    List<PackMerger.Part> parts = new ArrayList<>();
    Map<String, String> hashes = new HashMap<>();
    boolean required = false;
    for (ResourcePack pack : getAll()) {
      boolean whole = isMerged(pack);
      if (whole) {
        hashes.put(pack.getId(), pack.getHash());
        required |= isRequired(pack);
      }
      if (whole || !pack.effects().isEmpty()) {
        parts.add(
            new PackMerger.Part(
                pack.getId(),
                pack.getPriority(),
                whole ? ResourcePackBuilder.unzip(pack.data()) : Map.of(),
                pack.effects()));
      }
    }
    PackMerger.Result result = PackMerger.merge(parts, choices, current.leaveOutTies());
    if (result.files().isEmpty()) {
      return null;
    }
    byte[] zip = ResourcePackBuilder.zip(result.files(), MERGED_ID);
    ResourcePack pack =
        new ResourcePack(
            MERGED_ID,
            "javaskript",
            ResourcePackBuilder.sha1(zip),
            zip,
            null,
            0,
            required,
            null,
            null,
            true,
            Set.of(),
            List.of());
    return new Merged(pack, Map.copyOf(hashes), result.conflicts());
  }

  private void reportConflicts(List<PackConflict> known) {
    List<PackConflict> open =
        getConflicts().stream().filter(c -> c.isUndecided() && !known.contains(c)).toList();
    if (!open.isEmpty()) {
      plugin
          .getLogger()
          .warning(
              open.size()
                  + (open.size() == 1 ? " file is" : " files are")
                  + " defined differently by several resource packs, e.g. "
                  + open.getFirst().file()
                  + " by "
                  + String.join(" and ", open.getFirst().packs())
                  + ". See /js pack conflicts");
    }
  }

  /** What the merged packs define differently, and which pack is used. */
  public List<PackConflict> getConflicts() {
    Merged current = merged;
    return current != null ? current.conflicts() : List.of();
  }

  /** The packs picked with {@link #choose}, by file. */
  public Map<String, String> getChoices() {
    return new TreeMap<>(choices);
  }

  /**
   * Always use this pack where several define a file differently. Kept in {@code pack-choices.yml}.
   *
   * @param file {@link PackConflict#file}
   * @param packId the pack to use, or null to forget the choice
   */
  public void choose(String file, String packId) throws IOException {
    String old = packId != null ? choices.put(file, packId) : choices.remove(file);
    if (Objects.equals(old, packId)) {
      return;
    }
    mergeSoon();
    synchronized (this) {
      YamlConfiguration yaml = choicesYaml();
      choices.forEach(yaml::set);
      yaml.save(choicesFile);
    }
  }

  private void loadChoices() {
    Map<String, String> loaded = new HashMap<>();
    if (choicesFile.exists()) {
      YamlConfiguration yaml = choicesYaml();
      try {
        yaml.load(choicesFile);
        yaml.getKeys(false).forEach(file -> loaded.put(file, String.valueOf(yaml.get(file))));
      } catch (IOException | InvalidConfigurationException e) {
        plugin.getLogger().warning("Could not read pack-choices.yml: " + e.getMessage());
        return;
      }
    }
    choices.clear();
    choices.putAll(loaded);
  }

  /** File names have dots in them, so those cannot separate the parts of a key. */
  private static YamlConfiguration choicesYaml() {
    YamlConfiguration yaml = new YamlConfiguration();
    yaml.options().pathSeparator('\n');
    return yaml;
  }

  // ── Sending ────────────────────────────────────────────

  /** Bring every online player from the packs they were sent to the ones they should have now. */
  private synchronized void refresh() {
    if (!settings.enabled()) {
      return;
    }
    List<ResourcePack> old = outgoing;
    List<ResourcePack> next = new ArrayList<>();
    if (merged != null) {
      next.add(merged.pack());
    }
    getAll().stream().filter(p -> !isMerged(p)).forEach(next::add);
    // Keeps the merged pack below others of priority 0
    next.sort(Comparator.comparingInt(ResourcePack::getPriority));
    outgoing = List.copyOf(next);

    if (server != null) {
      next.stream()
          .filter(p -> p.data() != null)
          .forEach(p -> server.publish(p.getHash(), p.data()));
    }
    old.stream().filter(p -> p.data() != null).forEach(p -> retireLater(p.getHash()));
    if (!plugin.isEnabled()) {
      return;
    }

    List<UUID> removed = removed(old, next);
    if (!removed.isEmpty()) {
      statuses.values().forEach(byPack -> removed.forEach(byPack::remove));
      if (merged == null) {
        loadedParts.clear();
      }
    }
    List<ResourcePack> toSend = toSend(old, next);
    if (removed.isEmpty() && toSend.isEmpty()) {
      return;
    }
    for (Player player : Bukkit.getOnlinePlayers()) {
      if (!removed.isEmpty()) {
        ServerUtil.runForPlayer(plugin, player, () -> player.removeResourcePacks(removed));
      }
      send(player, toSend);
    }
  }

  static List<UUID> removed(List<ResourcePack> old, List<ResourcePack> next) {
    Set<UUID> kept = next.stream().map(ResourcePack::getUniqueId).collect(Collectors.toSet());
    return old.stream().map(ResourcePack::getUniqueId).filter(id -> !kept.contains(id)).toList();
  }

  /**
   * The first pack that changed and all above it. Clients put a pack they receive on top, so the
   * ones that belong above it are sent again; they are not downloaded again.
   */
  static List<ResourcePack> toSend(List<ResourcePack> old, List<ResourcePack> next) {
    List<UUID> gone = removed(old, next);
    List<ResourcePack> left = old.stream().filter(p -> !gone.contains(p.getUniqueId())).toList();
    int same = 0;
    while (same < left.size()
        && same < next.size()
        && left.get(same).getUniqueId().equals(next.get(same).getUniqueId())
        && left.get(same).getHash().equals(next.get(same).getHash())) {
      same++;
    }
    return List.copyOf(next.subList(same, next.size()));
  }

  private void retireLater(String hash) {
    if (isOutgoing(hash) || !plugin.isEnabled()) {
      return;
    }
    ServerUtil.runLaterSync(
        plugin,
        () -> {
          synchronized (this) {
            if (server != null && !isOutgoing(hash)) {
              server.retire(hash);
            }
          }
        },
        RETIRE_DELAY_TICKS);
  }

  private boolean isOutgoing(String hash) {
    return outgoing.stream().anyMatch(p -> p.getHash().equals(hash));
  }

  /**
   * Remove an unloading script's packs after a short delay. A reload registers them again in time,
   * and an unchanged pack then stays on players instead of being removed and downloaded again.
   */
  void release(Collection<String> ids) {
    for (String id : ids) {
      if (!plugin.isEnabled()) {
        unregister(id);
        continue;
      }
      Object token = new Object();
      pendingRemovals.put(id, token);
      ServerUtil.runLaterSync(
          plugin,
          () -> {
            if (pendingRemovals.remove(id, token)) {
              unregister(id);
            }
          },
          RELEASE_DELAY_TICKS);
    }
  }

  /** A pack by id, e.g. {@code weapons:main}. */
  public Optional<ResourcePack> get(String id) {
    return Optional.ofNullable(packs.get(id));
  }

  /** Every registered pack, lowest priority first. */
  public List<ResourcePack> getAll() {
    List<ResourcePack> all = new ArrayList<>(packs.values());
    all.sort(Comparator.comparingInt(ResourcePack::getPriority).thenComparing(ResourcePack::getId));
    return all;
  }

  /** The last status the player's client reported for a pack, or for the merged one it is in. */
  public Optional<Status> getStatus(Player player, ResourcePack pack) {
    Merged current = merged;
    if (isMerged(pack)) {
      if (current == null || !pack.getHash().equals(current.parts().get(pack.getId()))) {
        return Optional.empty();
      }
      pack = current.pack();
    }
    Map<UUID, Status> byPack = statuses.get(player.getUniqueId());
    return Optional.ofNullable(byPack != null ? byPack.get(pack.getUniqueId()) : null);
  }

  /** Whether the player has downloaded and applied the pack. */
  public boolean isLoaded(Player player, ResourcePack pack) {
    return getStatus(player, pack).orElse(null) == Status.SUCCESSFULLY_LOADED;
  }

  /** Send every registered pack to a player again, e.g. after they declined one. */
  public void resend(Player player) {
    send(player, outgoing);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onJoin(PlayerJoinEvent event) {
    resend(event.getPlayer());
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    statuses.remove(event.getPlayer().getUniqueId());
    loadedParts.remove(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void onStatus(PlayerResourcePackStatusEvent event) {
    Player player = event.getPlayer();
    Merged current = merged;
    boolean all = current != null && current.pack().getUniqueId().equals(event.getID());
    ResourcePack pack = all ? current.pack() : findByUniqueId(event.getID());
    if (pack == null) {
      return;
    }
    statuses
        .computeIfAbsent(player.getUniqueId(), id -> new ConcurrentHashMap<>())
        .put(pack.getUniqueId(), event.getStatus());

    if (!all) {
      notify(pack, player, event.getStatus());
    } else if (event.getStatus() == Status.SUCCESSFULLY_LOADED
        || FAILURES.contains(event.getStatus())) {
      // Only tell packs that are new to the player, not all of them whenever one changes
      Map<String, String> loaded = loadedParts.getOrDefault(player.getUniqueId(), Map.of());
      if (event.getStatus() == Status.SUCCESSFULLY_LOADED) {
        loadedParts.put(player.getUniqueId(), current.parts());
      }
      current
          .parts()
          .forEach(
              (id, hash) -> {
                ResourcePack part = packs.get(id);
                if (part != null && hash.equals(part.getHash()) && !hash.equals(loaded.get(id))) {
                  notify(part, player, event.getStatus());
                }
              });
    }

    if (FAILURES.contains(event.getStatus()) && isRequired(pack) && player.isOnline()) {
      player.kick(
          plugin
              .getMessageManager()
              .get(
                  "resource-packs.required-failed",
                  "<red>This server requires its resource pack. Rejoin and accept it to play.</red>"));
    }
  }

  private void notify(ResourcePack pack, Player player, Status status) {
    try {
      if (status == Status.SUCCESSFULLY_LOADED) {
        pack.notifyLoaded(player);
      } else if (FAILURES.contains(status)) {
        pack.notifyFailed(player, status);
      }
    } catch (Throwable t) {
      plugin.getLogger().warning("Error in resource pack callback for " + pack.getId() + ": " + t);
    }
  }

  /**
   * Re-read config.yml and pack-choices.yml. Online players get the packs again if they were just
   * enabled or their address changed, and lose them if packs were disabled.
   */
  public void reload() {
    Settings old;
    synchronized (this) {
      old = settings;
      settings = readSettings();
      serverFailed = false;
      warnedNoAddress = false;
      boolean moved =
          old.port() != settings.port() || !old.bindAddress().equals(settings.bindAddress());
      if (server != null && (moved || !settings.enabled())) {
        server.stop();
        server = null;
      }
    }

    Settings current = settings;
    if (old.enabled() && !current.enabled()) {
      List<UUID> ids = outgoing.stream().map(ResourcePack::getUniqueId).toList();
      synchronized (this) {
        pendingMerge = null;
        merged = null;
        outgoing = List.of();
        statuses.clear();
        loadedParts.clear();
      }
      if (ids.isEmpty()) {
        return;
      }
      for (Player player : Bukkit.getOnlinePlayers()) {
        ServerUtil.runForPlayer(plugin, player, () -> player.removeResourcePacks(ids));
      }
    } else if (current.enabled()) {
      if (old.enabled()
          && (old.port() != current.port()
              || !old.publicAddress().equals(current.publicAddress()))) {
        Bukkit.getOnlinePlayers().forEach(this::resend);
      }
      if (!current.merge()) {
        synchronized (this) {
          merged = null;
        }
      }
      refresh();
      loadChoices();
      mergeSoon();
    }
  }

  /** Called when the plugin disables. */
  public synchronized void shutdown() {
    if (server != null) {
      server.stop();
      server = null;
    }
    PackText.use(List.of());
    packs.clear();
    merged = null;
    outgoing = List.of();
    pendingMerge = null;
    pluginPacks.clear();
    loadedParts.clear();
    pendingRemovals.clear();
    statuses.clear();
  }

  private void send(Player player, List<ResourcePack> toSend) {
    Settings current = settings;
    if (!current.enabled() || toSend.isEmpty() || !plugin.isEnabled()) {
      return;
    }
    // "Required" applies to a whole request, so a new one starts where it changes. The order must
    // stay, because the last pack a client receives is on top
    List<ResourcePackRequest> requests = new ArrayList<>();
    List<ResourcePackInfo> infos = new ArrayList<>();
    boolean required = false;
    for (ResourcePack pack : toSend) {
      URI uri = uriFor(player, pack);
      if (uri == null) {
        continue;
      }
      if (!infos.isEmpty() && required != isRequired(pack)) {
        requests.add(request(infos, required, current));
        infos = new ArrayList<>();
      }
      required = isRequired(pack);
      infos.add(ResourcePackInfo.resourcePackInfo(pack.getUniqueId(), uri, pack.getHash()));
    }
    if (!infos.isEmpty()) {
      requests.add(request(infos, required, current));
    }
    if (!requests.isEmpty()) {
      ServerUtil.runForPlayer(plugin, player, () -> requests.forEach(player::sendResourcePacks));
    }
  }

  private static ResourcePackRequest request(
      List<ResourcePackInfo> infos, boolean required, Settings settings) {
    ResourcePackRequest.Builder builder =
        ResourcePackRequest.resourcePackRequest().packs(infos).required(required).replace(false);
    if (!settings.prompt().isBlank()) {
      builder.prompt(TextUtil.miniMessage().deserialize(settings.prompt()));
    }
    return builder.build();
  }

  private URI uriFor(Player player, ResourcePack pack) {
    if (pack.isExternal()) {
      return pack.getExternalUri();
    }
    if (ensureServer() == null) {
      return null;
    }
    String base = baseUrl(player);
    if (base == null) {
      if (!warnedNoAddress) {
        warnedNoAddress = true;
        plugin
            .getLogger()
            .warning(
                "Cannot tell players where to download resource packs from. Set"
                    + " modules.resource-packs.public-address in config.yml");
      }
      return null;
    }
    return URI.create(base + "/" + pack.getHash() + ".zip");
  }

  /**
   * The configured public address, else the host the player typed to join. That host reaches this
   * server unless a proxy sits in front of it, which is when public-address is needed.
   */
  private String baseUrl(Player player) {
    Settings current = settings;
    String address = current.publicAddress();
    if (!address.isEmpty()) {
      if (address.contains("://")) {
        return address.endsWith("/") ? address.substring(0, address.length() - 1) : address;
      }
      return "http://" + address + ":" + current.port();
    }
    String host = null;
    try {
      InetSocketAddress virtualHost = player.getConnection().getVirtualHost();
      host = virtualHost != null ? virtualHost.getHostString() : null;
    } catch (Throwable ignored) {
      // Not every connection reports a virtual host
    }
    if (host == null || host.isBlank()) {
      host = Bukkit.getIp();
    }
    if (host == null || host.isBlank()) {
      return null;
    }
    if (host.contains(":") && !host.startsWith("[")) {
      host = "[" + host + "]";
    }
    return "http://" + host + ":" + current.port();
  }

  private synchronized PackHttpServer ensureServer() {
    if (server != null || serverFailed) {
      return server;
    }
    Settings current = settings;
    InetSocketAddress address =
        current.bindAddress().isEmpty()
            ? new InetSocketAddress(current.port())
            : new InetSocketAddress(current.bindAddress(), current.port());
    try {
      server = PackHttpServer.start(address);
    } catch (IOException | RuntimeException e) {
      serverFailed = true;
      plugin
          .getLogger()
          .severe(
              "Could not start the resource pack server on port "
                  + current.port()
                  + ": "
                  + e.getMessage()
                  + ". Change modules.resource-packs.port and run /js configreload");
      return null;
    }
    for (ResourcePack pack : outgoing) {
      if (pack.data() != null) {
        server.publish(pack.getHash(), pack.data());
      }
    }
    plugin.getLogger().info("Resource pack server listening on port " + server.port());
    return server;
  }

  private ResourcePack findByUniqueId(UUID uuid) {
    for (ResourcePack pack : outgoing) {
      if (!MERGED_ID.equals(pack.getId()) && pack.getUniqueId().equals(uuid)) {
        return pack;
      }
    }
    return null;
  }

  private boolean isRequired(ResourcePack pack) {
    return pack.getRequired() != null ? pack.getRequired() : settings.required();
  }

  private Settings readSettings() {
    ConfigurationSection config =
        plugin.getConfig().getConfigurationSection("modules.resource-packs");
    if (config == null) {
      return new Settings(true, 8163, "", "", false, "", true, false);
    }
    int port = config.getInt("port", 8163);
    if (port < 1 || port > 65535) {
      plugin.getLogger().warning("modules.resource-packs.port " + port + " is invalid; using 8163");
      port = 8163;
    }
    return new Settings(
        config.getBoolean("enabled", true),
        port,
        config.getString("bind-address", "").trim(),
        config.getString("public-address", "").trim(),
        config.getBoolean("required", false),
        config.getString("prompt", ""),
        config.getBoolean("merge", true),
        config.getString("conflicts", "last").equalsIgnoreCase("none"));
  }

  private static String checkOwner(String owner) {
    if (owner == null || owner.isBlank()) {
      throw new IllegalArgumentException("A resource pack owner is required");
    }
    return owner;
  }

  private static URI checkUrl(String url) {
    URI uri;
    try {
      uri = URI.create(url);
    } catch (NullPointerException | IllegalArgumentException e) {
      throw new IllegalArgumentException("Invalid resource pack URL: " + url, e);
    }
    if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
      throw new IllegalArgumentException("Resource pack URL must be http or https: " + url);
    }
    return uri;
  }
}
