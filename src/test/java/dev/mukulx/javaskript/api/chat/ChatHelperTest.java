package dev.mukulx.javaskript.api.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class ChatHelperTest {

  @TempDir Path temp;
  private final Queue<Runnable> callbacks = new ArrayDeque<>();
  private final Queue<Runnable> timeouts = new ArrayDeque<>();
  private JavaSkriptPlugin plugin;
  private Player player;
  private ChatHelper chat;
  private MockedStatic<Bukkit> bukkit;
  private MockedStatic<ServerUtil> scheduler;

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create(temp.toFile());
    player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    when(player.isOnline()).thenReturn(true);
    bukkit = mockStatic(Bukkit.class);
    bukkit.when(Bukkit::getPluginManager).thenReturn(mock(PluginManager.class));
    scheduler = mockStatic(ServerUtil.class);
    scheduler
        .when(() -> ServerUtil.runForPlayer(eq(plugin), eq(player), any(Runnable.class)))
        .thenAnswer(
            invocation -> {
              callbacks.add(invocation.getArgument(2));
              return null;
            });
    scheduler
        .when(() -> ServerUtil.runLaterSync(eq(plugin), any(Runnable.class), anyLong()))
        .thenAnswer(
            invocation -> {
              timeouts.add(invocation.getArgument(1));
              return null;
            });
    scheduler
        .when(() -> ServerUtil.runNowForPlayer(eq(plugin), eq(player), any(Runnable.class)))
        .thenAnswer(
            invocation -> {
              invocation.<Runnable>getArgument(2).run();
              return null;
            });
    chat = new ChatHelper(plugin, "Example.java");
  }

  @AfterEach
  void tearDown() {
    chat.cleanup();
    scheduler.close();
    bukkit.close();
  }

  @Test
  void rapidInvalidAndValidIntegersAreAllPrivate() {
    List<Integer> answers = new ArrayList<>();
    chat.promptInteger(player, "Choose a number", 1, 10, (p, value) -> answers.add(value));

    message("wrong", true);
    message("99", true);
    message("7", true);
    assertTrue(answers.isEmpty());

    drainCallbacks();
    assertEquals(List.of(7), answers);
    message("public chat", false);
  }

  @Test
  void nonfiniteDecimalsAndOtherInvalidAnswersRemainPrivate() {
    List<Double> answers = new ArrayList<>();
    chat.promptDouble(player, "Choose a number", 1, 10, (p, value) -> answers.add(value));

    message("NaN", true);
    message("Infinity", true);
    message("not a decimal", true);
    message("3.5", true);

    drainCallbacks();
    assertEquals(List.of(3.5), answers);
    message("public chat", false);
  }

  @Test
  void genericPromptIsInstalledBeforeSendingTheQuestionAndCapturesOneAnswer() {
    List<String> answers = new ArrayList<>();
    doAnswer(
            invocation -> {
              message("immediate answer", true);
              return null;
            })
        .when(player)
        .sendMessage(any(Component.class));

    chat.prompt(player, "Question", (p, value) -> answers.add(value));
    message("public chat", false);
    assertTrue(answers.isEmpty());

    drainCallbacks();
    assertEquals(List.of("immediate answer"), answers);
  }

  @Test
  void invalidAnswerRenewsTimeoutAndOldTimeoutCannotExpireReplacement() {
    List<Integer> answers = new ArrayList<>();
    chat.promptInteger(player, "Choose a number", 1, 10, (p, value) -> answers.add(value));
    message("99", true);
    drainCallbacks();
    // The first prompt's timeout must not remove its retry.
    timeouts.remove().run();
    message("5", true);
    drainCallbacks();
    assertEquals(List.of(5), answers);

    AtomicInteger cancelled = new AtomicInteger();
    chat.prompt(
        player,
        "Old prompt",
        Duration.ofSeconds(1),
        (p, text) -> {},
        p -> cancelled.incrementAndGet());
    chat.prompt(
        player,
        "New prompt",
        Duration.ofSeconds(1),
        (p, text) -> {},
        p -> cancelled.incrementAndGet());
    timeouts.remove().run(); // completed integer prompt
    timeouts.remove().run(); // replaced old prompt
    assertEquals(0, cancelled.get());
    message("CANCEL", true);
    drainCallbacks();
    assertEquals(1, cancelled.get());

    chat.prompt(
        player,
        "Expire me",
        Duration.ofSeconds(1),
        (p, text) -> {},
        p -> cancelled.incrementAndGet());
    timeouts.remove().run(); // cancelled replacement
    timeouts.remove().run(); // active prompt expires
    assertEquals(2, cancelled.get());
    message("public chat", false);
  }

  @Test
  void unloadedPromptDropsPendingCallbacksAndCannotBeReopened() {
    AtomicInteger answers = new AtomicInteger();
    chat.prompt(player, "Question", (p, text) -> answers.incrementAndGet());
    message("answer", true);
    chat.cleanup();
    drainCallbacks();
    assertEquals(0, answers.get());

    chat.prompt(player, "Closed prompt", (p, text) -> answers.incrementAndGet());
    message("public chat", false);
  }

  @Test
  void callbackNumberFormatExceptionDoesNotReopenThePrompt() {
    chat.promptInteger(
        player,
        "Choose a number",
        1,
        10,
        (p, value) -> {
          throw new NumberFormatException("script callback failed");
        });
    message("3", true);
    drainCallbacks();
    message("public chat", false);
  }

  @Test
  void closedHelperCannotRegisterClickableActions() {
    AtomicInteger calls = new AtomicInteger();
    chat.cleanup();
    String token = chat.registerAction(p -> calls.incrementAndGet(), true);
    assertFalse(ChatHelper.executeGlobalAction(player, token));
    assertEquals(0, calls.get());
  }

  private void message(String text, boolean hidden) {
    AsyncChatEvent event = mock(AsyncChatEvent.class);
    when(event.getPlayer()).thenReturn(player);
    when(event.message()).thenReturn(Component.text(text));
    chat.onAsyncChat(event);
    verify(event, hidden ? times(1) : never()).setCancelled(true);
  }

  private void drainCallbacks() {
    while (!callbacks.isEmpty()) {
      callbacks.remove().run();
    }
  }
}
