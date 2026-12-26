package dev.mukulx.javaskript.api.mannequin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.bukkit.entity.Player;

/**
 * What a mannequin says when it is clicked, with optional answers the player picks in chat.
 *
 * <pre>{@code
 * npc.talk(
 *     Conversation.say("Hello!", "Do you need a quest?")
 *         .answer("Yes", (player, m) -> startQuest(player))
 *         .answer("What kind?", Conversation.say("Ten zombies. Come back when you are ready."))
 *         .answer("No"));
 * }</pre>
 */
public final class Conversation {

  record Answer(String text, BiConsumer<Player, CustomMannequin> action, Conversation followUp) {}

  private final List<String> lines;
  private final List<Answer> answers = new ArrayList<>();
  private long lineDelayTicks = 30;

  private Conversation(List<String> lines) {
    this.lines = lines;
  }

  /** Start a conversation with one or more lines, shown one after another. */
  public static Conversation say(String... lines) {
    if (lines == null || lines.length == 0) {
      throw new IllegalArgumentException("A conversation needs at least one line");
    }
    return new Conversation(List.of(lines));
  }

  /** Add an answer that ends the conversation. */
  public Conversation answer(String text) {
    answers.add(new Answer(text, null, null));
    return this;
  }

  /** Add an answer that runs an action. */
  public Conversation answer(String text, BiConsumer<Player, CustomMannequin> action) {
    answers.add(new Answer(text, action, null));
    return this;
  }

  /** Add an answer that continues with another conversation. */
  public Conversation answer(String text, Conversation followUp) {
    answers.add(new Answer(text, null, followUp));
    return this;
  }

  /** Pause between two lines in seconds. Default is 1.5. */
  public Conversation lineDelay(double seconds) {
    this.lineDelayTicks = Math.max(1, Math.round(seconds * 20));
    return this;
  }

  List<String> lines() {
    return lines;
  }

  List<Answer> answers() {
    return answers;
  }

  long lineDelayTicks() {
    return lineDelayTicks;
  }
}
