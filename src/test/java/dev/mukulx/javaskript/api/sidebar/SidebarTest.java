package dev.mukulx.javaskript.api.sidebar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class SidebarTest {

  /** Writes down what a client is told. */
  private static final class Log implements SidebarManager.Screen {
    final List<String> sent = new ArrayList<>();

    private static String text(Component text) {
      return PlainTextComponentSerializer.plainText().serialize(text);
    }

    @Override
    public void open(Player player, Component title) {
      sent.add("open " + text(title));
    }

    @Override
    public void title(Player player, Component title) {
      sent.add("title " + text(title));
    }

    @Override
    public void line(Player player, int index, Component text) {
      sent.add(index + " " + text(text));
    }

    @Override
    public void removeLine(Player player, int index) {
      sent.add("remove " + index);
    }

    @Override
    public void close(Player player) {
      sent.add("close");
    }

    List<String> take() {
      List<String> copy = List.copyOf(sent);
      sent.clear();
      return copy;
    }
  }

  @TempDir Path temp;
  private final Log log = new Log();
  private MockedStatic<ServerUtil> server;
  private MockedStatic<Bukkit> bukkit;
  private SidebarManager manager;
  private SidebarHelper sidebars;
  private Player player;

  @BeforeEach
  void setUp() {
    server = mockStatic(ServerUtil.class);
    server
        .when(() -> ServerUtil.runForPlayer(any(), any(), any()))
        .thenAnswer(
            call -> {
              call.getArgument(2, Runnable.class).run();
              return null;
            });
    bukkit = mockStatic(Bukkit.class);
    bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of());
    manager = new SidebarManager(TestPlugin.create(temp.toFile()), log);
    sidebars = new SidebarHelper(manager, "Test");
    player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(new UUID(0, 1));
    when(player.isOnline()).thenReturn(true);
  }

  @AfterEach
  void tearDown() {
    server.close();
    bukkit.close();
  }

  private Sidebar create(Supplier<List<String>> lines) {
    return sidebars.create("T", viewer -> lines.get());
  }

  @Test
  void onlyChangesAreSent() {
    List<String> lines = new ArrayList<>(List.of("a", "b", "c"));
    Sidebar sidebar = create(() -> lines).show(player);
    assertEquals(List.of("open T", "0 a", "1 b", "2 c"), log.take());

    sidebar.update();
    assertEquals(List.of(), log.take());

    lines.set(1, "x");
    lines.remove(2);
    sidebar.title("U").update();
    assertEquals(List.of("title U", "1 x", "remove 2"), log.take());
  }

  @Test
  void theOneBeforeReturnsWhenTheLastIsHidden() {
    create(() -> List.of("main")).show(player);
    Sidebar arena = sidebars.create("Arena").lines("game", "time").show(player);
    log.take();

    arena.hide(player);
    assertEquals(List.of("title T", "0 main", "remove 1"), log.take());

    sidebars.removeAll();
    assertEquals(List.of("close"), log.take());
  }

  @Test
  void showAllIncludesPlayersWhoJoinLaterButNotThoseWhoHidIt() {
    Sidebar sidebar = create(() -> List.of("a")).showAll();
    PlayerJoinEvent join = new PlayerJoinEvent(player, Component.empty());
    manager.onJoin(join);
    assertEquals(List.of("open T", "0 a"), log.take());

    assertFalse(sidebar.toggle(player));
    manager.onQuit(
        new PlayerQuitEvent(player, Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
    manager.onJoin(join);
    assertEquals(List.of("close"), log.take());

    assertTrue(sidebar.toggle(player));
    assertEquals(List.of("open T", "0 a"), log.take());
  }

  @Test
  void anErrorKeepsTheOldTextAndItRecovers() {
    AtomicInteger divisor = new AtomicInteger(1);
    Sidebar sidebar = create(() -> List.of("" + 6 / divisor.get())).show(player);
    log.take();
    divisor.set(0);
    sidebar.update();
    assertEquals(List.of(), log.take());
    divisor.set(2);
    sidebar.update();
    assertEquals(List.of("0 3"), log.take());
  }

  @Test
  void neverMoreLinesThanTheClientShows() {
    create(() -> Collections.nCopies(40, "x")).show(player);
    assertEquals(1 + Sidebar.MAX_LINES, log.take().size());
  }
}
