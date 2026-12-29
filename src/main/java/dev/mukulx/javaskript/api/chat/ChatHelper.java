package dev.mukulx.javaskript.api.chat;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.SafeText;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;

/**
 * Universal, high-performance Chat API for JavaSkript.
 *
 * <p>Provides:
 *
 * <ul>
 *   <li>Interactive {@link ChatBuilder} for clickable text and hover tooltips
 *   <li>Interactive {@link ChatConfirmation} for Yes/No and Confirm/Cancel workflows
 *   <li>Private chat prompts and typed number validation ({@link #prompt})
 *   <li>Paginated interactive lists with next/previous buttons ({@link #pager})
 *   <li>Pixel-perfect centered text banners ({@link #sendCentered})
 *   <li>Automatic token cleanup and Folia-safe execution
 * </ul>
 */
public class ChatHelper implements Listener {

  private static final PlainTextComponentSerializer PLAIN_SERIALIZER =
      PlainTextComponentSerializer.plainText();

  // Global action token registry: token -> ActionEntry
  private static final Map<String, ActionEntry> GLOBAL_ACTIONS = new ConcurrentHashMap<>();

  private static final java.util.regex.Pattern STRIP_AMP =
      java.util.regex.Pattern.compile("&[0-9a-fk-orA-FK-OR]");
  private static final java.util.regex.Pattern STRIP_SECTION =
      java.util.regex.Pattern.compile("§[0-9a-fk-orA-FK-OR]");
  private static final java.util.regex.Pattern STRIP_TAGS =
      java.util.regex.Pattern.compile("<[^>]*>");

  private final JavaSkriptPlugin plugin;
  private final String scriptKey;

  // Active chat prompts: player UUID -> PromptContext
  private final Map<UUID, PromptContext> activePrompts = new ConcurrentHashMap<>();
  private boolean listenerRegistered = false;
  private volatile boolean closed = false;

  public ChatHelper(JavaSkriptPlugin plugin, String scriptKey) {
    this.plugin = plugin;
    this.scriptKey = scriptKey != null ? scriptKey : "api";
  }

  /** True once the owning script unloaded; its callbacks must not run anymore. */
  boolean isClosed() {
    return closed;
  }

  public JavaSkriptPlugin getPlugin() {
    return plugin;
  }

  // ==========================================
  // Core Builders & Workflows
  // ==========================================

  /** Create a new fluent {@link ChatBuilder} for interactive components. */
  public ChatBuilder builder() {
    return new ChatBuilder(this);
  }

  /** Create an interactive Yes/No or Confirm/Cancel workflow for a player. */
  public ChatConfirmation confirm(Player player) {
    return new ChatConfirmation(this, player);
  }

  /** Create a paginated list view with clickable navigation buttons. */
  public <T> ChatPager<T> pager(Player player, String title, List<T> items) {
    return new ChatPager<>(this, player, title, items);
  }

  // ==========================================
  // Private Chat Input Prompts
  // ==========================================

  /**
   * Prompt a player for chat input. Their next chat message will be hidden from everyone else and
   * delivered directly to the callback.
   *
   * @param player The player to prompt
   * @param message Prompt question displayed to the player
   * @param onInput Consumer receiving (Player, rawInputText)
   */
  public void prompt(Player player, String message, BiConsumer<Player, String> onInput) {
    prompt(player, message, Duration.ofSeconds(60), onInput, null);
  }

  /**
   * Prompt a player for chat input with custom timeout and cancel handler.
   *
   * @param player The player to prompt
   * @param message Prompt question displayed to the player
   * @param timeout Maximum wait duration before expiring
   * @param onInput Consumer receiving (Player, rawInputText)
   * @param onCancel Optional callback if player types 'cancel' or times out
   */
  public void prompt(
      Player player,
      String message,
      Duration timeout,
      BiConsumer<Player, String> onInput,
      Consumer<Player> onCancel) {

    beginPrompt(
        player,
        new PromptContext(
            message,
            timeout,
            (p, text) -> new PromptAnswer(() -> onInput.accept(p, text), null),
            onCancel));
  }

  private void beginPrompt(Player player, PromptContext ctx) {
    if (player == null || !player.isOnline()) return;

    UUID uuid = player.getUniqueId();
    synchronized (this) {
      if (closed) return;
      ensureListenerRegistered();
      activePrompts.put(uuid, ctx);
    }
    send(player, ctx.message);
    scheduleTimeout(player, ctx);
  }

