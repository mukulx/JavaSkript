package dev.mukulx.javaskript.api.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import com.destroystokyo.paper.profile.PlayerProfile;
import dev.mukulx.javaskript.TestPlugin;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.input.BooleanDialogInput;
import io.papermc.paper.registry.data.dialog.input.NumberRangeDialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** What is decided before joining. What players see needs a server, see benchmarks/bot. */
@Timeout(20)
class JoinDialogsTest {

  private final AtomicBoolean loading = new AtomicBoolean();
  private final JoinDialogs dialogs =
      new JoinDialogs(TestPlugin.create(new File("build")), loading::get);
  private final UUID id = UUID.randomUUID();
  private volatile Component kicked;

  @AfterEach
  void clear() {
    JoinDialogs.closeAll();
  }

  private PlayerConfigurationConnection connection() {
    PlayerConfigurationConnection connection = mock(PlayerConfigurationConnection.class);
    PlayerProfile profile = mock(PlayerProfile.class);
    AtomicBoolean open = new AtomicBoolean(true);
    when(profile.getId()).thenReturn(id);
    when(profile.getName()).thenReturn("Alex");
    when(connection.getProfile()).thenReturn(profile);
    when(connection.getAudience()).thenReturn(mock(Audience.class));
    when(connection.isConnected()).thenAnswer(call -> open.get());
    doAnswer(
            call -> {
              kicked = call.getArgument(0);
              open.set(false);
              return null;
            })
        .when(connection)
        .disconnect(any(Component.class));
    return connection;
  }

  private String reason() {
    return kicked != null ? PlainTextComponentSerializer.plainText().serialize(kicked) : null;
  }

  private Player player() {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(id);
    return player;
  }

  private void join(Player player) {
    dialogs.onJoin(new PlayerJoinEvent(player, Component.empty()));
  }

  @Test
  void scriptsAreAskedInOrderUntilOneSaysNo() {
    List<String> asked = new ArrayList<>();
    JoinDialogs.add("late", p -> asked.add("late")).order(5);
    JoinDialogs.add("first", p -> asked.add("first"));
    JoinDialogs.add(
            "no",
            p -> {
              asked.add("no");
              p.kick("<red>Not today");
            })
        .order(2);
    dialogs.visit(connection());
    assertEquals(List.of("first", "no"), asked);
    assertEquals("Not today", reason());
  }

  @Test
  void skippedPlayersAreNotAsked() {
    JoinDialogs.add("script", p -> p.kick("asked"))
        .skipIf(p -> false)
        .skipIf(p -> p.name().equals("Alex"));
    dialogs.visit(connection());
    assertNull(reason());
  }

  @Test
  void anErrorNeverLetsAnyoneIn() {
    JoinDialogs.add(
        "script",
        p -> {
          throw new IllegalStateException("test");
        });
    dialogs.visit(connection());
    assertTrue(reason().contains("Something went wrong"));
  }

  @Test
  void onlyTheFirstDecisionCounts() {
    JoinDialogs.add(
        "script",
        p -> {
          p.kick("first");
          p.allow();
          assertTrue(p.isDone());
        });
    dialogs.visit(connection());
    assertEquals("first", reason());
  }

