package dev.mukulx.javaskript.api.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.api.ScriptScheduler;
import dev.mukulx.javaskript.profiler.ScriptProfiler;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class ParticleEffectTest {

  private record Sent(
      Particle particle,
      double x,
      double y,
      double z,
      int count,
      double ox,
      double oy,
      double oz,
      double speed,
      Object data,
      boolean force) {}

  private static final class Timer {
    final Runnable action;
    final long period;
    long wait;
    boolean cancelled;

    Timer(Runnable action, long delay, long period) {
      this.action = action;
      this.wait = delay;
      this.period = period;
    }
  }

  @TempDir Path temp;
  private MockedStatic<Bukkit> bukkit;
  private final List<Timer> timers = new ArrayList<>();
  private final List<Sent> sent = new ArrayList<>();
  private World world;
  private Player player;
  private Location place;
  private ParticleHelper particles;

  @BeforeEach
  void setUp() {
    BukkitScheduler scheduler = mock(BukkitScheduler.class);
    when(scheduler.runTaskTimer(any(Plugin.class), any(Runnable.class), anyLong(), anyLong()))
        .thenAnswer(
            call -> {
              Timer timer =
                  new Timer(call.getArgument(1), call.getArgument(2), call.getArgument(3));
              timers.add(timer);
              BukkitTask task = mock(BukkitTask.class);
              org.mockito.Mockito.doAnswer(c -> timer.cancelled = true).when(task).cancel();
              return task;
            });
    bukkit = mockStatic(Bukkit.class);
    bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
    bukkit.when(Bukkit::getMinecraftVersion).thenReturn("1.21.11");
    bukkit.when(() -> Bukkit.isOwnedByCurrentRegion(any(Location.class))).thenReturn(true);
    bukkit
        .when(() -> Bukkit.isOwnedByCurrentRegion(any(org.bukkit.entity.Entity.class)))
        .thenReturn(true);

    world =
        mock(
            World.class,
            call -> {
              if (call.getMethod().getName().equals("spawnParticle")) {
                Object[] a = call.getArguments();
                sent.add(
                    new Sent(
                        (Particle) a[0],
                        (double) a[3],
                        (double) a[4],
                        (double) a[5],
                        (int) a[6],
                        (double) a[7],
                        (double) a[8],
                        (double) a[9],
                        (double) a[10],
                        a[11],
                        (boolean) a[12]));
              }
              return org.mockito.Mockito.RETURNS_DEFAULTS.answer(call);
            });
    player = mock(Player.class);
    when(player.isOnline()).thenReturn(true);
    when(player.getWorld()).thenReturn(world);
    when(player.getHeight()).thenReturn(1.8);
    when(player.getWidth()).thenReturn(0.6);
    when(world.getPlayers()).thenReturn(List.of(player));
    place =
        new Location(world, 0, 0, 0) {
          @Override
          public boolean isWorldLoaded() {
            return true;
          }
        };
    when(player.getLocation()).thenAnswer(call -> place.clone());
    var plugin = TestPlugin.create(temp.toFile());
    when(plugin.getProfiler()).thenReturn(new ScriptProfiler(plugin));
    particles = new ParticleHelper(plugin, "A.java", new ScriptScheduler(plugin, "A.java"));
  }

  @AfterEach
  void tearDown() {
    bukkit.close();
  }

  private void ticks(int amount) {
    for (int i = 0; i < amount; i++) {
      for (Timer timer : List.copyOf(timers)) {
        if (!timer.cancelled && --timer.wait <= 0) {
          timer.wait = timer.period;
          timer.action.run();
        }
      }
    }
  }

  private Sent only(String text) {
    sent.clear();
    particles.create(text).spawn(place);
    assertEquals(1, sent.size(), text);
    return sent.get(0);
  }

  @Test
  void theShortFormSetsEveryOption() {
    Sent flame = only("flame count:20 spread:0.5 speed:0.1 up:2 force");
    assertEquals(new Sent(Particle.FLAME, 0, 2, 0, 20, 0.5, 0.5, 0.5, 0.1, null, true), flame);
    assertEquals(7, only("flame 7").count());
    assertEquals(3, only("flame spread:1,2,3").oz());
    assertEquals(Particle.DUST, only("minecraft:dust").particle());
    assertEquals(Particle.DUST, only("REDSTONE").particle());
  }

  @Test
  void everyDataTypeCanBeMade() {
    Particle.DustOptions dust = (Particle.DustOptions) only("dust #ff8800 size:9").data();
    assertEquals(Color.fromRGB(0xFF8800), dust.getColor());
    assertEquals(4, dust.getSize());

    Sent fading = only("dust red blue size:2");
    assertEquals(Particle.DUST_COLOR_TRANSITION, fading.particle());
    assertEquals(Color.BLUE, ((Particle.DustTransition) fading.data()).getToColor());
    assertInstanceOf(Particle.DustTransition.class, only("dust_color_transition").data());

    assertEquals(Color.RED.setAlpha(128), only("entity_effect red alpha:0.5").data());
    Particle.Spell spell = (Particle.Spell) only("effect lime power:2").data();
    assertEquals(2, spell.getPower());
    assertEquals((float) Math.PI, only("sculk_charge angle:180").data());
    assertEquals(3f, only("dragon_breath power:3").data());
    assertEquals(20, only("shriek delay:20").data());
    assertEquals(40, ((Vibration) only("vibration time:40").data()).getArrivalTime());
    Particle.Trail trail = (Particle.Trail) only("trail yellow time:30").data();
    assertEquals(3, trail.getTarget().getY());
    assertEquals(30, trail.getDuration());

    sent.clear();
    particles.create("trail").to(place.clone().add(5, 0, 0)).spawn(place);
    assertEquals(5, ((Particle.Trail) sent.get(0).data()).getTarget().getX());
  }

  @Test
  void directionsSizesAndNotesUseTheHiddenArguments() {
    assertEquals(
        new Sent(Particle.FLAME, 0, 0, 0, 0, 0, 0.5, 0, 1, null, false), only("flame rise:0.5"));
    assertEquals(0.2, only("flame direction:0,1,0 speed:0.2").oy(), 1e-9);
    assertEquals(0.5, only("note note:12").ox());
    // 1 - ox / 2 and 2 * (1 - ox / 2) are the sizes the client draws
    assertEquals(3, 1 - only("sweep_attack size:3").ox() / 2);
    assertEquals(3, 2 * (1 - only("explosion size:3").ox() / 2));

    sent.clear();
    particles.create("flame count:3 rise:1").spawn(place);
    assertEquals(3, sent.size());

    sent.clear();
    particles.create("flame outward:0.5 circle:2").spawn(place);
    for (Sent one : sent) {
      assertEquals(0.5, Math.hypot(one.ox(), one.oz()), 1e-9);
      assertTrue(one.x() * one.ox() >= 0 && one.z() * one.oz() >= 0);
    }
  }

  @Test
  void mistakesNameTheProblem() {
    for (String wrong :
        List.of(
            "flam",
            "flame red",
            "flame size:2",
            "flame count:0",
            "flame count:x",
            "flame nope:1",
            "dust size:0",
            "dust color:reddish",
            "note note:25",
            "flame spread:1,2",
            "flame gap:0",
            "flame every:0",
            "flame speed:NaN",
            "flame circle:-1",
            "",
            "flame random:x")) {
      assertThrows(IllegalArgumentException.class, () -> particles.create(wrong), wrong);
    }
    assertThrows(IllegalArgumentException.class, () -> particles.create((String) null));
    assertThrows(IllegalArgumentException.class, () -> particles.create((Particle) null));
    ParticleEffect flame = particles.create("flame");
    assertThrows(IllegalArgumentException.class, () -> flame.spawn((Location) null));
    assertThrows(IllegalArgumentException.class, () -> flame.spawn((Player) null));
    assertThrows(IllegalArgumentException.class, () -> flame.spawn(new Location(null, 0, 0, 0)));
    assertThrows(
        IllegalArgumentException.class, () -> flame.spawn(place.clone().add(Double.NaN, 0, 0)));
    assertThrows(IllegalArgumentException.class, () -> flame.data("text"));
    assertThrows(IllegalArgumentException.class, () -> particles.create("dust").data(Color.RED));
    var hint = assertThrows(IllegalArgumentException.class, () -> particles.create("hart"));
    assertTrue(hint.getMessage().contains("'heart'"), hint.getMessage());
    var lacks = assertThrows(IllegalArgumentException.class, () -> particles.create("flame red"));
    assertTrue(lacks.getMessage().contains("dust"), lacks.getMessage());
  }

  @Test
  void aParticleOfANewerVersionIsSkippedOrReplaced() {
    ParticleEffect geyser = particles.create("geyser water:3 red");
    geyser.spawn(place);
    assertTrue(sent.isEmpty());
    assertFalse(geyser.exists());
    particles.create("geyser water:3").orElse("flame").spawn(place);
    assertEquals(Particle.FLAME, sent.get(0).particle());
    assertEquals(Particle.HEART, only("geyser orelse:heart").particle());
    assertFalse(Particles.exists("geyser"));
    assertTrue(Particles.exists("Flame"));
    assertFalse(Particles.exists(null));
  }

  @Test
  void onlyWarnsOnceAndOnlyIfNothingIsShown() {
    List<String> warnings = new ArrayList<>();
    var handler =
        new java.util.logging.Handler() {
          @Override
          public void publish(java.util.logging.LogRecord record) {
            warnings.add(record.getMessage());
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    var logger = java.util.logging.Logger.getLogger("JavaSkriptTest");
    logger.addHandler(handler);
    try {
      particles.create("geyser").orElse("flame").spawn(place);
      assertTrue(warnings.isEmpty());
      particles.create("geyser").spawn(place);
      particles.create("geyser").spawn(place);
      assertEquals(1, warnings.size());
    } finally {
      logger.removeHandler(handler);
    }
  }

  @Test
  void runsForItsDurationAndTellsTheEndOnce() {
    AtomicInteger ended = new AtomicInteger();
    ParticleEffect effect =
        particles.create("dust every:2 duration:10").onEnd(ended::incrementAndGet).spawn(place);
    ticks(30);
    assertEquals(5, sent.size());
    assertFalse(effect.isRunning());
    assertEquals(1, ended.get());
    effect.remove();
    effect.pause().resume().moveTo(place).follow(player).color("red");
    ticks(10);
    assertEquals(1, ended.get());
    assertEquals(5, sent.size());
    assertTrue(particles.list().isEmpty());
  }

  @Test
  void canBeStartedInAnyOrderAndChangedWhileItRuns() {
    ParticleEffect effect = particles.create("dust red").spawn(place).every(1);
    sent.clear();
    ticks(1);
    effect.color("blue").size(3).moveTo(place.clone().add(4, 0, 0));
    ticks(1);
    assertEquals(4, sent.get(1).x());
    assertEquals(Color.BLUE, ((Particle.DustOptions) sent.get(1).data()).getColor());
    effect.pause();
    ticks(5);
    assertEquals(2, sent.size());
    effect.resume().type("heart").every(3);
    ticks(3);
    assertEquals(Particle.HEART, sent.get(2).particle());
    assertEquals(3, sent.size());
    effect.remove();
    ticks(5);
    assertEquals(3, sent.size());
  }

  @Test
  void anotherEffectWithTheSameNameReplacesIt() {
    AtomicInteger ended = new AtomicInteger();
    ParticleEffect first =
        particles.create("flame every:1").name("aura").onEnd(ended::incrementAndGet).spawn(place);
    ParticleEffect second = particles.create("heart every:1 name:aura").spawn(place);
    assertFalse(first.isRunning());
    assertEquals(List.of(second), particles.list());
    ticks(1);
    assertEquals(1, sent.size());
    assertEquals(1, ended.get());
    assertTrue(particles.remove("aura"));
    assertFalse(particles.remove("aura"));
    assertNull(particles.get("aura"));
  }

  @Test
  void endsWhenThePlayerLeavesEvenIfPaused() {
    ParticleEffect effect = particles.create("flame").follow(player);
    ParticleEffect paused = particles.create("flame").follow(player).pause();
    ticks(2);
    assertEquals(1, sent.size());
    when(player.isDead()).thenReturn(true);
    ticks(2);
    assertEquals(1, sent.size(), "a dead player is only waited for");
    assertTrue(effect.isRunning());
    when(player.isOnline()).thenReturn(false);
    ticks(2);
    assertFalse(effect.isRunning());
    assertFalse(paused.isRunning());
  }

  @Test
  void anErrorOfTheScriptEndsOnlyThisEffect() {
    AtomicInteger calls = new AtomicInteger();
    ParticleEffect broken =
        particles
            .create("flame every:1")
            .each(
                effect -> {
                  calls.incrementAndGet();
                  throw new IllegalStateException("test");
                })
            .spawn(place);
    ParticleEffect selfRemoving =
        particles.create("flame every:1").each(ParticleEffect::remove).spawn(place);
    ParticleEffect fine = particles.create("flame every:1").spawn(place);
    ticks(5);
    assertEquals(1, calls.get());
    assertFalse(broken.isRunning());
    assertFalse(selfRemoving.isRunning());
    assertTrue(fine.isRunning());
    assertEquals(5, sent.size());
  }

  @Test
  void unloadingEndsEverythingWithoutCallingTheScript() {
    AtomicInteger ended = new AtomicInteger();
    ParticleEffect effect =
        particles.create("flame every:1").onEnd(ended::incrementAndGet).spawn(place);
    particles.close();
    ticks(3);
    assertEquals(0, ended.get());
    assertTrue(sent.isEmpty());
    assertFalse(effect.isRunning());
    assertFalse(particles.create("flame every:1").spawn(place).isRunning());
  }

  @Test
  void onlyThoseWhoShouldSeeItGetIt() {
    particles.create("flame").visibleTo(p -> false).spawn(place);
    assertTrue(sent.isEmpty());
    when(player.getX()).thenReturn(50.0);
    particles.create("flame").spawn(place);
    assertTrue(sent.isEmpty());
    particles.create("flame viewers:100").spawn(place);
    assertTrue(sent.get(0).force());
  }

  @Test
  void copiesAreIndependent() {
    ParticleEffect first = particles.create("dust red every:1").name("a").spawn(place);
    ParticleEffect copy = first.copy().color("blue");
    assertFalse(copy.isRunning());
    copy.spawn(place);
    ticks(1);
    assertEquals(2, sent.size());
    assertEquals(Color.RED, ((Particle.DustOptions) sent.get(0).data()).getColor());
    first.remove();
    assertTrue(copy.isRunning());
  }

  @Test
  void shapesCanSpinTraceAndBeRainbows() {
    particles.create("flame every:1 line:4,0,0 gap:1 spin:90").spawn(place);
    ticks(2);
    assertEquals(10, sent.size());
    assertEquals(4, sent.get(4).x(), 1e-9);
    assertEquals(4, Math.abs(sent.get(9).z()), 1e-9);
    particles.removeAll();

    sent.clear();
    particles.create("dust rainbow every:1 line:4,0,0 gap:1 trace:2").spawn(place);
    ticks(3);
    assertEquals(List.of(0.0, 1.0, 2.0, 3.0, 4.0, 0.0), sent.stream().map(Sent::x).toList());
    assertTrue(sent.stream().map(Sent::data).distinct().count() > 1);
  }
}
