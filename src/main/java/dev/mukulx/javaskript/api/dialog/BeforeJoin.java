package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.util.TextUtil;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;

/**
 * What a script asks everyone before they join, made with {@code dialogs.beforeJoin(...)}. It ends
 * when the script unloads.
 */
public final class BeforeJoin {

  static final int DEFAULT_SECONDS = 120;

  final String script;
  final Consumer<JoiningPlayer> handler;
  private volatile Predicate<JoiningPlayer> skip = visitor -> false;
  private volatile int seconds = DEFAULT_SECONDS;
  private volatile Component timeoutMessage;
  private volatile int order;
  private volatile boolean removed;

  BeforeJoin(String script, Consumer<JoiningPlayer> handler) {
    if (handler == null) {
      throw new IllegalArgumentException("beforeJoin needs something to run");
    }
    this.script = script;
    this.handler = handler;
  }

  /**
   * Let some players in without asking them. This runs in the background, so it may look something
   * up in a file or database.
   */
  public BeforeJoin skipIf(Predicate<JoiningPlayer> players) {
    Predicate<JoiningPlayer> before = skip;
    skip = visitor -> before.test(visitor) || players.test(visitor);
    return this;
  }

  /** How long a player has for all screens of this script. It is 120 seconds if not set. */
  public BeforeJoin timeout(int seconds) {
    if (seconds < 1) {
      throw new IllegalArgumentException("The time must be at least 1 second");
    }
    this.seconds = seconds;
    return this;
  }

  /**
   * @param message what a player who took too long is disconnected with
   */
  public BeforeJoin timeout(int seconds, String message) {
    timeout(seconds);
    this.timeoutMessage = TextUtil.parse(message);
    return this;
  }

  /** Lower numbers are asked first. It is 0 if not set, and then scripts go in load order. */
  public BeforeJoin order(int order) {
    this.order = order;
    return this;
  }

  /** Stop asking. Whoever is being asked right now has to join again. */
  public void remove() {
    JoinDialogs.remove(this);
  }

  boolean skips(JoiningPlayer visitor) {
    return skip.test(visitor);
  }

  int seconds() {
    return seconds;
  }

  Component timeoutMessage() {
    return timeoutMessage;
  }

  int order() {
    return order;
  }

  boolean removed() {
    return removed;
  }

  void markRemoved() {
    removed = true;
  }
}
