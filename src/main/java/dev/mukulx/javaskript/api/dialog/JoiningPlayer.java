package dev.mukulx.javaskript.api.dialog;

import com.destroystokyo.paper.ClientOption;
import com.destroystokyo.paper.profile.PlayerProfile;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.translation.Translator;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Someone who is connecting and is not in the world yet, so there is no {@link Player}.
 *
 * <p>A script shows them screens and then calls {@link #allow} or {@link #kick}. Its handlers run
 * in the background: they may wait for a database or website, but must not touch the world. One
 * player's handlers never run at the same time.
 */
public final class JoiningPlayer {

  /** A window that can be shown again. */
  interface Screen {
    Dialog render(Component notice, IntFunction<Key> key);

    void clicked(int button, DialogResponseView view);
  }

  private enum Outcome {
    ALLOWED,
    KICKED
  }

  private record Click(Screen screen, int button, DialogResponseView view) {}

  /** For buttons in a dialog that was built by the script, which can't know its window. */
  private static final int ANY_WINDOW = 0;

  private static final Click WAKE_UP = new Click(null, 0, null);

  private final BeforeJoin asked;
  private final PlayerConfigurationConnection connection;
  private final PlayerProfile profile;
  private final JoinDialogs.Messages messages;
  // Only values, never objects of a script: these stay while the player is online
  private final Map<String, Object> answers = new ConcurrentHashMap<>();
  private final List<Consumer<Player>> onJoin = new ArrayList<>(); // guarded by this
  private final Map<Integer, Consumer<Answers>> handlers = new ConcurrentHashMap<>();
  private final AtomicInteger lastHandler = new AtomicInteger();
  private final BlockingQueue<Click> clicks = new LinkedBlockingQueue<>();

  // Guarded by this. Nothing slow happens inside, as the server thread passes clicks on.
  private Outcome outcome;
  private Component reason;
  private Screen screen;
  private int window;
  private boolean clickable;

  // Only used by the thread that runs the handlers
  private JoinForm made;
  private int windowWhenMade;
  private String retry;

  JoiningPlayer(
      BeforeJoin asked, PlayerConfigurationConnection connection, JoinDialogs.Messages messages) {
    this.asked = asked;
    this.connection = connection;
    this.profile = connection.getProfile();
    this.messages = messages;
  }

  // ==========================================
  // Who it is
  // ==========================================

  public UUID id() {
    return profile.getId();
  }

  public String name() {
    return profile.getName();
  }

  /** The language set in their game. */
  public Locale locale() {
    Locale locale = Translator.parseLocale(connection.getClientOption(ClientOption.LOCALE));
    return locale != null ? locale : Locale.US;
  }

  /** Where they connect from. */
  public InetSocketAddress address() {
    return connection.getClientAddress();
  }

  /** The player as someone who is offline, for saved data and to see if they played before. */
  public OfflinePlayer offline() {
    return Bukkit.getOfflinePlayer(id());
  }

  /** Paper's own connection, for everything this class does not have. */
  public PlayerConfigurationConnection connection() {
    return connection;
  }

  // ==========================================
  // Decide
  // ==========================================

  /** This script is done with the player. They join once no other script has a question left. */
  public void allow() {
    end(Outcome.ALLOWED, null);
  }

  /** Disconnect the player with a message. */
  public void kick(String message) {
    kick(TextUtil.parse(message));
  }

  public void kick(Component message) {
    end(Outcome.KICKED, message != null ? message : Component.empty());
  }

  /** Whether the player was let in, was disconnected or left. Nothing is shown to them anymore. */
  public synchronized boolean isDone() {
    return outcome != null;
  }

  // ==========================================
  // Screens
  // ==========================================

  /** A window with text, pictures, inputs and buttons. Show it with {@link JoinForm#open}. */
  public JoinForm form(String title) {
    return made(Form.of(title));
  }

  public JoinForm form(Component title) {
    return made(Form.of(title));
  }

  private JoinForm made(Form form) {
    JoinForm made = new JoinForm(this, form);
    synchronized (this) {
      this.made = made;
      windowWhenMade = window;
    }
    return made;
  }

  /**
   * Show any kind of dialog. Use {@link #button} or {@link #action} for its buttons.
   *
   * <pre>{@code
   * visitor.show(dialogs.confirmation("Rules", "No cheating, no griefing.")
   *     .onYes(visitor.button("I agree", visitor::allow))
   *     .onNo(visitor.button("Leave", () -> visitor.kick("See you!"))));
   * }</pre>
   */
  public void show(BaseDialogBuilder<?> dialog) {
    display(new BuiltScreen(dialog), null);
  }

  /**
   * Show a finished dialog as it is. Make sure that it does not close without telling the server,
   * or the player looks at an empty screen until the time is over.
   */
  public void show(Dialog dialog) {
    display(
        new Screen() {
          @Override
          public Dialog render(Component notice, IntFunction<Key> key) {
            return dialog;
          }

          @Override
          public void clicked(int button, DialogResponseView view) {
            run(button, new Answers(Map.of(), view, answers::put));
          }
        },
        null);
  }

  /** A button for {@link #show}. Text after the first line is shown when the mouse is over it. */
  public ActionButton button(String text, Runnable click) {
    return button(text, (Answers filled) -> click.run());
  }

  /** A button for {@link #show} that also gets what the player filled in. */
  public ActionButton button(String text, Consumer<Answers> click) {
    String[] lines = (text != null ? text : "").split("\n", 2);
    Component tooltip = lines.length > 1 ? TextUtil.parse(lines[1]) : null;
    return DialogButtons.of(TextUtil.parse(lines[0]), tooltip, 150, action(click));
  }

  /** What a button of {@link #show} does, for builders and buttons that take an action. */
  public DialogAction action(Runnable click) {
    return action((Answers filled) -> click.run());
  }

  public DialogAction action(Consumer<Answers> click) {
    if (click == null) {
      throw new IllegalArgumentException("The button needs something to run");
    }
    int id = lastHandler.incrementAndGet();
    handlers.put(id, click);
    return DialogAction.customClick(JoinDialogs.key(ANY_WINDOW, id), null);
  }

  // ==========================================
  // Answers
  // ==========================================

  /** Everything the player filled in on the screens of this script so far. */
  public Answers answers() {
    return new Answers(Map.copyOf(answers));
  }

  /**
   * Keep something with the answers, to read it with {@code dialogs.joinAnswers(player)}.
   *
   * @param value a text, number or true/false
   */
  public JoiningPlayer remember(String key, Object value) {
    if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
      throw new IllegalArgumentException("Only text, numbers and true/false can be kept: " + key);
    }
    answers.put(key, value);
    return this;
  }

  /** Drop an answer, such as a password, so that nothing can read it later. */
  public JoiningPlayer forget(String key) {
    answers.remove(key);
    return this;
  }

  /**
   * Run something with the real player as soon as they have joined, on their own thread. It does
   * not run if they never join or the script unloads before that.
   */
  public synchronized JoiningPlayer onJoin(Consumer<Player> action) {
    onJoin.add(action);
    return this;
  }

  // ==========================================
  // For the forms
  // ==========================================

  /** Show a window, unless the player was let in or disconnected already. */
  void display(Screen next, Component notice) {
    int number;
    synchronized (this) {
      if (outcome != null) {
        return;
      }
      number = ++window;
    }
    // Not inside, as it may run code of the script
    Dialog dialog = next.render(notice, button -> JoinDialogs.key(number, button));
    ClientReadable.check(dialog);
    synchronized (this) {
      if (outcome == null && window == number) {
        screen = next;
        clickable = true;
        connection.getAudience().showDialog(dialog);
      }
    }
  }

  void keep(Map<String, Object> filled) {
    answers.putAll(filled);
  }

  void retry(String message) {
    retry = message;
  }

  void leave() {
    end(Outcome.KICKED, Component.translatable("multiplayer.disconnect.generic"));
  }

  private void run(int button, Answers filled) {
    Consumer<Answers> handler = handlers.get(button);
    if (handler != null) {
      handler.accept(filled);
      retry = filled.retryMessage();
    }
  }

  // ==========================================
  // For JoinDialogs
  // ==========================================

  /**
   * Ask the player and wait until it is decided.
   *
   * @return whether they may join
   */
  boolean ask() {
    try {
      if (asked.skips(this)) {
        allow();
      } else {
        asked.handler.accept(this);
        openForgotten();
      }
      if (!hasWindow()) {
        allow(); // nothing to ask
      }
    } catch (Throwable t) {
      // Not let in, as this may have been the check of a password
      messages.failed(asked, "beforeJoin", t);
      end(Outcome.KICKED, messages.error());
    }
    try {
      while (!isDone()) {
        Click click = clicks.poll(1, TimeUnit.SECONDS);
        if (!connection.isConnected()) {
          end(Outcome.KICKED, null);
        } else if (click != null && click != WAKE_UP) {
          handle(click);
        }
      }
    } catch (InterruptedException e) {
      end(Outcome.KICKED, messages.error());
      Thread.currentThread().interrupt();
    }
    synchronized (this) {
      return outcome == Outcome.ALLOWED;
    }
  }

  private void handle(Click click) {
    made = null;
    retry = null;
    try {
      click.screen().clicked(click.button(), click.view());
      openForgotten();
    } catch (Throwable t) {
      messages.failed(asked, "a button before joining", t);
      if (isWaitingForNothing()) {
        showAgain(click.screen(), messages.tryAgain());
      }
      return;
    }
    if (isWaitingForNothing()) {
      showAgain(click.screen(), retry != null && !retry.isEmpty() ? TextUtil.parse(retry) : null);
    }
  }

  /** The player must never be left with a button that does nothing. */
  private void showAgain(Screen screen, Component notice) {
    try {
      display(screen, notice);
    } catch (Throwable t) {
      messages.failed(asked, "a screen before joining", t);
      end(Outcome.KICKED, messages.error());
    }
  }

  /** A form that was made but not opened, which is easy to forget. */
  private void openForgotten() {
    JoinForm forgotten = made;
    made = null;
    if (forgotten != null && sameWindow(windowWhenMade)) {
      forgotten.open();
    }
  }

  private synchronized boolean hasWindow() {
    return outcome != null || window > 0;
  }

  /** Whether the player still sees the window they clicked on, which takes no second click. */
  private synchronized boolean isWaitingForNothing() {
    return outcome == null && !clickable && clicks.isEmpty();
  }

  private synchronized boolean sameWindow(int number) {
    return outcome == null && window == number;
  }

  /** The server got a click. Only the first one on each window counts. */
  synchronized void clicked(int number, int button, DialogResponseView view) {
    if (outcome == null && clickable && (number == window || number == ANY_WINDOW)) {
      clickable = false;
      clicks.add(new Click(screen, button, view));
    }
  }

  private synchronized boolean end(Outcome with, Component why) {
    if (outcome != null) {
      return false;
    }
    outcome = with;
    reason = why;
    clicks.add(WAKE_UP);
    return true;
  }

  /** Disconnect the player now, even if a handler of the script is still busy. */
  void stop(Component message) {
    if (end(Outcome.KICKED, message)) {
      connection.disconnect(message);
    }
  }

  void stopForReload() {
    stop(messages.reload());
  }

  /** Why the player is disconnected, or null if they left themselves. */
  synchronized Component reason() {
    return reason;
  }

  synchronized boolean sawWindow() {
    return window > 0;
  }

  BeforeJoin asked() {
    return asked;
  }

  Map<String, Object> values() {
    return Map.copyOf(answers);
  }

  synchronized List<Consumer<Player>> joinActions() {
    return List.copyOf(onJoin);
  }

  /** A dialog of one of the builders. */
  private final class BuiltScreen implements Screen {

    private final BaseDialogBuilder<?> builder;

    BuiltScreen(BaseDialogBuilder<?> builder) {
      this.builder = builder;
    }

    @Override
    public Dialog render(Component notice, IntFunction<Key> key) {
      return builder.buildBeforeJoin(notice, action -> inWindow(action, key));
    }

    /** Tie a button to this window, so that a late second click does nothing. */
    private DialogAction inWindow(DialogAction action, IntFunction<Key> key) {
      if (action instanceof DialogAction.CustomClickAction click) {
        int[] parts = JoinDialogs.parse(click.id());
        if (parts != null && handlers.containsKey(parts[1])) {
          return DialogAction.customClick(key.apply(parts[1]), null);
        }
      }
      return null;
    }

    @Override
    public void clicked(int button, DialogResponseView view) {
      Map<String, Object> filled = new java.util.HashMap<>();
      for (DialogInput input : builder.inputs) {
        filled.put(input.key(), DialogInputs.read(input, view));
      }
      keep(filled);
      // Buttons of a dialog inside a list have inputs of their own
      run(button, new Answers(filled, view, answers::put));
    }
  }
}
