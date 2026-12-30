package dev.mukulx.javaskript.api.hologram;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class HologramMotionTest {

  private static final double[] HOME = {10, 64, -5};

  private final HologramMotion motion = new HologramMotion();

  @Test
  void aSlideStartsAndEndsGently() {
    motion.slide(HOME, 0, 4, 0, 20);

    assertArrayEquals(HOME, motion.positionAt(HOME, 0));
    assertEquals(66, motion.positionAt(HOME, 10)[1], 1e-9);
    assertTrue(motion.positionAt(HOME, 2)[1] - 64 < 0.2);
    assertTrue(68 - motion.positionAt(HOME, 18)[1] < 0.2);
    assertArrayEquals(new double[] {10, 68, -5}, motion.positionAt(HOME, 500));
  }

  @Test
  void oppositeSlidesLeadBackToTheStartFromAnywhere() {
    motion.slide(HOME, 0, 3, 0, 20);
    motion.advance(7);
    double before = motion.positionAt(HOME, motion.now())[1];
    motion.slide(HOME, 0, -3, 0, 20);
    assertEquals(before, motion.positionAt(HOME, motion.now())[1], 1e-9, "it must not jump");
    motion.advance(5);
    motion.slide(HOME, 0, 3, 0, 20);
    motion.advance(1);
    motion.slide(HOME, 0, -3, 0, 20);

    assertArrayEquals(HOME, motion.finish(HOME));
    assertFalse(motion.isChanging());
  }

  @Test
  void aChangeInNoTimeIsThereAtOnce() {
    motion.grow(0, 0);
    motion.grow(1, 10);

    assertEquals(0, motion.sizeAt(motion.now()));
    assertEquals(0.5, motion.sizeAt(5), 1e-9);
    motion.advance(10);
    motion.settle();
    assertEquals(1, motion.sizeAt(motion.now()));
    assertFalse(motion.isChanging());
  }

  @Test
  void turnsAddUp() {
    motion.turn(90, 10);
    motion.advance(4);
    motion.turn(90, 10);
    motion.advance(10);
    motion.settle();

    assertEquals(180, motion.turnedAt(motion.now()));
  }

  @Test
  void changingTheSpeedDoesNotJump() {
    motion.spin(80);
    motion.advance(30);
    assertEquals(135, motion.spunAt(motion.now()), 1e-9);
    motion.spin(-40);
    assertEquals(135, motion.spunAt(motion.now()), 1e-9);
    motion.advance(10);
    assertEquals(45, motion.spunAt(motion.now()), 1e-9);
    motion.spin(0);
    motion.advance(100);
    assertEquals(45, motion.spunAt(motion.now()), 1e-9);
    assertFalse(motion.isEndless());
  }

  @Test
  void stoppingKeepsWhatIsReached() {
    motion.turn(90, 10);
    motion.grow(3, 10);
    motion.bob(0.2, 40);
    motion.advance(5);
    motion.stop();
    motion.advance(50);

    assertEquals(45, motion.turnedAt(motion.now()), 1e-9);
    assertEquals(2, motion.sizeAt(motion.now()), 1e-9);
    assertEquals(0, motion.bobAt(motion.now()));
    assertEquals(0, motion.interval(0.3));
  }

  @Test
  void sendsNoMorePointsThanNeeded() {
    assertEquals(0, motion.interval(0));
    motion.spin(80);
    assertEquals(20, motion.interval(0), "a quarter turn at once");
    int block = motion.interval(0.35);
    assertTrue(block >= 2 && block <= 5, "blocks need more points: " + block);
    motion.slide(HOME, 0, 3, 0, 20);
    assertEquals(2, motion.interval(0));
    motion.advance(19.5);
    assertEquals(1, motion.interval(0), "not longer than the slide");
  }

  @Test
  void aBlockTurnsAroundItsMiddle() {
    Transformation still =
        new Transformation(
            new Vector3f(-0.25f, 0, -0.25f),
            new Quaternionf(),
            new Vector3f(0.5f),
            new Quaternionf());
    for (double size : new double[] {0, 0.5, 1, 3}) {
      for (double degrees : new double[] {0, 45, 90, 200, -30}) {
        Transformation pose = HologramAnimator.pose(still, degrees, size, 0.1);
        Vector3f middle =
            pose.getLeftRotation()
                .transform(new Vector3f(0.5f, 0, 0.5f).mul(pose.getScale()))
                .add(pose.getTranslation());
        assertEquals(0, middle.x, 1e-5);
        assertEquals(0.1, middle.y, 1e-5);
        assertEquals(0, middle.z, 1e-5);
      }
    }
  }

  @Test
  void withoutMovementNothingChanges() {
    Transformation still =
        new Transformation(
            new Vector3f(0.1f, 0.2f, 0.3f),
            new Quaternionf().rotateX(1),
            new Vector3f(0.6f),
            new Quaternionf().rotateY(2));

    assertEquals(still, HologramAnimator.pose(still, 0, 1, 0));
  }

  @Test
  void clockwiseSeenFromAbove() {
    Transformation still =
        new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1), new Quaternionf());
    Vector3f south = new Vector3f(0, 0, 1);

    HologramAnimator.pose(still, 90, 1, 0).getLeftRotation().transform(south);

    assertEquals(-1, south.x, 1e-5, "from south to west, like a player who turns right");
  }
}
