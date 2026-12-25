package dev.mukulx.javaskript.api.mannequin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.api.MannequinHelper;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataContainer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class MannequinChunkTest {

  private final MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
  private final World world = mock(World.class);
  private final AtomicInteger clicks = new AtomicInteger();
  private JavaSkriptPlugin plugin;
  private MannequinHelper helper;
  private MannequinListener listener;

  @BeforeEach
  void setUp(@TempDir Path temp) {
    plugin = TestPlugin.create(temp.toFile());
    helper = new MannequinHelper(plugin, "Test.java");
    listener = new MannequinListener(plugin);
    UUID id = UUID.randomUUID();
    when(world.getUID()).thenReturn(id);
    when(world.isChunkLoaded(0, 0)).thenReturn(true);
    bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);

    RegionScheduler regions = mock(RegionScheduler.class);
    bukkit.when(Bukkit::getRegionScheduler).thenReturn(regions);
    when(regions.runDelayed(any(), any(Location.class), any(), anyLong()))
        .thenAnswer(
            call -> {
              call.<Consumer<ScheduledTask>>getArgument(2).accept(null);
              return null;
            });
    when(world.spawn(any(Location.class), eq(Mannequin.class), any(Consumer.class)))
        .thenAnswer(call -> entity(UUID.randomUUID(), false));
  }

  @AfterEach
  void tearDown() {
    MannequinListener.clearRegistry();
    bukkit.close();
  }

  private Mannequin entity(UUID id, boolean persistent) {
    Mannequin entity = mock(Mannequin.class);
    when(entity.getUniqueId()).thenReturn(id);
    when(entity.isValid()).thenReturn(true);
    when(entity.getHealth()).thenReturn(20.0);
    when(entity.isPersistent()).thenReturn(persistent);
    when(entity.getLocation()).thenAnswer(call -> new Location(world, 1, 64, 1));
    when(entity.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
    return entity;
  }

  private void leave(Mannequin entity) {
    listener.onEntityLeave(new EntityRemoveFromWorldEvent(entity, world));
    when(entity.isValid()).thenReturn(false);
  }

  private void loadChunk() {
    Chunk chunk = mock(Chunk.class);
    when(chunk.getWorld()).thenReturn(world);
    listener.onChunkLoad(new ChunkLoadEvent(chunk, false));
  }

  private void click(Mannequin entity) {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    listener.onPlayerInteract(new PlayerInteractEntityEvent(player, entity, EquipmentSlot.HAND));
  }

  private CustomMannequin spawn() {
    return helper
        .create(new Location(world, 1, 64, 1, 90, 0))
        .onClick((p, m) -> clicks.incrementAndGet())
        .spawn();
  }

  @Test
  void comesBackWithItsChunkAndStaysClickable() {
    CustomMannequin npc = spawn();
    Mannequin first = npc.getEntity();

    leave(first);
    assertFalse(npc.isSpawned());

    loadChunk();
    assertTrue(npc.isSpawned());
    assertNotSame(first, npc.getEntity());
    click(npc.getEntity());
    assertEquals(1, clicks.get());
  }

  @Test
  void aRemovedMannequinDoesNotComeBack() {
    CustomMannequin npc = spawn();
    leave(npc.getEntity());
    npc.remove();

    loadChunk();
    assertFalse(npc.isSpawned());
    verify(world, times(1)).spawn(any(Location.class), eq(Mannequin.class), any(Consumer.class));
  }

  @Test
  void aDeadMannequinDoesNotComeBack() {
    CustomMannequin npc = spawn();
    Mannequin entity = npc.getEntity();
    listener.onEntityRemove(new EntityRemoveEvent(entity, EntityRemoveEvent.Cause.DEATH));
    leave(entity);
    loadChunk();
    assertFalse(npc.isSpawned());

    CustomMannequin dying = spawn();
    when(dying.getEntity().getHealth()).thenReturn(0.0);
    leave(dying.getEntity());
    loadChunk();
    assertFalse(dying.isSpawned());
    assertTrue(helper.getAll().isEmpty());
  }

  @Test
  void aPersistentMannequinFollowsItsReloadedEntity() {
    Mannequin saved = entity(UUID.randomUUID(), true);
    CustomMannequin npc = helper.wrap(saved).onClick((p, m) -> clicks.incrementAndGet());
    leave(saved);

    Mannequin reloaded = entity(saved.getUniqueId(), true);
    listener.onEntityReturn(new EntityAddToWorldEvent(reloaded, world));

    assertSame(reloaded, npc.getEntity());
    click(reloaded);
    assertEquals(1, clicks.get());
  }

  @Test
  void wrappingDoesNotTakeOverAnotherMannequin() {
    CustomMannequin npc = spawn();
    helper.wrap(npc.getEntity());
    click(npc.getEntity());
    assertEquals(1, clicks.get());
  }

  @Test
  void looksFromEyeToEye() {
    CustomMannequin npc = spawn();
    when(npc.getEntity().getEyeHeight()).thenReturn(1.62);
    Player player = mock(Player.class);
    when(player.getEyeLocation()).thenReturn(new Location(world, 1, 65.62, 5));

    npc.lookAt(player);

    ArgumentCaptor<Float> pitch = ArgumentCaptor.forClass(Float.class);
    verify(npc.getEntity()).setRotation(anyFloat(), pitch.capture());
    assertEquals(0, pitch.getValue(), 0.01);
  }

  @Test
  void dataSetBeforeSpawningIsKept() {
    CustomMannequin npc = helper.create(new Location(world, 1, 64, 1)).pdc("Quest", "intro");
    assertEquals("intro", npc.getPdcString("quest"));
  }
}
