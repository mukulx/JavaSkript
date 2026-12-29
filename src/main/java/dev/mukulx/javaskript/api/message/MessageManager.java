package dev.mukulx.javaskript.api.message;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.SafeText;
import dev.mukulx.javaskript.util.TextUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Manages plugin and system messages loaded from messages.yml.
 *
 * <p>Supports both MiniMessage tags (<green>, <bold>, <#hex>) and legacy section color codes.
 */
public class MessageManager {

  private static final java.util.regex.Pattern LEGACY_CODE =
      java.util.regex.Pattern.compile("[&§][0-9a-fk-orxA-FK-ORX#]");

  private final JavaSkriptPlugin plugin;
  private final File messagesFile;
  private volatile FileConfiguration config;

  public MessageManager(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
    this.messagesFile = new File(plugin.getDataFolder(), "messages.yml");
    load();
  }

  /** Load or reload messages.yml from disk. */
  public synchronized void load() {
    if (!messagesFile.exists()) {
      plugin.saveResource("messages.yml", false);
    }
    this.config = YamlConfiguration.loadConfiguration(messagesFile);
  }

  /** Reload messages.yml. */
  public synchronized void reload() {
    load();
  }

  /** Get raw string message from messages.yml or fallback. */
  public String getRaw(String path, String defaultMessage) {
    if (config == null) {
      return defaultMessage;
    }
    return config.getString(path, defaultMessage);
  }

  /**
   * Parse a message into a Component with placeholder replacement.
   *
   * @param path The YAML path in messages.yml
   * @param defaultMessage Default text if path not found
   * @param replacements Key-value pairs for replacement (e.g. "{player}", "Steve")
   * @return Formatted Component
   */
  public Component get(String path, String defaultMessage, String... replacements) {
    String raw = getRaw(path, defaultMessage);
    if (raw == null) {
      return Component.empty();
    }
    // Decided by the message itself, so a team called "R&B" does not switch the format
    boolean legacy = LEGACY_CODE.matcher(raw).find();

    return render(replacements != null ? fill(raw, replacements) : raw, legacy);
  }

  /** Parse message with a map of placeholders. */
  public Component get(String path, String defaultMessage, Map<String, String> placeholders) {
    String raw = getRaw(path, defaultMessage);
    if (raw == null) {
      return Component.empty();
    }
    // Decided by the message itself, so a team called "R&B" does not switch the format
    boolean legacy = LEGACY_CODE.matcher(raw).find();

    if (placeholders != null) {
      List<String> replacements = new ArrayList<>();
      placeholders.forEach(
          (key, value) -> {
            replacements.add(key != null ? "{" + key + "}" : null);
            replacements.add(value);
          });
      raw = fill(raw, replacements.toArray(String[]::new));
    }
    return render(raw, legacy);
  }

  /**
   * Replace all keys in one go, so that a value containing another key stays as it is. Values may
   * come from players and never count as formatting.
   */
  private static String fill(String text, String... replacements) {
    StringBuilder filled = new StringBuilder();
    int at = 0;
    next:
    while (at < text.length()) {
      for (int i = 0; i + 1 < replacements.length; i += 2) {
        String key = replacements[i];
        String value = replacements[i + 1];
        if (key != null && value != null && !key.isEmpty() && text.startsWith(key, at)) {
          filled.append(SafeText.of(value));
          at += key.length();
          continue next;
        }
      }
      filled.append(text.charAt(at++));
    }
    return filled.toString();
  }

  /** Send a configured message directly to a CommandSender. */
  public void send(
      CommandSender sender, String path, String defaultMessage, String... replacements) {
    if (sender == null) return;
    Component component = get(path, defaultMessage, replacements);
    sender.sendMessage(component);
  }

  /**
   * Escape MiniMessage tags in player-controlled text so names and chat cannot inject formatting or
   * click events that run commands.
   */
  public static String escapeMiniMessage(String input) {
    if (input == null) return "";
    // Escape backslash first, then angle bracket that opens MiniMessage tags.
    return input.replace("\\", "\\\\").replace("<", "\\<");
  }

  /** Parse MiniMessage or legacy formatting into a Component. */
  public Component parse(String message) {
    if (message == null || message.isEmpty()) {
      return Component.empty();
    }
    // If message contains legacy section codes, translate them first
    return render(message, LEGACY_CODE.matcher(message).find());
  }

  private Component render(String message, boolean legacy) {
    if (message.isEmpty()) {
      return Component.empty();
    }
    if (legacy) {
      message = message.replace('&', '§');
      Component parsed = LegacyComponentSerializer.legacySection().deserialize(message);
      return SafeText.isIn(message) ? TextUtil.showSafeText(parsed) : parsed;
    }
    try {
      return TextUtil.mini(message);
    } catch (Exception e) {
      return Component.text(SafeText.plain(message));
    }
  }
}