  private void scheduleTimeout(Player player, PromptContext ctx) {
    Duration timeout = ctx.timeout;
    if (timeout == null || timeout.isZero() || timeout.isNegative()) return;

    UUID uuid = player.getUniqueId();
    long delayTicks = Math.max(1L, timeout.toMillis() / 50L);
    ServerUtil.runLaterSync(
        plugin,
        () -> {
          // Only this prompt: the player may be answering a newer one by now
          if (activePrompts.remove(uuid, ctx) && player.isOnline() && !closed) {
            ServerUtil.runNowForPlayer(
                plugin,
                player,
                () ->
                    runPromptAction(
                        () -> {
                          send(player, "<gray>[Prompt expired due to inactivity.]</gray>");
                          if (ctx.onCancel != null) {
                            ctx.onCancel.accept(player);
                          }
                        }));
          }
        },
        delayTicks);
  }

  /**
   * Prompt a player for an integer with automatic bounds validation. Re-prompts on invalid input.
   */
  public void promptInteger(
      Player player, String message, int min, int max, BiConsumer<Player, Integer> onInput) {
    beginPrompt(
        player,
        new PromptContext(
            message,
            Duration.ofSeconds(60),
            (p, text) -> {
              int value;
              try {
                value = Integer.parseInt(text.trim());
              } catch (NumberFormatException e) {
                return new PromptAnswer(
                    null, "<red>Invalid number. Try again (or 'cancel'):</red>");
              }
              if (value < min || value > max) {
                return new PromptAnswer(null, boundsError(min, max));
              }
              return new PromptAnswer(() -> onInput.accept(p, value), null);
            },
            null));
  }

  /** Prompt a player for a double with automatic bounds validation. Re-prompts on invalid input. */
  public void promptDouble(
      Player player, String message, double min, double max, BiConsumer<Player, Double> onInput) {
    beginPrompt(
        player,
        new PromptContext(
            message,
            Duration.ofSeconds(60),
            (p, text) -> {
              double value;
              try {
                value = Double.parseDouble(text.trim());
              } catch (NumberFormatException e) {
                return new PromptAnswer(
                    null, "<red>Invalid decimal number. Try again (or 'cancel'):</red>");
              }
              if (!Double.isFinite(value) || value < min || value > max) {
                return new PromptAnswer(null, boundsError(min, max));
              }
              return new PromptAnswer(() -> onInput.accept(p, value), null);
            },
            null));
  }

  private static String boundsError(Number min, Number max) {
    return "<red>Value must be between " + min + " and " + max + ". Try again (or 'cancel'):</red>";
  }

  // ==========================================
  // Centered Chat Text
  // ==========================================

  /** Send pixel-perfect centered text to a command sender or player. */
  public void sendCentered(CommandSender sender, String message) {
    if (sender == null || message == null) return;
    sender.sendMessage(parse(center(message)));
  }

  /** Calculate and prepend spaces to center a chat line based on Minecraft character widths. */
  public String center(String message) {
    if (message == null || message.isEmpty()) return "";

    // Strip formatting tags using precompiled patterns
    String stripped =
        STRIP_TAGS
            .matcher(
                STRIP_SECTION.matcher(STRIP_AMP.matcher(message).replaceAll("")).replaceAll(""))
            .replaceAll("");
    stripped = SafeText.plain(stripped);

    int messagePxSize = 0;
    boolean isBold = message.contains("<bold>") || message.contains("&l") || message.contains("§l");

    for (char c : stripped.toCharArray()) {
      DefaultFontInfo dFI = DefaultFontInfo.getDefaultFontInfo(c);
      messagePxSize += isBold ? dFI.getBoldLength() : dFI.getLength();
    }

    int halvedMessageSize = messagePxSize / 2;
    int toCompensate = DefaultFontInfo.CENTER_PX - halvedMessageSize;
    int spaceLength = DefaultFontInfo.SPACE.getLength() + 1;
    int compensated = 0;
    StringBuilder sb = new StringBuilder();

    while (compensated < toCompensate) {
      sb.append(" ");
      compensated += spaceLength;
    }

    return sb.toString() + message;
  }

  // ==========================================
  // Chat Cleaning & Utilities
  // ==========================================

  /** Clear the chat box for a specific player by printing blank lines. */
  public void clearChat(Player player) {
    if (player != null && player.isOnline()) {
      for (int i = 0; i < 100; i++) {
        player.sendMessage(Component.empty());
      }
    }
  }

  /** Clear the chat box for all online players. */
  public void clearChatAll() {
    for (Player p : Bukkit.getOnlinePlayers()) {
      clearChat(p);
    }
  }

  /** Send formatted message (MiniMessage & legacy & supported). */
  public void send(CommandSender sender, String message) {
    if (sender != null && message != null) {
      sender.sendMessage(parse(message));
    }
  }

  /** Broadcast formatted message. */
  public void broadcast(String message) {
    if (message != null) {
      ServerUtil.broadcast(parse(message));
    }
  }

