package dev.mukulx.javaskript.api.mannequin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.destroystokyo.paper.SkinParts;
import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.api.MannequinHelper;
import dev.mukulx.javaskript.util.TextUtil;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MainHand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class MannequinTest {

  private MannequinHelper helper;

  @BeforeEach
  void setUp() {
    helper = new MannequinHelper(TestPlugin.create(new File("unused")), "TestScript.java");
  }

  @Test
  void startsAsASafeStandingFigure() {
    CustomMannequin mannequin = helper.create(null);

    assertEquals(Pose.STANDING, mannequin.pose());
    assertEquals(MainHand.RIGHT, mannequin.mainHand());
    assertTrue(mannequin.isRightHanded());
    assertFalse(mannequin.isLeftHanded());
    assertTrue(mannequin.isImmovable());
    assertTrue(mannequin.isInvulnerable());
    assertTrue(mannequin.isSilent());
    assertFalse(mannequin.hasGravity());
    assertFalse(mannequin.isCollidable());
    assertFalse(mannequin.isGlowing());
    assertFalse(mannequin.isInvisible());
    assertTrue(mannequin.isEquipmentLocked());
    assertTrue(mannequin.hasCape());
    assertTrue(mannequin.hasJacket());
    assertTrue(mannequin.hasHat());
    assertTrue(mannequin.hasLeftSleeve());
    assertTrue(mannequin.hasRightSleeve());
    assertTrue(mannequin.hasLeftPants());
    assertTrue(mannequin.hasRightPants());
  }

  @Test
  @SuppressWarnings("unchecked")
  void settingsReachTheSpawnedEntity() {
    Mannequin entity = mock(Mannequin.class);
    SkinParts.Mutable parts = mock(SkinParts.Mutable.class);
    EntityEquipment equipment = mock(EntityEquipment.class);
    when(entity.getUniqueId()).thenReturn(UUID.randomUUID());
    when(entity.isValid()).thenReturn(true);
    when(entity.getSkinParts()).thenReturn(parts);
    when(entity.getEquipment()).thenReturn(equipment);
    World world = mock(World.class);
    when(world.spawn(any(Location.class), eq(Mannequin.class), any(Consumer.class)))
        .thenAnswer(
            call -> {
              call.<Consumer<Mannequin>>getArgument(2).accept(entity);
              return entity;
            });
    ItemStack helmet = item();
    ItemStack sword = item();
    ResolvableProfile profile = mock(ResolvableProfile.class);

    try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
      CustomMannequin mannequin =
          helper
              .create(new Location(world, 0, 64, 0))
              .description("Sells things")
              .skin(profile)
              .sneaking()
              .leftHanded()
              .glowing(true)
              .hat(false)
              .helmet(helmet)
              .mainHandItem(sword)
              .tag("merchant")
              .spawn();
      assertTrue(mannequin.isSpawned());
      MannequinListener.clearRegistry();
    }

    verify(entity).setDescription(TextUtil.parse("Sells things"));
    verify(entity).setProfile(profile);
    verify(entity).setPose(Pose.SNEAKING, true);
    verify(entity).setMainHand(MainHand.LEFT);
    verify(entity).setGlowing(true);
    verify(entity).addScoreboardTag("merchant");
    verify(parts).setHatsEnabled(false);
    verify(parts).setCapeEnabled(true);
    verify(entity).setSkinParts(parts);
    verify(equipment).setHelmet(helmet);
    verify(equipment).setItemInMainHand(sword);
    verify(equipment, never()).setBoots(any());
  }

  private static ItemStack item() {
    ItemStack item = mock(ItemStack.class);
    when(item.clone()).thenReturn(item);
    return item;
  }

  @Test
  void skinPartsAreSwitchedInGroups() {
    CustomMannequin mannequin = helper.create(null).sleeves(false);
    assertFalse(mannequin.hasLeftSleeve() || mannequin.hasRightSleeve());
    assertTrue(mannequin.hasLeftPants() && mannequin.hasRightPants());

    mannequin.allSkinParts().pants(false);
    assertFalse(mannequin.hasLeftPants() || mannequin.hasRightPants());
    assertTrue(mannequin.hasLeftSleeve() && mannequin.hasRightSleeve());

    mannequin.noSkinParts();
    assertFalse(mannequin.hasCape() || mannequin.hasJacket() || mannequin.hasHat());
  }

  @Test
  void aFailingCallbackDoesNotStopTheNextOne() {
    CustomMannequin mannequin = helper.create(null);
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    List<String> calls = new ArrayList<>();
    mannequin
        .onClick(
            (p, m) -> {
              throw new IllegalStateException("test");
            })
        .onClick((p, m) -> calls.add("click"))
        .onAttack(
            (p, m) -> {
              throw new IllegalStateException("test");
            })
        .onAttack((p, m) -> calls.add("attack"))
        .onInteract((p, m, hand) -> calls.add("interact " + hand));

    mannequin.handleClick(player);
    mannequin.handleAttack(player);
    mannequin.handleInteract(player, EquipmentSlot.OFF_HAND);

    assertEquals(List.of("click", "attack", "interact OFF_HAND"), calls);
  }

  @Test
  void mannequinsAreFoundByTagUntilTheyAreRemoved() {
    CustomMannequin m1 = helper.create(null).tag("npc_1");
    CustomMannequin m2 = helper.create(null).tag("npc_2");

    helper.track(m1);
    helper.track(m2);

    assertEquals(2, helper.getAll().size());
    assertEquals(1, helper.findByTag("npc_1").size());
    assertEquals(1, helper.findByTag("npc_2").size());

    helper.untrack(m1);
    assertEquals(1, helper.getAll().size());

    helper.removeAll();
    assertTrue(helper.getAll().isEmpty());
  }

  @Test
  void wrappingTakesOverTheSettingsOfTheEntity() {
    Mannequin mockMannequin = mock(Mannequin.class);
    UUID uuid = UUID.randomUUID();
    Location loc = mock(Location.class);

    when(mockMannequin.getUniqueId()).thenReturn(uuid);
    when(mockMannequin.getLocation()).thenReturn(loc);
    when(mockMannequin.getPose()).thenReturn(Pose.SLEEPING);
    when(mockMannequin.getMainHand()).thenReturn(MainHand.LEFT);
    when(mockMannequin.isImmovable()).thenReturn(true);
    when(mockMannequin.isInvulnerable()).thenReturn(true);
    when(mockMannequin.hasGravity()).thenReturn(false);
    when(mockMannequin.isSilent()).thenReturn(true);
    when(mockMannequin.getScoreboardTags()).thenReturn(Set.of("statue"));

    CustomMannequin wrapped = helper.wrap(mockMannequin);

    assertNotNull(wrapped);
    assertEquals(uuid, wrapped.getUniqueId());
    assertEquals(Pose.SLEEPING, wrapped.pose());
    assertEquals(MainHand.LEFT, wrapped.mainHand());
    assertTrue(wrapped.hasTag("statue"));
    assertTrue(helper.getAll().contains(wrapped));
  }
}