  @Test
  void aHangingScriptDoesNotStopTheTimeout() throws Exception {
    CountDownLatch hang = new CountDownLatch(1);
    CountDownLatch gone = new CountDownLatch(1);
    PlayerConfigurationConnection connection = connection();
    doAnswer(
            call -> {
              kicked = call.getArgument(0);
              when(connection.isConnected()).thenReturn(false);
              gone.countDown();
              return null;
            })
        .when(connection)
        .disconnect(any(Component.class));
    JoinDialogs.add(
            "script",
            p -> {
              try {
                hang.await();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              p.allow();
            })
        .timeout(1, "Too slow");
    CompletableFuture<Void> visit = CompletableFuture.runAsync(() -> dialogs.visit(connection));
    assertTrue(gone.await(5, TimeUnit.SECONDS));
    assertEquals("Too slow", reason());
    hang.countDown();
    visit.get(5, TimeUnit.SECONDS);
    assertFalse(JoinDialogs.answers("script", player()).has("x"));
  }

  @Test
  void unloadingAsksWaitingPlayersToJoinAgain() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch unloaded = new CountDownLatch(1);
    JoinDialogs.add(
        "script",
        p -> {
          asked.countDown();
          try {
            unloaded.await();
          } catch (InterruptedException e) {
            throw new IllegalStateException(e);
          }
        });
    PlayerConfigurationConnection connection = connection();
    CompletableFuture<Void> visit = CompletableFuture.runAsync(() -> dialogs.visit(connection));
    assertTrue(asked.await(5, TimeUnit.SECONDS));
    JoinDialogs.removeAllOf("other");
    assertNull(reason());
    JoinDialogs.removeAllOf("script");
    unloaded.countDown();
    visit.get(5, TimeUnit.SECONDS);
    assertTrue(reason().contains("Please join again"));
  }

  @Test
  void nobodyPassesWhileScriptsAreLoading() throws Exception {
    loading.set(true);
    PlayerConfigurationConnection connection = connection();
    CompletableFuture<Void> visit = CompletableFuture.runAsync(() -> dialogs.visit(connection));
    Thread.sleep(200);
    assertFalse(visit.isDone());
    JoinDialogs.add("script", p -> p.kick("asked"));
    loading.set(false);
    visit.get(5, TimeUnit.SECONDS);
    assertEquals("asked", reason());
  }

