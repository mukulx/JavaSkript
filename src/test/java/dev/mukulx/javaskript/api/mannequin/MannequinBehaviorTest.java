package dev.mukulx.javaskript.api.mannequin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.api.MannequinHelper;
import dev.mukulx.javaskript.api.chat.ChatHelper;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MannequinBehaviorTest {

  private final World world = mock(World.class);
  private final List<Component> heard = new ArrayList<>();
  private final List<Consumer<ScheduledTask>> delayed = new ArrayList<>();
  private MannequinHelper helper;
  private CustomMannequin npc;
  private Player player;

  @BeforeEach
  void setUp(@TempDir Path temp) {
    JavaSkriptPlugin plugin = TestPlugin.create(temp.toFile());
    helper = new MannequinHelper(plugin, "Test.java");
    npc = helper.create(new Location(world, 0.5, 64, 0.5));
    player = player();
  }

  private Player player() {
    Player created = mock(Player.class);
    UUID id = UUID.randomUUID();
    when(created.getUniqueId()).thenReturn(id);
    when(created.getName()).thenReturn("Alex");
    when(created.getLocation()).thenReturn(new Location(world, 2, 64, 0));
    doAnswer(call -> heard.add(call.getArgument(0)))
        .when(created)
        .sendMessage(any(Component.class));
    EntityScheduler scheduler = mock(EntityScheduler.class);
    when(created.getScheduler()).thenReturn(scheduler);
    when(scheduler.runDelayed(any(), any(), any(), anyLong()))
        .thenAnswer(
            call -> {
              delayed.add(call.getArgument(1));
              return mock(ScheduledTask.class);
            });
    return created;
  }

  private List<String> spoken() {
    return heard.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList();
  }

  private String token(int line) {
    ClickEvent click = heard.get(line).clickEvent();
    assertNotNull(click);
    String command = ((ClickEvent.Payload.Text) click.payload()).value();
    return command.substring(command.indexOf(' ') + 1);
  }

  @Test
  void linesFollowEachOtherAndClickingSkipsAhead() {
    npc.name("Guide").talk("One", "Two", "Three");

    npc.handleClick(player);
    assertEquals(List.of("Guide: One"), spoken());
    delayed.getFirst().accept(null);
    npc.handleClick(player);

    assertEquals(List.of("Guide: One", "Guide: Two", "Guide: Three"), spoken());
    assertFalse(npc.isTalking());
  }

  @Test
  void answersWorkOnceAndOnlyForTheirPlayer() {
    AtomicInteger accepted = new AtomicInteger();
    npc.talk(Conversation.say("Quest?").answer("Yes", (p, m) -> accepted.incrementAndGet()));
    npc.handleClick(player);
    String yes = token(1);

    ChatHelper.executeGlobalAction(player(), yes);
    assertEquals(0, accepted.get());
    ChatHelper.executeGlobalAction(player, yes);
    ChatHelper.executeGlobalAction(player, yes);
    assertEquals(1, accepted.get());
  }

  @Test
  void anAnswerCanContinueTheConversation() {
    npc.talk(Conversation.say("Quest?").answer("What kind?", Conversation.say("Zombies.")));
    npc.handleClick(player);
    ChatHelper.executeGlobalAction(player, token(1));
    assertEquals("Zombies.", spoken().getLast());
    assertFalse(npc.isTalking());
  }

  @Test
  void aConversationEndsWhenThePlayerWalksAway() {
    npc.talk("One", "Two");
    npc.handleClick(player);
    when(player.getLocation()).thenReturn(new Location(world, 50, 64, 0));
    delayed.getFirst().accept(null);
    assertEquals(1, heard.size());
    assertFalse(npc.isTalking());
  }

  @Test
  void removingTheMannequinEndsItsConversations() {
    AtomicInteger accepted = new AtomicInteger();
    npc.talk(Conversation.say("Quest?").answer("Yes", (p, m) -> accepted.incrementAndGet()));
    npc.handleClick(player);
    npc.remove();
    ChatHelper.executeGlobalAction(player, token(1));
    assertEquals(0, accepted.get());
  }

  @Test
  void clickCooldownIsPerPlayer() {
    AtomicInteger clicks = new AtomicInteger();
    npc.clickCooldown(30).onClick((p, m) -> clicks.incrementAndGet());
    npc.handleClick(player);
    npc.handleClick(player);
    assertEquals(1, clicks.get());
    npc.handleClick(player());
    assertEquals(2, clicks.get());
  }

  @Test
  void clicksRunCommandsAsThePlayer() {
    npc.command("/shop open {player}");
    npc.handleClick(player);
    verify(player).performCommand("shop open Alex");
  }

  @Test
  void visibilityCanBeLimitedToSomePlayers() {
    Player other = player();
    MannequinVisibility visibility = new MannequinVisibility();
    visibility.hide(other.getUniqueId());
    assertTrue(visibility.canSee(player.getUniqueId()));
    assertFalse(visibility.canSee(other.getUniqueId()));

    visibility.hideByDefault(true);
    visibility.show(player.getUniqueId());
    assertTrue(visibility.canSee(player.getUniqueId()));
    assertFalse(visibility.canSee(other.getUniqueId()));
    visibility.hide(player.getUniqueId());
    assertFalse(visibility.canSee(player.getUniqueId()));
  }

  // ==========================================
  // Movement
  // ==========================================

  /** A flat floor whose surface is at y=64, with a column of blocks on top at x=3. */
  private void floorWithColumn(int columnHeight) {
    when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    when(world.getBlockAt(anyInt(), anyInt(), anyInt()))
        .thenAnswer(
            call -> {
              int y = call.getArgument(1);
              boolean solid = y < (call.<Integer>getArgument(0) == 3 ? 64 + columnHeight : 64);
              Block block = mock(Block.class);
              when(block.isPassable()).thenReturn(!solid);
              when(block.getBoundingBox()).thenReturn(new BoundingBox(0, y, 0, 1, y + 1, 1));
              return block;
            });
  }

  @Test
  void groundIsFoundUpOneStepAndDownAFewBlocks() {
    floorWithColumn(1);
    assertEquals(64, MannequinMotion.groundBelow(world, 0.5, 64, 0.5));
    assertEquals(65, MannequinMotion.groundBelow(world, 3.5, 64, 0.5));
    assertEquals(64, MannequinMotion.groundBelow(world, 0.5, 66, 0.5));
    assertTrue(Double.isNaN(MannequinMotion.groundBelow(world, 0.5, 80, 0.5)));
    floorWithColumn(2);
    assertTrue(Double.isNaN(MannequinMotion.groundBelow(world, 3.5, 64, 0.5)));
  }

  /** An entity that really moves when it is teleported or turned. */
  private Mannequin movingEntity() {
    Mannequin entity = mock(Mannequin.class);
    Location[] at = {new Location(world, 0.5, 64, 0.5)};
    when(entity.getLocation()).thenAnswer(call -> at[0].clone());
    when(entity.getEyeLocation()).thenAnswer(call -> at[0].clone().add(0, 1.62, 0));
    when(entity.getYaw()).thenAnswer(call -> at[0].getYaw());
    when(entity.teleport(any(Location.class)))
        .thenAnswer(
            call -> {
              at[0] = call.<Location>getArgument(0).clone();
              return true;
            });
    doAnswer(
            call -> {
              at[0].setRotation(call.getArgument(0), call.getArgument(1));
              return null;
            })
        .when(entity)
        .setRotation(
            org.mockito.ArgumentMatchers.anyFloat(), org.mockito.ArgumentMatchers.anyFloat());
    when(entity.getTrackedBy()).thenReturn(Set.of());
    return entity;
  }

  @Test
  void walksToAPointOverAStepAndReportsItOnce() {
    floorWithColumn(1);
    Mannequin entity = movingEntity();
    AtomicInteger arrived = new AtomicInteger();
    MannequinMotion motion = new MannequinMotion(npc);
    motion.speed(20);
    motion.follow(List.of(new Location(world, 5.5, 64, 0.5)), false, arrived::incrementAndGet);

    double highest = 0;
    for (int i = 0; i < 20; i++) {
      if (motion.isActive()) motion.tick(entity);
      highest = Math.max(highest, entity.getLocation().getY());
    }

    assertEquals(65, highest);
    assertEquals(5.5, entity.getLocation().getX(), 0.001);
    assertEquals(64, entity.getLocation().getY());
    assertEquals(-90, entity.getLocation().getYaw(), 0.001);
    assertEquals(1, arrived.get());
    assertFalse(motion.isWalking());
  }

  @Test
  void aPatrolWaitsForPlayersNearby() {
    floorWithColumn(0);
    Mannequin entity = movingEntity();
    MannequinMotion motion = new MannequinMotion(npc);
    motion.lookRadius(5);
    motion.follow(
        List.of(new Location(world, 9.5, 64, 0.5), new Location(world, 0.5, 64, 0.5)), true, null);

    motion.tick(entity);
    double before = entity.getLocation().getX();
    assertTrue(before > 0.5);

    when(player.getEyeLocation()).thenReturn(new Location(world, 2, 65.62, 0));
    when(entity.getTrackedBy()).thenReturn(Set.of(player));
    for (int i = 0; i < 4; i++) motion.tick(entity);
    assertEquals(before, entity.getLocation().getX());

    when(entity.getTrackedBy()).thenReturn(Set.of());
    motion.tick(entity);
    assertTrue(entity.getLocation().getX() > before);
  }

  @Test
  void turnsBackWhenThePlayerLeaves() {
    Mannequin entity = movingEntity();
    MannequinMotion motion = new MannequinMotion(npc);
    motion.lookRadius(5);
    when(player.getEyeLocation()).thenReturn(new Location(world, 2, 65.62, 0.5));
    when(entity.getTrackedBy()).thenReturn(Set.of(player));
    motion.tick(entity);
    motion.tick(entity);
    assertEquals(-90, Location.normalizeYaw(entity.getYaw()), 0.01);

    when(entity.getTrackedBy()).thenReturn(Set.of());
    motion.tick(entity);
    motion.tick(entity);
    assertEquals(0, entity.getYaw(), 0.01);
  }
}
