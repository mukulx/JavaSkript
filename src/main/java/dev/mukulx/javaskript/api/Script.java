package dev.mukulx.javaskript.api;

import dev.mukulx.javaskript.api.chat.ChatHelper;
import dev.mukulx.javaskript.api.command.CommandBuilder;
import dev.mukulx.javaskript.api.command.CommandHelper;
import dev.mukulx.javaskript.api.data.PlayerData;
import dev.mukulx.javaskript.api.dialog.Form;
import dev.mukulx.javaskript.api.dialog.JoiningPlayer;
import dev.mukulx.javaskript.api.economy.EconomyHelper;
import dev.mukulx.javaskript.api.event.EventHelper;
import dev.mukulx.javaskript.api.event.EventSubscription;
import dev.mukulx.javaskript.api.gui.ItemBuilder;
import dev.mukulx.javaskript.api.gui.Menu;
import dev.mukulx.javaskript.api.particle.ParticleEffect;
import dev.mukulx.javaskript.api.particle.ParticleHelper;
import dev.mukulx.javaskript.api.sidebar.Sidebar;
import dev.mukulx.javaskript.api.sidebar.SidebarHelper;
import dev.mukulx.javaskript.util.ServerUtil;
import dev.mukulx.javaskript.util.TextUtil;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;

/**
 * An optional base class that makes scripts short. Everything in it works from {@code onEnable} on,
 * and is cleaned up when the script unloads.
 *
 * <pre>{@code
 * @FoliaSupport
 * public class Hello extends Script {
 *   public void onEnable() {
 *     command("hello", player -> send(player, "<gold>Hi " + player.getName()));
 *     on(PlayerJoinEvent.class, e -> data(e.getPlayer()).add("joins", 1));
 *   }
 * }
 * }</pre>
 */
public abstract class Script {

  protected ScriptScheduler scheduler;
  protected ScriptConfig config;
  protected CommandHelper commands;
  protected EventHelper events;
  protected CooldownHelper cooldowns;
  protected ChatHelper chat;
  protected DialogHelper dialogs;
  protected SidebarHelper sidebars;
  protected HologramHelper holograms;
  protected ParticleHelper particles;
  protected MannequinHelper mannequins;
  protected BossBarHelper bossBars;
  protected ActionBarHelper actionBars;
  protected EconomyHelper economy;

  /** Called when the script has loaded. */
  public void onEnable() {}

  /** Called before the script unloads. */
  public void onDisable() {}

  // ==========================================
  // Commands and events
  // ==========================================

  /** A command for players. */
  protected CommandBuilder command(String name, Consumer<Player> action) {
    return commands.create(name).executesPlayer((player, ctx) -> action.accept(player)).register();
  }

  /** A command for players that takes arguments. */
  protected CommandBuilder command(String name, BiConsumer<Player, String[]> action) {
    return commands
        .create(name)
        .executesPlayer((player, ctx) -> action.accept(player, ctx.rawArgs()))
        .register();
  }

  protected <T extends Event> EventSubscription<T> on(Class<T> event, Consumer<T> action) {
    return events.on(event, action);
  }

  // ==========================================
  // Tasks
  // ==========================================

  /** Run again and again. 20 ticks are one second. */
  protected TaskHandle every(long ticks, Runnable action) {
    return scheduler.runTimerHandle(action, ticks, ticks);
  }

  /** Run once after some ticks. 20 ticks are one second. */
  protected TaskHandle later(long ticks, Runnable action) {
    return scheduler.runLaterHandle(action, ticks);
  }

  /** Run once after some ticks, where the entity or player may be changed on Folia as well. */
  protected void later(Entity entity, long ticks, Runnable action) {
    scheduler.runAtEntityLater(entity, action, ticks);
  }

  /** Run in the background, for slow work that does not touch the world. */
  protected void async(Runnable action) {
    scheduler.runAsync(action);
  }

  // ==========================================
  // Text
  // ==========================================

  /** Send a message with MiniMessage or {@code &} colors. */
  protected void send(CommandSender receiver, String text) {
    receiver.sendMessage(TextUtil.parse(text));
  }

  protected void broadcast(String text) {
    ServerUtil.broadcast(TextUtil.parse(text));
  }

  /**
   * Send a message with values from players, e.g. {@code send(player, "<gold>{home} is set",
   * "home", typed)}. The text may have formatting, the values are shown exactly as they are.
   *
   * @param values names and values in turn
   */
  protected void send(CommandSender receiver, String text, Object... values) {
    send(receiver, SafeText.fill(text, values));
  }

  /** Broadcast a message with values from players, as {@code send} does. */
  protected void broadcast(String text, Object... values) {
    broadcast(SafeText.fill(text, values));
  }

  /**
   * Text from a player for any place that takes formatted text, e.g. {@code item(Material.PAPER,
   * "<gold>" + safe(typed))}. It is shown exactly as typed.
   */
  protected String safe(Object value) {
    return SafeText.of(value);
  }

  /** Ask for text in a window. The action does not run if the player closes it. */
  protected void ask(Player player, String question, Consumer<String> answer) {
    form(question)
        .textField("answer", "")
        .button("OK", (who, answers) -> answer.accept(answers.text("answer")))
        .closeText("Cancel")
        .ownedBy(answer)
        .open(player);
  }

  /** Ask yes or no in a window. The action runs on yes. */
  protected void confirm(Player player, String question, Runnable yes) {
    dialogs.confirmation(question).onYes("Yes", (Player who) -> yes.run()).onNo("No").send(player);
  }

  // ==========================================
  // Particles
  // ==========================================

  /**
   * Particles to show with {@code spawn(...)} or as a shape. The text is the name and any options.
   *
   * @param text e.g. {@code flame} or {@code dust red size:2 count:20}
   */
  protected ParticleEffect particle(String text) {
    return particles.create(text);
  }

  protected ParticleEffect particle(Particle particle) {
    return particles.create(particle);
  }

  /** Show particles at a place. */
  protected ParticleEffect particle(Location location, String text) {
    return particles.create(text).spawn(location);
  }

  protected ParticleEffect particle(Location location, String text, int count) {
    return particles.create(text).count(count).spawn(location);
  }

  /** Show particles at an entity or player. */
  protected ParticleEffect particle(Entity entity, String text) {
    return particles.create(text).spawn(entity);
  }

  protected ParticleEffect particle(Entity entity, String text, int count) {
    return particles.create(text).count(count).spawn(entity);
  }

  // ==========================================
  // Menus, windows, sidebars and data
  // ==========================================

  /** A menu that is as large as its items need. */
  protected Menu menu(String title) {
    return Menu.of(title);
  }

  protected Menu menu(String title, int rows) {
    return Menu.of(title, rows);
  }

  /** An item; lines of the text after the first are its lore. */
  protected ItemBuilder item(Material material, String text) {
    return Menu.icon(material, text);
  }

  /** A window with text, pictures, inputs and buttons. */
  protected Form form(String title) {
    return Form.of(title);
  }

  /** A sidebar for everyone, updated once a second. */
  protected Sidebar sidebar(String title, Function<Player, List<String>> lines) {
    return sidebars.create(title, lines).showAll();
  }

  /** Saved values of a player, shared by all scripts. */
  protected PlayerData data(OfflinePlayer player) {
    return PlayerData.of(player);
  }

  /** Saved values of someone who has not joined yet. */
  protected PlayerData data(JoiningPlayer visitor) {
    return PlayerData.of(visitor.id());
  }

  /** The players with the highest value, best first. */
  protected List<PlayerData.Top> top(String key, int amount) {
    return PlayerData.top(key, amount);
  }
}