  @Test
  void answersStayUntilThePlayerLeavesAndBelongToTheirScript() {
    List<String> joined = new ArrayList<>();
    JoinDialogs.add(
        "script",
        p ->
            p.remember("team", "Red")
                .remember("password", "secret")
                .forget("password")
                .onJoin(player -> joined.add("onJoin")));
    PlayerConfigurationConnection connection = connection();
    dialogs.visit(connection);
    Player player = player();
    join(player);
    join(player); // only once
    assertEquals(List.of("onJoin"), joined);
    Answers answers = JoinDialogs.answers("script", player);
    assertEquals("Red", answers.text("team"));
    assertFalse(answers.has("password"));
    assertFalse(JoinDialogs.answers("other", player).has("team"));
    dialogs.onQuit(
        new PlayerQuitEvent(player, Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
    assertFalse(JoinDialogs.answers("script", player).has("team"));
    verify(connection, never()).disconnect(any(Component.class));
  }

  @Test
  void answersOfSomeoneWhoNeverArrivedAreForgotten() {
    JoinDialogs.add("script", p -> p.remember("a", 1));
    PlayerConfigurationConnection connection = connection();
    dialogs.visit(connection);
    PlayerConnectionCloseEvent close = mock(PlayerConnectionCloseEvent.class);
    when(close.getPlayerUniqueId()).thenReturn(id);
    dialogs.onClose(close); // an older connection of the same player
    assertTrue(JoinDialogs.answers("script", player()).has("a"));
    when(connection.isConnected()).thenReturn(false);
    dialogs.onClose(close);
    assertFalse(JoinDialogs.answers("script", player()).has("a"));
  }

  @Test
  void onJoinDoesNotRunForAScriptThatIsGone() {
    List<String> joined = new ArrayList<>();
    JoinDialogs.add("script", p -> p.onJoin(player -> joined.add("ran")));
    dialogs.visit(connection());
    JoinDialogs.removeAllOf("script");
    join(player());
    assertEquals(List.of(), joined);
  }

  @Test
  void onlyValuesCanBeRemembered() {
    JoinDialogs.add("script", p -> p.remember("object", new Object()));
    dialogs.visit(connection());
    assertTrue(reason().contains("Something went wrong"));
  }

  @Test
  void keysOfOthersAreIgnored() {
    assertEquals(3, JoinDialogs.parse(JoinDialogs.key(3, 7))[0]);
    assertEquals(7, JoinDialogs.parse(JoinDialogs.key(3, 7))[1]);
    assertNull(JoinDialogs.parse(Key.key("javaskript", "form/3/7")));
    assertNull(JoinDialogs.parse(Key.key("javaskript", "join/3")));
    assertNull(JoinDialogs.parse(Key.key("javaskript", "join/a/b")));
    assertNull(JoinDialogs.parse(Key.key("other", "join/3/7")));
  }

  @Test
  void settingsAreChecked() {
    BeforeJoin asked = JoinDialogs.add("script", p -> {});
    assertThrows(IllegalArgumentException.class, () -> asked.timeout(0));
    assertThrows(IllegalArgumentException.class, () -> JoinDialogs.add("script", null));
  }

  // ==========================================
  // Inputs of the builders
  // ==========================================

  private final DialogResponseView sent = mock(DialogResponseView.class);

  @Test
  void builderInputsAreCheckedOnTheServer() {
    TextDialogInput text = mock(TextDialogInput.class);
    when(text.key()).thenReturn("text");
    when(text.initial()).thenReturn("start");
    when(text.maxLength()).thenReturn(3);
    assertEquals("start", DialogInputs.read(text, sent));
    when(sent.getText("text")).thenReturn("abcdef");
    assertEquals("abc", DialogInputs.read(text, sent));

    BooleanDialogInput toggle = mock(BooleanDialogInput.class);
    when(toggle.key()).thenReturn("toggle");
    when(toggle.initial()).thenReturn(true);
    when(sent.getBoolean("toggle")).thenReturn(null, false);
    assertEquals(true, DialogInputs.read(toggle, sent));
    assertEquals(false, DialogInputs.read(toggle, sent));

    NumberRangeDialogInput range = mock(NumberRangeDialogInput.class);
    when(range.key()).thenReturn("range");
    when(range.start()).thenReturn(1f);
    when(range.end()).thenReturn(5f);
    when(range.initial()).thenReturn(null);
    when(sent.getFloat("range")).thenReturn(null, 0.1f, 2.3f, Float.NaN);
    assertEquals(3.0, DialogInputs.read(range, sent));
    assertEquals(1.0, DialogInputs.read(range, sent));
    assertEquals(2.3, DialogInputs.read(range, sent));
    assertEquals(3.0, DialogInputs.read(range, sent));

    SingleOptionDialogInput options = mock(SingleOptionDialogInput.class);
    SingleOptionDialogInput.OptionEntry red = mock(SingleOptionDialogInput.OptionEntry.class);
    SingleOptionDialogInput.OptionEntry blue = mock(SingleOptionDialogInput.OptionEntry.class);
    when(red.id()).thenReturn("red");
    when(blue.id()).thenReturn("blue");
    when(blue.initial()).thenReturn(true);
    when(options.key()).thenReturn("option");
    when(options.entries()).thenReturn(List.of(red, blue));
    when(sent.getText("option")).thenReturn("red", "hacked");
    assertEquals("red", DialogInputs.read(options, sent));
    assertEquals("blue", DialogInputs.read(options, sent));
  }

  @Test
  void answersOfAnUnknownDialogAreReadWhenAskedFor() {
    Map<String, Object> kept = new java.util.HashMap<>();
    Answers answers = new Answers(Map.of(), sent, kept::put);
    when(sent.getText("word")).thenReturn("hi");
    when(sent.getFloat(any())).thenReturn(null);
    when(sent.getFloat("size")).thenReturn(2f);
    when(sent.getFloat("on")).thenReturn(1f);
    assertEquals("hi", answers.text("word"));
    assertEquals(2, answers.whole("size"));
    assertTrue(answers.bool("on"));
    assertEquals(1, answers.whole("on"));
    assertFalse(answers.has("other"));
    assertThrows(IllegalArgumentException.class, () -> answers.text("other"));
    assertEquals(Map.of("word", "hi", "size", 2f, "on", true), kept);
  }
}
