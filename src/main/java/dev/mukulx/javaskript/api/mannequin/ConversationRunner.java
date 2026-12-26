package dev.mukulx.javaskript.api.mannequin;

import dev.mukulx.javaskript.api.chat.ChatHelper;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Runs the conversation of one mannequin, separately for every player. */
final class ConversationRunner {

  private static final double MAX_DISTANCE = 10;
  private static final long ANSWER_TICKS = 60 * 20;

  /** Only touched on the thread of its player. */
  private static final class Session {
    final Conversation part;
    final List<String> answerTokens = new ArrayList<>();
    int nextLine = 0;
    ScheduledTask pending;

    Session(Conversation part) {
      this.part = part;
    }
  }

  private final CustomMannequin npc;
  private final ChatHelper chat;
  private final Conversation conversation;
  private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

  ConversationRunner(CustomMannequin npc, ChatHelper chat, Conversation conversation) {
    this.npc = npc;
    this.chat = chat;
    this.conversation = conversation;
  }

  /** Start talking, or skip to the next line when already talking. */
  void click(Player player) {
    Session session = sessions.get(player.getUniqueId());
    if (session != null && session.nextLine < session.part.lines().size()) {
      sayNext(player, session);
    } else {
      start(player, conversation);
    }
  }

  boolean isActive() {
    return !sessions.isEmpty();
  }

  void end(UUID player) {
    Session session = sessions.remove(player);
    if (session != null) {
      if (session.pending != null) {
        session.pending.cancel();
      }
      session.answerTokens.forEach(chat::invalidateAction);
    }
  }

  void endAll() {
    sessions.keySet().forEach(this::end);
  }

  private void start(Player player, Conversation part) {
    end(player.getUniqueId());
    Session session = new Session(part);
    sessions.put(player.getUniqueId(), session);
    sayNext(player, session);
  }

  private void sayNext(Player player, Session session) {
    if (session.pending != null) {
      session.pending.cancel();
    }
    if (sessions.get(player.getUniqueId()) != session) {
      return;
    }
    if (!isNear(player)) {
      end(player.getUniqueId());
      return;
    }

    List<String> lines = session.part.lines();
    player.sendMessage(speech(lines.get(session.nextLine++)));
    if (session.nextLine < lines.size()) {
      session.pending =
          player
              .getScheduler()
              .runDelayed(
                  chat.getPlugin(),
                  task -> sayNext(player, session),
                  null,
                  session.part.lineDelayTicks());
    } else if (session.part.answers().isEmpty()) {
      end(player.getUniqueId());
    } else {
      showAnswers(player, session);
    }
  }

  private void showAnswers(Player player, Session session) {
    for (Conversation.Answer answer : session.part.answers()) {
      String token = chat.registerAction(who -> choose(who, player, session, answer), false);
      session.answerTokens.add(token);
      player.sendMessage(
          Component.text("  » ", NamedTextColor.DARK_GRAY)
              .append(TextUtil.parse(answer.text()).colorIfAbsent(NamedTextColor.AQUA))
              .clickEvent(ClickEvent.runCommand("/__jsk_action " + token)));
    }
    session.pending =
        player
            .getScheduler()
            .runDelayed(chat.getPlugin(), task -> end(player.getUniqueId()), null, ANSWER_TICKS);
  }

  private void choose(Player who, Player owner, Session session, Conversation.Answer answer) {
    // The action command works for everyone who knows the token
    if (!who.getUniqueId().equals(owner.getUniqueId())
        || sessions.get(who.getUniqueId()) != session) {
      return;
    }
    end(who.getUniqueId());
    if (!isNear(who)) {
      return;
    }
    if (answer.action() != null) {
      npc.guard("conversation answer", () -> answer.action().accept(who, npc));
    }
    if (answer.followUp() != null) {
      start(who, answer.followUp());
    }
  }

  private Component speech(String line) {
    Component name = npc.name();
    Component text = TextUtil.parse(line);
    return name == null
        ? text
        : Component.empty().append(name).append(Component.text(": ")).append(text);
  }

  private boolean isNear(Player player) {
    Location at = npc.location();
    Location from = player.getLocation();
    return at != null
        && from.getWorld() == at.getWorld()
        && from.distanceSquared(at) <= MAX_DISTANCE * MAX_DISTANCE;
  }
}
