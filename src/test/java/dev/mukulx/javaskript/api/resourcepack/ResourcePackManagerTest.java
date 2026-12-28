package dev.mukulx.javaskript.api.resourcepack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.invocation.InvocationOnMock;

class ResourcePackManagerTest {

  private static ResourcePack pack(String id, String hash) {
    return new ResourcePack(
        id, "ns", hash, null, null, 0, null, null, null, false, Set.of(), List.of());
  }

  @Test
  void packsAboveAChangedOneAreSentAgain() {
    ResourcePack low = pack("low", "1");
    ResourcePack middle = pack("middle", "1");
    ResourcePack high = pack("high", "1");
    ResourcePack changed = pack("middle", "2");

    assertEquals(
        List.of(middle, high),
        ResourcePackManager.toSend(List.of(low, high), List.of(low, middle, high)));
    assertEquals(
        List.of(changed, high),
        ResourcePackManager.toSend(List.of(low, middle, high), List.of(low, changed, high)));
    assertEquals(List.of(), ResourcePackManager.toSend(List.of(low, high), List.of(low, high)));
  }

  @Test
  void aRemovedPackDoesNotResendTheOthers() {
    ResourcePack low = pack("low", "1");
    ResourcePack middle = pack("middle", "1");
    ResourcePack high = pack("high", "1");
    List<ResourcePack> old = List.of(low, middle, high);
    List<ResourcePack> next = List.of(low, high);

    assertEquals(List.of(middle.getUniqueId()), ResourcePackManager.removed(old, next));
    assertEquals(List.of(), ResourcePackManager.toSend(old, next));
  }

  @Test
  void playersGetOneMergedPackAndEachScriptHearsOnlyAboutItsOwn(@TempDir Path temp) {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    JavaSkriptPlugin plugin = TestPlugin.create(temp.toFile());
    plugin.getConfig().set("modules.resource-packs.public-address", "http://localhost");
    plugin.getConfig().set("modules.resource-packs.port", 28163);
    List<Runnable> later = new ArrayList<>();
    List<String> sent = new ArrayList<>();
    doAnswer(
            call -> {
              ResourcePackRequest request = call.getArgument(0);
              request.packs().forEach(p -> sent.add(p.asResourcePackInfo().id() + ""));
              return null;
            })
        .when(player)
        .sendResourcePacks(any(ResourcePackRequest.class));

    try (var bukkit = mockStatic(Bukkit.class);
        var util = mockStatic(ServerUtil.class)) {
      bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
      util.when(() -> ServerUtil.runLaterSync(any(), any(), anyLong()))
          .thenAnswer(call -> later.add(call.getArgument(1)));
      util.when(() -> ServerUtil.runAsync(any(), any())).thenAnswer(ResourcePackManagerTest::run);
      util.when(() -> ServerUtil.runForPlayer(any(), any(), any()))
          .thenAnswer(
              call -> {
                call.getArgument(2, Runnable.class).run();
                return null;
              });
      ResourcePackManager manager = new ResourcePackManager(plugin);
      List<String> heard = new ArrayList<>();
      try {
        ResourcePack above =
            manager.builder("big", "x").separate().priority(1).file("big", "1").register();
        ResourcePack a =
            manager.builder("a", "x").file("a", "1").onLoaded(p -> heard.add("a")).register();
        manager.builder("b", "x").file("b", "1").onLoaded(p -> heard.add("b")).register();
        sent.clear();
        runAll(later);

        String merged = manager.merge().pack().getUniqueId().toString();
        // Merged once for both, and the higher pack again so that it stays on top
        assertEquals(List.of(merged, above.getUniqueId().toString()), sent);
        assertFalse(manager.isLoaded(player, a));

        PlayerResourcePackStatusEvent loaded =
            new PlayerResourcePackStatusEvent(
                player, UUID.fromString(merged), Status.SUCCESSFULLY_LOADED);
        manager.onStatus(loaded);
        assertTrue(manager.isLoaded(player, a));
        assertEquals(List.of("a", "b"), heard.stream().sorted().toList());

        heard.clear();
        ResourcePack b2 =
            manager.builder("b", "x").file("b", "2").onLoaded(p -> heard.add("b2")).register();
        runAll(later);
        UUID updated = manager.merge().pack().getUniqueId();
        assertFalse(updated.equals(UUID.fromString(merged)));
        assertFalse(manager.isLoaded(player, b2));
        manager.onStatus(loaded); // a late result of the previous download
        assertFalse(manager.isLoaded(player, b2));
        assertTrue(heard.isEmpty());
        manager.onStatus(
            new PlayerResourcePackStatusEvent(player, updated, Status.SUCCESSFULLY_LOADED));
        assertTrue(manager.isLoaded(player, b2));
        assertEquals(List.of("b2"), heard);

        manager.unregister("a:x");
        manager.unregister("b:x");
        runAll(later);
        verify(player).removeResourcePacks(List.of(updated));
      } finally {
        manager.shutdown();
      }
    }
  }

  @Test
  void lateStatusDoesNotMarkAReplacementPackLoaded(@TempDir Path temp) {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    JavaSkriptPlugin plugin = TestPlugin.create(temp.toFile());
    try (var bukkit = mockStatic(Bukkit.class);
        var util = mockStatic(ServerUtil.class)) {
      bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
      util.when(() -> ServerUtil.runForPlayer(any(), any(), any()))
          .thenAnswer(
              call -> {
                call.getArgument(2, Runnable.class).run();
                return null;
              });
      ResourcePackManager manager = new ResourcePackManager(plugin);
      try {
        ResourcePack old =
            manager.registerExternal(
                "owner", "pack", "https://example.invalid/old.zip", "a".repeat(40), 0, false);
        manager.onStatus(
            new PlayerResourcePackStatusEvent(
                player, old.getUniqueId(), Status.SUCCESSFULLY_LOADED));
        assertTrue(manager.isLoaded(player, old));

        ResourcePack updated =
            manager.registerExternal(
                "owner", "pack", "https://example.invalid/new.zip", "b".repeat(40), 0, false);
        assertFalse(updated.getUniqueId().equals(old.getUniqueId()));
        assertFalse(manager.isLoaded(player, updated));
        manager.onStatus(
            new PlayerResourcePackStatusEvent(
                player, old.getUniqueId(), Status.SUCCESSFULLY_LOADED));
        assertFalse(manager.isLoaded(player, updated));
        manager.onStatus(
            new PlayerResourcePackStatusEvent(
                player, updated.getUniqueId(), Status.SUCCESSFULLY_LOADED));
        assertTrue(manager.isLoaded(player, updated));
        manager.unregister(updated.getId());
        assertFalse(manager.isLoaded(player, updated));
      } finally {
        manager.shutdown();
      }
    }
  }

  private static Object run(InvocationOnMock call) {
    call.getArgument(1, Runnable.class).run();
    return null;
  }

  private static void runAll(List<Runnable> later) {
    List<Runnable> now = List.copyOf(later);
    later.clear();
    now.forEach(Runnable::run);
  }
}