  /** Parse text into Adventure Component with default italics disabled. */
  public Component parse(String input) {
    return TextUtil.parse(input);
  }

  // ==========================================
  // Action Token Management
  // ==========================================

  public synchronized String registerAction(Consumer<Player> action, boolean singleUse) {
    if (closed) return "";
    String token = UUID.randomUUID().toString().substring(0, 8);
    GLOBAL_ACTIONS.put(token, new ActionEntry(action, singleUse, scriptKey));
    return token;
  }

  public void invalidateAction(String token) {
    if (token != null) {
      GLOBAL_ACTIONS.remove(token);
    }
  }

  public static boolean executeGlobalAction(Player player, String token) {
    if (token == null || player == null) return false;
    ActionEntry entry = GLOBAL_ACTIONS.get(token);
    if (entry != null) {
      if (entry.singleUse && !GLOBAL_ACTIONS.remove(token, entry)) {
        return false;
      }
      try {
        entry.action.accept(player);
        return true;
      } catch (Throwable t) {
        Bukkit.getLogger().warning("Error running chat action: " + t.getMessage());
      }
    }
    return false;
  }

  // ==========================================
  // Prompt Interception Listener
  // ==========================================

  private synchronized void ensureListenerRegistered() {
    if (!listenerRegistered && plugin != null) {
      Bukkit.getPluginManager().registerEvents(this, plugin);
      listenerRegistered = true;
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onAsyncChat(AsyncChatEvent event) {
    Player player = event.getPlayer();
    UUID uuid = player.getUniqueId();
    if (!activePrompts.containsKey(uuid)) return;

    AtomicReference<PromptReply> reply = new AtomicReference<>();
    // Validate and replace/remove together. Until valid input or cancellation, every reply is
    // private.
    // Parsing here is pure; neither messages nor script callbacks run on the chat thread.
    activePrompts.computeIfPresent(
        uuid,
        (id, ctx) -> {
          event.setCancelled(true);
          String text = PLAIN_SERIALIZER.serialize(event.message());
          if (text.equalsIgnoreCase("cancel")) {
            reply.set(
                new PromptReply(
                    null,
                    () -> {
                      send(player, "<gray>[Action canceled.]</gray>");
                      if (ctx.onCancel != null) {
                        ctx.onCancel.accept(player);
                      }
                    }));
            return null;
          }

          PromptAnswer answer = ctx.parser.parse(player, text);
          if (answer.error == null) {
            reply.set(new PromptReply(null, answer.callback));
            return null;
          }

          PromptContext retry =
              new PromptContext(ctx.message, ctx.timeout, ctx.parser, ctx.onCancel);
          reply.set(
              new PromptReply(
                  retry,
                  () -> {
                    if (activePrompts.get(uuid) == retry) {
                      send(player, answer.error);
                      send(player, retry.message);
                    }
                  }));
          return retry;
        });

    PromptReply pending = reply.get();
    if (pending != null) {
      if (pending.retry != null) {
        scheduleTimeout(player, pending.retry);
      }
      ServerUtil.runForPlayer(plugin, player, () -> runPromptAction(pending.action));
    }
  }

  private void runPromptAction(Runnable action) {
    if (closed) return;
    try {
      action.run();
    } catch (Throwable t) {
      plugin.getLogger().severe("Error in chat prompt callback: " + t.getMessage());
    }
  }

  // ==========================================
  // Lifecycle & Cleanup
  // ==========================================

  public synchronized void cleanup() {
    closed = true;
    activePrompts.clear();
    // Remove actions registered by this script
    GLOBAL_ACTIONS.entrySet().removeIf(e -> e.getValue().scriptKey.equals(this.scriptKey));
    if (listenerRegistered) {
      HandlerList.unregisterAll(this);
      listenerRegistered = false;
    }
  }

  private static class ActionEntry {
    final Consumer<Player> action;
    final boolean singleUse;
    final String scriptKey;

    ActionEntry(Consumer<Player> action, boolean singleUse, String scriptKey) {
      this.action = action;
      this.singleUse = singleUse;
      this.scriptKey = scriptKey;
    }
  }

  @FunctionalInterface
  private interface PromptParser {
    PromptAnswer parse(Player player, String text);
  }

  private record PromptAnswer(Runnable callback, String error) {}

  private record PromptReply(PromptContext retry, Runnable action) {}

  private static final class PromptContext {
    final String message;
    final Duration timeout;
    final PromptParser parser;
    final Consumer<Player> onCancel;

    PromptContext(
        String message, Duration timeout, PromptParser parser, Consumer<Player> onCancel) {
      this.message = message;
      this.timeout = timeout;
      this.parser = parser;
      this.onCancel = onCancel;
    }
  }
}
