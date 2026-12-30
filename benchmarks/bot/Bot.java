import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.Socket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.RegistrySynchronization;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.HashedStack;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.*;
import net.minecraft.network.protocol.configuration.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.protocol.handshake.*;
import net.minecraft.network.protocol.login.*;
import net.minecraft.network.protocol.ping.*;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/**
 * A player without graphics for test servers in offline mode. It reads every packet with the
 * server's own classes, remembers them and answers the ones a server waits for.
 *
 * <p>It shows what the server sends, not how the game draws it.
 */
final class Bot implements AutoCloseable {

  static {
    SharedConstants.tryDetectVersion();
    Bootstrap.bootStrap();
  }

  // The classes of the server redirect System.out to their log
  private static final java.io.PrintStream OUT =
      new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true);

  static void log(String line) {
    OUT.println("BOT " + line);
  }

  final String name;
  final List<Packet<?>> packets = new CopyOnWriteArrayList<>();
  final List<String> chat = new CopyOnWriteArrayList<>();
  final List<Throwable> unreadable = new CopyOnWriteArrayList<>();
  volatile JsonObject dialog;
  volatile int dialogs;
  volatile boolean playing;
  volatile boolean closed;
  volatile String kicked;
  volatile int entityId;
  volatile int container;
  volatile int containerState;
  volatile Vec3 position = Vec3.ZERO;

  // What a player would see
  final Map<UUID, String> bars = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<UUID, Float> barProgress = new java.util.concurrent.ConcurrentHashMap<>();
  final List<String> actionBars = new CopyOnWriteArrayList<>();
  final List<String> titles = new CopyOnWriteArrayList<>();
  final List<String> sounds = new CopyOnWriteArrayList<>();
  final List<String> particles = new CopyOnWriteArrayList<>();
  final Map<Integer, String> entities = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<Integer, String> entityTexts = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<Integer, Map<Integer, Object>> entityData =
      new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<Integer, VecDeltaCodec> entityPositions =
      new java.util.concurrent.ConcurrentHashMap<>();
  volatile java.util.function.Consumer<Packet<?>> onPacket = packet -> {};
  final Map<Integer, String> menu = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<Integer, String> inventory = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<String, String> sidebarLines = new java.util.concurrent.ConcurrentHashMap<>();
  final Map<String, String> prefixes = new java.util.concurrent.ConcurrentHashMap<>();
  volatile String menuTitle = "";
  volatile String sidebarTitle;
  volatile List<String> suggestions;
  volatile boolean canFly;
  volatile int experience;
  volatile long received; // bytes

  private final Socket socket;
  private final DataInputStream in;
  private final OutputStream out;
  private final int port;
  private volatile ProtocolInfo<?> incoming = LoginProtocols.CLIENTBOUND;
  private volatile ProtocolInfo<?> outgoing = HandshakeProtocols.SERVERBOUND;
  private volatile int threshold = -1;
  private int laterThreshold = -1;
  private volatile RegistryAccess registries = RegistryLayer.STATIC_ACCESS;
  private final Map<
          ResourceKey<? extends Registry<?>>, List<RegistrySynchronization.PackedRegistryEntry>>
      synced = new HashMap<>();
  private Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload> tags =
      Map.of();

  Bot(String name, int port) throws IOException {
    this.name = name;
    this.port = port;
    this.socket = new Socket("127.0.0.1", port);
    socket.setTcpNoDelay(true);
    this.in = new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream()));
    this.out = socket.getOutputStream();
    send(
        new ClientIntentionPacket(
            SharedConstants.getCurrentVersion().protocolVersion(),
            "localhost",
            port,
            ClientIntent.LOGIN));
    outgoing = LoginProtocols.SERVERBOUND;
    send(new ServerboundHelloPacket(name, id()));
    Thread reader = new Thread(this::read, "Bot-" + name);
    reader.setDaemon(true);
    reader.start();
  }

  UUID id() {
    return UUID.nameUUIDFromBytes(
        ("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  // ==========================================
  // What tests do
  // ==========================================

  /** Wait until something is true, or fail. */
  Bot await(String what, Predicate<Bot> done) throws InterruptedException {
    return await(what, 10, done);
  }

  Bot await(String what, int seconds, Predicate<Bot> done) throws InterruptedException {
    long end = System.nanoTime() + seconds * 1_000_000_000L;
    while (!done.test(this)) {
      if (System.nanoTime() > end) {
        throw new AssertionError(
            name + " waited for: " + what + " (kicked: " + kicked + ", dialog: " + dialog + ")");
      }
      Thread.sleep(10);
    }
    return this;
  }

  /** A button of the open dialog, as the client would press it. */
  void press(String label) throws IOException {
    press(label, Map.of());
  }

  /**
   * @param typed what is filled in; the other inputs keep their start value
   */
  void press(String label, Map<String, Object> typed) throws IOException {
    press(dialog, label, typed);
  }

  void press(JsonObject window, String label, Map<String, Object> typed) throws IOException {
    JsonObject button = button(window, label);
    if (button == null) {
      throw new AssertionError("No button " + label + " in " + window);
    }
    pressAction(window, button.getAsJsonObject("action"), typed);
  }

  /** What Esc does if the dialog may be closed with it. */
  void escape() throws IOException {
    JsonObject exit = dialog.getAsJsonObject("exit_action");
    if (exit == null) {
      exit = dialog.getAsJsonObject("action");
    }
    pressAction(dialog, exit != null ? exit.getAsJsonObject("action") : null, Map.of());
  }

  private void pressAction(JsonObject window, JsonObject action, Map<String, Object> typed)
      throws IOException {
    if (action == null) {
      return;
    }
    try {
      // Paper knows the buttons of a new dialog from its next tick on; nobody reads faster
      Thread.sleep(100);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    String type = action.get("type").getAsString().replace("minecraft:", "");
    if (type.equals("custom")) {
      send(
          new ServerboundCustomClickActionPacket(
              Identifier.parse(action.get("id").getAsString()),
              Optional.ofNullable(action.get("payload"))
                  .map(payload -> JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, payload))));
      return;
    }
    if (type.equals("run_command")) {
      command(action.get("command").getAsString());
      return;
    }
    if (!type.equals("dynamic/custom")) {
      return; // the client does those itself
    }
    CompoundTag data = new CompoundTag();
    if (action.has("additions")) {
      data = (CompoundTag) JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, action.get("additions"));
    }
    if (window.has("inputs")) {
      for (JsonElement element : window.getAsJsonArray("inputs")) {
        JsonObject input = element.getAsJsonObject();
        String key = input.get("key").getAsString();
        data.put(key, typed.containsKey(key) ? tag(typed.get(key)) : start(input));
      }
    }
    send(
        new ServerboundCustomClickActionPacket(
            Identifier.parse(action.get("id").getAsString()), Optional.of(data)));
  }

  private static Tag tag(Object value) {
    if (value instanceof Boolean on) {
      return ByteTag.valueOf(on);
    }
    return value instanceof Number number
        ? FloatTag.valueOf(number.floatValue())
        : StringTag.valueOf(value.toString());
  }

  private static Tag start(JsonObject input) {
    JsonElement initial = input.get("initial");
    switch (input.get("type").getAsString().replace("minecraft:", "")) {
      case "boolean":
        return ByteTag.valueOf(initial != null && initial.getAsBoolean());
      case "number_range":
        float low = input.get("start").getAsFloat();
        float high = input.get("end").getAsFloat();
        return FloatTag.valueOf(initial != null ? initial.getAsFloat() : (low + high) / 2);
      case "single_option":
        JsonArray options = input.getAsJsonArray("options");
        for (JsonElement option : options) {
          if (option.isJsonObject()
              && option.getAsJsonObject().has("initial")
              && option.getAsJsonObject().get("initial").getAsBoolean()) {
            return StringTag.valueOf(option.getAsJsonObject().get("id").getAsString());
          }
        }
        JsonElement first = options.get(0);
        return StringTag.valueOf(
            first.isJsonObject()
                ? first.getAsJsonObject().get("id").getAsString()
                : first.getAsString());
      default:
        return StringTag.valueOf(initial != null ? initial.getAsString() : "");
    }
  }

  static JsonObject button(JsonObject window, String label) {
    if (window == null) {
      return null;
    }
    List<JsonElement> all = new ArrayList<>();
    for (String one : List.of("yes", "no", "action", "exit_action")) {
      if (window.has(one)) {
        all.add(window.get(one));
      }
    }
    if (window.has("actions")) {
      window.getAsJsonArray("actions").forEach(all::add);
    }
    for (JsonElement element : all) {
      if (plain(element.getAsJsonObject().get("label")).equals(label)) {
        return element.getAsJsonObject();
      }
    }
    return null;
  }

  boolean hasButton(String label) {
    return button(dialog, label) != null;
  }

  /** All text of the open dialog without colors. */
  String dialogText() {
    JsonObject window = dialog;
    if (window == null) {
      return "";
    }
    StringBuilder text = new StringBuilder(plain(window.get("title")));
    if (window.has("body")) {
      JsonElement body = window.get("body");
      JsonArray parts = new JsonArray();
      if (body.isJsonArray()) {
        parts = body.getAsJsonArray();
      } else {
        parts.add(body);
      }
      for (JsonElement part : parts) {
        JsonObject block = part.getAsJsonObject();
        JsonElement contents = block.get("contents");
        if (contents == null && block.has("description")) {
          JsonElement description = block.get("description");
          contents =
              description.isJsonObject() && description.getAsJsonObject().has("contents")
                  ? description.getAsJsonObject().get("contents")
                  : description;
        }
        text.append('\n').append(contents != null ? plain(contents) : "");
      }
    }
    return text.toString();
  }

  /** The text of a component written as JSON. */
  static String plain(JsonElement component) {
    if (component == null) {
      return "";
    }
    if (component.isJsonPrimitive()) {
      return component.getAsString();
    }
    StringBuilder text = new StringBuilder();
    if (component.isJsonArray()) {
      component.getAsJsonArray().forEach(part -> text.append(plain(part)));
      return text.toString();
    }
    JsonObject object = component.getAsJsonObject();
    for (String key : List.of("text", "translate")) {
      if (object.has(key)) {
        text.append(object.get(key).getAsString());
      }
    }
    return text.append(plain(object.get("extra"))).toString();
  }

  void command(String line) throws IOException {
    send(new ServerboundChatCommandPacket(line.startsWith("/") ? line.substring(1) : line));
  }

  void say(String message) throws IOException {
    LastSeenMessages.Update seen =
        new LastSeenMessages.Update(0, new BitSet(20), LastSeenMessages.Update.IGNORE_CHECKSUM);
    send(make(ServerboundChatPacket.class, message, Instant.now(), 0L, null, seen));
  }

  /** Click a slot of the open menu. */
  void click(int slot, int button) throws IOException {
    Class<?> kind =
        ServerboundContainerClickPacket.class.getConstructors()[0].getParameterTypes()[4];
    send(
        make(
            ServerboundContainerClickPacket.class,
            container,
            containerState,
            (short) slot,
            (byte) button,
            kind.getEnumConstants()[0],
            new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<HashedStack>(),
            HashedStack.EMPTY));
  }

  void closeMenu() throws IOException {
    send(new ServerboundContainerClosePacket(container));
    container = 0;
  }

  /** Right click an entity. */
  void use(int entity) throws IOException {
    try {
      Constructor<?>[] open = ServerboundInteractPacket.class.getConstructors();
      if (open.length > 0) {
        send(
            make(
                ServerboundInteractPacket.class,
                entity,
                InteractionHand.MAIN_HAND,
                Vec3.ZERO,
                false));
        return;
      }
      for (Class<?> inner : ServerboundInteractPacket.class.getDeclaredClasses()) {
        if (inner.getSimpleName().equals("InteractionAction")) {
          Constructor<?> action = inner.getDeclaredConstructor(InteractionHand.class);
          action.setAccessible(true);
          for (Constructor<?> made : ServerboundInteractPacket.class.getDeclaredConstructors()) {
            if (made.getParameterCount() == 3) {
              made.setAccessible(true);
              send(
                  (Packet<?>)
                      made.newInstance(
                          entity, false, action.newInstance(InteractionHand.MAIN_HAND)));
              return;
            }
          }
        }
      }
      throw new IllegalStateException("No way to click an entity");
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Hit an entity. */
  void attack(int entity) throws IOException {
    try {
      Class<?> packet;
      try {
        packet = Class.forName("net.minecraft.network.protocol.game.ServerboundAttackPacket");
      } catch (ClassNotFoundException e) {
        Constructor<?> made = null;
        for (Constructor<?> one : ServerboundInteractPacket.class.getDeclaredConstructors()) {
          made = one.getParameterCount() == 3 ? one : made;
        }
        var attack = ServerboundInteractPacket.class.getDeclaredField("ATTACK_ACTION");
        attack.setAccessible(true);
        made.setAccessible(true);
        send((Packet<?>) made.newInstance(entity, false, attack.get(null)));
        return;
      }
      send((Packet<?>) packet.getConstructor(int.class).newInstance(entity));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** How many slots the open menu has without those of the player. */
  int menuSize() {
    return menu.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) - 35;
  }

  /** The packets of a type, oldest first. */
  <T> List<T> all(Class<T> type) {
    return packets.stream().filter(type::isInstance).map(type::cast).toList();
  }

  <T> T last(Class<T> type) {
    List<T> all = all(type);
    return all.isEmpty() ? null : all.getLast();
  }

  RegistryAccess registries() {
    return registries;
  }

  boolean heard(String text) {
    return chat.stream().anyMatch(line -> line.contains(text));
  }

  // ==========================================
  // Connection
  // ==========================================

  @SuppressWarnings("unchecked")
  synchronized void send(Packet<?> packet) throws IOException {
    ByteBuf body = Unpooled.buffer();
    ((ProtocolInfo<net.minecraft.network.PacketListener>) outgoing)
        .codec()
        .encode(body, (Packet<net.minecraft.network.PacketListener>) packet);
    byte[] data = bytes(body);
    ByteBuf frame = Unpooled.buffer();
    if (threshold >= 0) {
      if (data.length >= threshold) {
        writeInt(frame, data.length);
        Deflater deflater = new Deflater();
        deflater.setInput(data);
        deflater.finish();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) {
          frame.writeBytes(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
      } else {
        writeInt(frame, 0);
        frame.writeBytes(data);
      }
    } else {
      frame.writeBytes(data);
    }
    byte[] content = bytes(frame);
    ByteBuf whole = Unpooled.buffer();
    writeInt(whole, content.length);
    whole.writeBytes(content);
    out.write(bytes(whole));
    out.flush();
  }

  private void read() {
    try {
      while (true) {
        byte[] frame = new byte[readInt()];
        in.readFully(frame);
        received += frame.length;
        ByteBuf data = Unpooled.wrappedBuffer(frame);
        if (threshold >= 0) {
          int length = readInt(data);
          if (length > 0) {
            Inflater inflater = new Inflater();
            inflater.setInput(bytes(data));
            byte[] whole = new byte[length];
            inflater.inflate(whole);
            inflater.end();
            data = Unpooled.wrappedBuffer(whole);
          }
        }
        Packet<?> packet;
        try {
          packet = (Packet<?>) incoming.codec().decode(data);
        } catch (Throwable t) {
          unreadable.add(t);
          continue;
        }
        if (!(packet instanceof ClientboundLevelChunkWithLightPacket)) {
          packets.add(packet);
        }
        try {
          answer(packet);
          onPacket.accept(packet);
        } catch (IOException e) {
          throw e;
        } catch (Throwable t) {
          unreadable.add(t);
          t.printStackTrace();
        }
      }
    } catch (Exception e) {
      // The connection ended
    } finally {
      closed = true;
      playing = false;
      close();
    }
  }

  private void answer(Packet<?> packet) throws Exception {
    switch (packet) {
      case ClientboundLoginDisconnectPacket p -> kicked = p.reason().getString();
      case ClientboundLoginFinishedPacket p -> {
        send(ServerboundLoginAcknowledgedPacket.INSTANCE);
        if (hasOptions()) {
          threshold = laterThreshold;
        }
        incoming = ConfigurationProtocols.CLIENTBOUND;
        outgoing = ConfigurationProtocols.SERVERBOUND;
        send(new ServerboundClientInformationPacket(ClientInformation.createDefault()));
      }
      case ClientboundSelectKnownPacks p -> send(new ServerboundSelectKnownPacks(List.of()));
      case ClientboundRegistryDataPacket p ->
          synced.computeIfAbsent(p.registry(), key -> new ArrayList<>()).addAll(p.entries());
      case ClientboundUpdateTagsPacket p -> {
        if (!playing) {
          tags = tagsOf(p);
        }
      }
      case ClientboundFinishConfigurationPacket p -> {
        registries = load();
        send(ServerboundFinishConfigurationPacket.INSTANCE);
        incoming =
            GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registries));
        outgoing =
            GameProtocols.SERVERBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(registries), context());
        dialog = null;
      }
      case ClientboundLoginPacket p -> {
        entityId = p.playerId();
        playing = true;
      }
      case ClientboundStartConfigurationPacket p -> {
        playing = false;
        send(ServerboundConfigurationAcknowledgedPacket.INSTANCE);
        incoming = ConfigurationProtocols.CLIENTBOUND;
        outgoing = ConfigurationProtocols.SERVERBOUND;
      }
      case ClientboundPlayerPositionPacket p -> {
        Vec3 at = p.change().position();
        java.util.Set<net.minecraft.world.entity.Relative> relative = p.relatives();
        position =
            new Vec3(
                at.x + (relative.contains(net.minecraft.world.entity.Relative.X) ? position.x : 0),
                at.y + (relative.contains(net.minecraft.world.entity.Relative.Y) ? position.y : 0),
                at.z + (relative.contains(net.minecraft.world.entity.Relative.Z) ? position.z : 0));
        if (ServerboundAcceptTeleportationPacket.class.getConstructors()[0].getParameterCount()
            == 1) {
          send(make(ServerboundAcceptTeleportationPacket.class, p.id()));
          send(new ServerboundMovePlayerPacket.PosRot(position, 0, 0, true, false));
        } else {
          send(
              make(
                  ServerboundAcceptTeleportationPacket.class,
                  p.id(),
                  position.x,
                  position.y,
                  position.z,
                  0f,
                  0f));
        }
        send(new ServerboundPlayerLoadedPacket());
      }
      case ClientboundChunkBatchFinishedPacket p ->
          send(new ServerboundChunkBatchReceivedPacket(20));
      case ClientboundKeepAlivePacket p -> send(new ServerboundKeepAlivePacket(p.getId()));
      case ClientboundPingPacket p -> send(new ServerboundPongPacket(p.getId()));
      case ClientboundDisconnectPacket p -> kicked = p.reason().getString();
      case ClientboundShowDialogPacket p -> {
        dialog =
            Dialog.DIRECT_CODEC
                .encodeStart(
                    registries.createSerializationContext(JsonOps.INSTANCE), p.dialog().value())
                .getOrThrow()
                .getAsJsonObject();
        dialogs++;
      }
      case ClientboundClearDialogPacket p -> dialog = null;
      case ClientboundOpenScreenPacket p -> {
        menu.clear();
        container = p.getContainerId();
        menuTitle = p.getTitle().getString();
      }
      case ClientboundContainerSetContentPacket p -> {
        containerState = p.stateId();
        for (int slot = 0; slot < p.items().size(); slot++) {
          item(p.containerId(), slot, p.items().get(slot));
        }
      }
      case ClientboundContainerSetSlotPacket p -> {
        containerState = p.getStateId();
        item(p.getContainerId(), p.getSlot(), p.getItem());
      }
      case ClientboundSetPlayerInventoryPacket p -> item(0, 100 + p.slot(), p.contents());
      case ClientboundContainerClosePacket p -> {
        container = 0;
        menuTitle = "";
      }
      case ClientboundBossEventPacket p ->
          p.dispatch(
              new ClientboundBossEventPacket.Handler() {
                @Override
                public void add(
                    UUID id,
                    Component name,
                    float progress,
                    net.minecraft.world.BossEvent.BossBarColor color,
                    net.minecraft.world.BossEvent.BossBarOverlay overlay,
                    boolean dark,
                    boolean music,
                    boolean fog) {
                  bars.put(id, name.getString());
                  barProgress.put(id, progress);
                }

                @Override
                public void remove(UUID id) {
                  bars.remove(id);
                }

                @Override
                public void updateName(UUID id, Component name) {
                  bars.replace(id, name.getString());
                }

                @Override
                public void updateProgress(UUID id, float progress) {
                  barProgress.put(id, progress);
                }
              });
      case ClientboundSetActionBarTextPacket p -> actionBars.add(p.text().getString());
      case ClientboundSetTitleTextPacket p -> titles.add(p.text().getString());
      case ClientboundSetSubtitleTextPacket p -> titles.add(p.text().getString());
      case ClientboundSoundPacket p -> sounds.add(p.getSound().value().location().getPath());
      case ClientboundLevelParticlesPacket p -> {
        Object particle = get(p, "particle", "getParticle");
        particles.add(
            net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE
                .getKey(((net.minecraft.core.particles.ParticleOptions) particle).getType())
                .getPath());
      }
      case ClientboundAddEntityPacket p -> {
        entityData.put(p.getId(), new java.util.concurrent.ConcurrentHashMap<>());
        moved(p.getId(), new Vec3(p.getX(), p.getY(), p.getZ()));
        entities.put(
            p.getId(), net.minecraft.world.entity.EntityType.getKey(p.getType()).getPath());
      }
      case ClientboundEntityPositionSyncPacket p -> moved(p.id(), end(get(p, "values", "position")));
      case ClientboundTeleportEntityPacket p -> moved(p.id(), p.change().position());
      case ClientboundMoveEntityPacket p -> moved(p);
      case ClientboundRemoveEntitiesPacket p -> {
        for (Object id : (Iterable<?>) get(p, "entityIds", "getEntityIds")) {
          entities.remove(id);
          entityTexts.remove(id);
          entityData.remove(id);
          entityPositions.remove(id);
        }
      }
      case ClientboundSetEntityDataPacket p -> {
        for (var value : p.packedItems()) {
          entityData
              .computeIfAbsent(p.id(), id -> new java.util.concurrent.ConcurrentHashMap<>())
              .put(value.id(), value.value());
          Object content =
              value.value() instanceof Optional<?> maybe ? maybe.orElse(null) : value.value();
          if (content instanceof Component text) {
            entityTexts.merge(p.id(), text.getString(), (old, now) -> old + "|" + now);
          }
        }
      }
      case ClientboundSetObjectivePacket p -> {
        if (p.getMethod() == ClientboundSetObjectivePacket.METHOD_REMOVE) {
          sidebarTitle = null;
          sidebarLines.clear();
        } else {
          sidebarTitle = p.getDisplayName().getString();
        }
      }
      case ClientboundSetScorePacket p ->
          sidebarLines.put(p.owner(), p.display().map(Component::getString).orElse(p.owner()));
      case ClientboundResetScorePacket p -> sidebarLines.remove(p.owner());
      case ClientboundSetPlayerTeamPacket p ->
          p.getParameters()
              .ifPresent(
                  team -> {
                    Object prefix = getOr(team, "playerPrefix", "getPlayerPrefix");
                    Object suffix = getOr(team, "playerSuffix", "getPlayerSuffix");
                    prefixes.put(
                        p.getName(),
                        ((Component) prefix).getString() + "~" + ((Component) suffix).getString());
                  });
      case ClientboundCommandSuggestionsPacket p ->
          suggestions = p.suggestions().stream().map(entry -> entry.text()).toList();
      case ClientboundPlayerAbilitiesPacket p -> canFly = p.canFly();
      case ClientboundSetExperiencePacket p -> experience = p.getTotalExperience();
      case ClientboundSystemChatPacket p -> {
        if (!p.overlay()) {
          chat.add(p.content().getString());
        }
      }
      case ClientboundPlayerChatPacket p -> chat.add(text(p.unsignedContent(), p.body().content()));
      case ClientboundDisguisedChatPacket p -> chat.add(p.message().getString());
      default -> {
        // The name of this one differs between versions
        if (packet.getClass().getSimpleName().contains("Compression")) {
          for (Method method : packet.getClass().getDeclaredMethods()) {
            if (method.getReturnType() == int.class
                && method.getName().toLowerCase().contains("threshold")) {
              int limit = (int) method.invoke(packet);
              // Since 26.4 it only starts when the client has confirmed the login
              if (hasOptions()) {
                laterThreshold = limit;
              } else {
                threshold = limit;
              }
            }
          }
        }
      }
    }
  }

  /** Where an entity is or is moving to, or null if it isn't there. */
  Vec3 positionOf(int entity) {
    VecDeltaCodec position = entityPositions.get(entity);
    return position == null ? null : position.delta(Vec3.ZERO).reverse();
  }

  private void moved(int entity, Vec3 to) {
    VecDeltaCodec position = new VecDeltaCodec();
    position.setBase(to);
    entityPositions.put(entity, position);
  }

  private void moved(ClientboundMoveEntityPacket packet) throws ReflectiveOperationException {
    var id = ClientboundMoveEntityPacket.class.getDeclaredField("entityId");
    id.setAccessible(true);
    VecDeltaCodec position = entityPositions.get(id.getInt(packet));
    if (!packet.hasPosition() || position == null) {
      return;
    }
    Object to;
    try {
      // Since 26.x a packet can hold several steps
      Object delta = packet.getClass().getMethod("getPositionDelta").invoke(packet);
      Class<?> type = Class.forName("net.minecraft.network.protocol.game.VecDelta");
      to = type.getMethod("decode", VecDeltaCodec.class).invoke(delta, position);
    } catch (NoSuchMethodException e) {
      to =
          VecDeltaCodec.class
              .getMethod("decode", long.class, long.class, long.class)
              .invoke(
                  position,
                  ((Number) get(packet, "getXa")).longValue(),
                  ((Number) get(packet, "getYa")).longValue(),
                  ((Number) get(packet, "getZa")).longValue());
    }
    moved(id.getInt(packet), end(to));
  }

  private static Vec3 end(Object position) throws ReflectiveOperationException {
    if (position instanceof Vec3 there) {
      return there;
    }
    if (position instanceof net.minecraft.world.entity.PositionMoveRotation there) {
      return there.position();
    }
    var end = Class.forName("net.minecraft.world.entity.PositionPath").getMethod("endPosition");
    return (Vec3) end.invoke(position);
  }

  private void item(int window, int slot, net.minecraft.world.item.ItemStack item) {
    Map<Integer, String> items = window == 0 ? inventory : menu;
    if (item.isEmpty()) {
      items.remove(slot);
    } else {
      items.put(slot, item.getCount() + "x" + item.getHoverName().getString());
    }
  }

  /** The slot of the open menu whose item has this name, or -1. */
  int slotOf(String name) {
    for (Map.Entry<Integer, String> slot : menu.entrySet()) {
      if (slot.getValue().endsWith("x" + name)) {
        return slot.getKey();
      }
    }
    return -1;
  }

  /** Ask the server what may follow, like the Tab key. */
  List<String> tab(String line) throws Exception {
    suggestions = null;
    send(new ServerboundCommandSuggestionPacket(1, line));
    await("suggestions for " + line, b -> b.suggestions != null);
    return suggestions;
  }

  /** Call the method that this version has. */
  static Object get(Object target, String... names) throws ReflectiveOperationException {
    for (String name : names) {
      try {
        return target.getClass().getMethod(name).invoke(target);
      } catch (NoSuchMethodException e) {
        // The other name
      }
    }
    throw new NoSuchMethodException(target.getClass() + " " + List.of(names));
  }

  private static Object getOr(Object target, String... names) {
    try {
      return get(target, names);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String text(Object unsigned, String signed) {
    Object content = unsigned instanceof Optional<?> maybe ? maybe.orElse(null) : unsigned;
    return content instanceof Component component ? component.getString() : signed;
  }

  private static boolean hasOptions() {
    try {
      ClientboundLoginFinishedPacket.class.getMethod("options");
      return true;
    } catch (NoSuchMethodException e) {
      return false;
    }
  }

  private static GameProtocols.Context context() {
    return (GameProtocols.Context)
        java.lang.reflect.Proxy.newProxyInstance(
            Bot.class.getClassLoader(),
            new Class<?>[] {GameProtocols.Context.class},
            (proxy, method, args) -> true);
  }

  @SuppressWarnings("unchecked")
  private static Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload>
      tagsOf(ClientboundUpdateTagsPacket packet) throws ReflectiveOperationException {
    Method getter;
    try {
      getter = packet.getClass().getMethod("getTags");
    } catch (NoSuchMethodException e) {
      getter = packet.getClass().getMethod("tags");
    }
    return (Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload>)
        getter.invoke(packet);
  }

  // Every bot of a test joins the same server, and Paper lets a program load these only once
  private static RegistryAccess loaded;

  private RegistryAccess load() throws Exception {
    synchronized (Bot.class) {
      if (loaded == null) {
        loaded = loadFirst();
      }
      return loaded;
    }
  }

  /** The registries of the server, as the client builds them. */
  private RegistryAccess loadFirst() throws Exception {
    RegistryAccess.Frozen fixed = RegistryLayer.STATIC_ACCESS;
    List<HolderLookup.RegistryLookup<?>> lookups = new ArrayList<>();
    List<Registry.PendingTags<?>> pending = new ArrayList<>();
    fixed
        .registries()
        .forEach(
            entry -> {
              TagNetworkSerialization.NetworkPayload payload = tags.get(entry.key());
              if (payload != null) {
                pending.add(pending(entry.value(), payload));
              }
            });
    lookups.addAll(net.minecraft.tags.TagLoader.buildUpdatedLookups(fixed, pending));
    Map<ResourceKey<? extends Registry<?>>, RegistryDataLoader.NetworkedRegistryData> data =
        new HashMap<>();
    synced.forEach(
        (key, entries) ->
            data.put(
                key,
                new RegistryDataLoader.NetworkedRegistryData(
                    entries,
                    tags.getOrDefault(key, TagNetworkSerialization.NetworkPayload.EMPTY))));
    Object loaded = null;
    for (Method method : RegistryDataLoader.class.getMethods()) {
      if (method.getName().equals("load") && method.getParameterTypes()[0] == Map.class) {
        List<Object> args =
            new ArrayList<>(
                List.of(
                    data,
                    ResourceProvider.EMPTY,
                    lookups,
                    RegistryDataLoader.SYNCHRONIZED_REGISTRIES));
        if (method.getParameterCount() == 5) {
          args.add((Executor) Runnable::run);
        }
        loaded = method.invoke(null, args.toArray());
      }
    }
    if (loaded instanceof CompletableFuture<?> future) {
      loaded = future.join();
    }
    pending.forEach(Registry.PendingTags::apply);
    Map<ResourceKey<? extends Registry<?>>, Registry<?>> all = new HashMap<>();
    fixed.registries().forEach(entry -> all.put(entry.key(), entry.value()));
    ((RegistryAccess) loaded).registries().forEach(entry -> all.put(entry.key(), entry.value()));
    RegistryAccess.Frozen whole = new RegistryAccess.ImmutableRegistryAccess(all).freeze();
    bindItems(whole);
    return whole;
  }

  /** Since 26.x items only know their name and other defaults once the registries are there. */
  private static void bindItems(RegistryAccess.Frozen registries)
      throws ReflectiveOperationException {
    Object initializers;
    try {
      initializers =
          net.minecraft.core.registries.BuiltInRegistries.class
              .getField("DATA_COMPONENT_INITIALIZERS")
              .get(null);
    } catch (NoSuchFieldException e) {
      return;
    }
    Object pending =
        initializers
            .getClass()
            .getMethod("build", HolderLookup.Provider.class)
            .invoke(initializers, registries);
    for (Object one : (List<?>) pending) {
      Class.forName("net.minecraft.core.component.DataComponentInitializers$PendingComponents")
          .getMethod("apply")
          .invoke(one);
    }
  }

  private static <T> Registry.PendingTags<T> pending(
      Registry<T> registry, TagNetworkSerialization.NetworkPayload payload) {
    return registry.prepareTagReload(payload.resolve(registry));
  }

  /** Make a packet whose constructor is a bit different in each version. */
  static <T> T make(Class<T> type, Object... args) {
    for (Constructor<?> constructor : type.getConstructors()) {
      if (constructor.getParameterCount() == args.length) {
        Object[] used = args.clone();
        for (int i = 0; i < used.length; i++) {
          if (used[i] == null && constructor.getParameterTypes()[i] == Optional.class) {
            used[i] = Optional.empty();
          }
        }
        try {
          return type.cast(constructor.newInstance(used));
        } catch (IllegalArgumentException e) {
          continue;
        } catch (ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      }
    }
    throw new IllegalStateException("No fitting constructor in " + type);
  }

  private static byte[] bytes(ByteBuf buffer) {
    byte[] bytes = new byte[buffer.readableBytes()];
    buffer.readBytes(bytes);
    return bytes;
  }

  private static void writeInt(ByteBuf buffer, int value) {
    while ((value & ~0x7F) != 0) {
      buffer.writeByte(value & 0x7F | 0x80);
      value >>>= 7;
    }
    buffer.writeByte(value);
  }

  private static int readInt(ByteBuf buffer) {
    int value = 0;
    for (int shift = 0; ; shift += 7) {
      byte part = buffer.readByte();
      value |= (part & 0x7F) << shift;
      if (part >= 0) {
        return value;
      }
    }
  }

  private int readInt() throws IOException {
    int value = 0;
    for (int shift = 0; ; shift += 7) {
      byte part = in.readByte();
      value |= (part & 0x7F) << shift;
      if (part >= 0) {
        return value;
      }
    }
  }

  @Override
  public void close() {
    try {
      socket.close();
    } catch (IOException e) {
      // Closed already
    }
  }
}
