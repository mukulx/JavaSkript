package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ScriptErrorFormatter;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Moves the lines of one hologram. Players' games draw everything between two points themselves, so
 * this only sends the next point a few times a second, and nothing while nobody is near.
 *
 * <p>Its task belongs to one of the lines: it ends with it when the chunk unloads, and follows it
 * to other regions on Folia.
 */
final class HologramAnimator {

  private static final int CHECK_FOR_PLAYERS = 10;

  /** How a line looks without any movement, and what was last sent. */
  private static final class Look {
    final Display display;
    Transformation still;
    Transformation sent;
    int teleportDuration = -1; // what the script had set, while a slide needs its own

    Look(Display display) {
      this.display = display;
    }

    /** Scripts may still change the size of a line. */
    void read() {
      Transformation current = display.getTransformation();
      if (!current.equals(sent)) {
        still = current;
      }
    }
  }

  private final JavaSkriptPlugin plugin;
  private final Hologram hologram;
  private final HologramMotion motion = new HologramMotion();
  private final Map<HologramLine, Look> looks = new IdentityHashMap<>();
  private List<Runnable> whenDone = new ArrayList<>();

  private ScheduledTask task;
  private long lastFrame;
  private int planned;
  private boolean jump = true;
  private boolean rotates;
  private double radius;

  HologramAnimator(JavaSkriptPlugin plugin, Hologram hologram) {
    this.plugin = plugin;
    this.hologram = hologram;
  }

  // ==========================================
  // Called by the hologram, from any thread
  // ==========================================

  /** Change what it does, from the next tick on. */
  synchronized void change(Consumer<HologramMotion> change) {
    motion.advance(elapsed());
    change.accept(motion);
    if (hologram.isSpawned()) {
      next(1);
    }
  }

  void spin(double ticksPerTurn) {
    change(
        motion -> {
          motion.spin(ticksPerTurn);
          rotates |= ticksPerTurn != 0;
        });
  }

  void turn(double degrees, double ticks) {
    change(
        motion -> {
          motion.turn(degrees, ticks);
          rotates = true;
          jump |= ticks <= 0;
        });
  }

  void grow(double size, double ticks) {
    change(
        motion -> {
          motion.grow(size, ticks);
          jump |= ticks <= 0;
        });
  }

  void slide(double x, double y, double z, double ticks) {
    change(motion -> motion.slide(hologram.position(), x, y, z, ticks));
  }

  void slideTo(double[] target, double ticks) {
    change(motion -> motion.slideTo(hologram.position(), target, ticks));
  }

  void stop() {
    change(
        motion -> {
          place(motion.positionAt(hologram.position(), motion.now()), sizeNow(), 2);
          motion.stop();
          whenDone.clear();
        });
  }

  /** Run once nothing slides, turns or grows any more. */
  void then(Runnable action) {
    synchronized (this) {
      if (motion.isChanging() || !whenDone.isEmpty()) {
        whenDone.add(action);
        return;
      }
    }
    run(action);
  }

  synchronized double sizeNow() {
    return motion.sizeAt(motion.now());
  }

  synchronized double bobHeight() {
    return motion.bobHeight();
  }

  /** The lines are there, for the first time or again. */
  synchronized void spawned() {
    looks.keySet().retainAll(hologram.getLines());
    next(1);
  }

  /** Stop for as long as the hologram is not spawned. */
  synchronized void pause() {
    motion.advance(elapsed());
    cancel();
    looks.clear();
  }

  synchronized void close() {
    cancel();
    looks.clear();
    whenDone = new ArrayList<>();
  }

  /** Give a new display the right look before players see it. */
  synchronized void dress(HologramLine line, Display display) {
    Look look = new Look(display);
    looks.put(line, look);
    look.read();
    pose(look, motion.now(), 0);
  }

  /** How a line looks without any movement. */
  synchronized Transformation still(HologramLine line, Display display) {
    Look look = looks.get(line);
    if (look == null || look.display != display) {
      return display.getTransformation();
    }
    look.read();
    return look.still;
  }

  // ==========================================
  // Frames
  // ==========================================

  private void cancel() {
    if (task != null) {
      task.cancel();
      task = null;
    }
    planned = 0;
  }

  /** Ticks since the last frame. Time stands still while there is no task. */
  private double elapsed() {
    if (planned == 0) {
      return 0;
    }
    long now = System.nanoTime();
    double ticks = (now - lastFrame) / 50_000_000.0;
    lastFrame = now;
    double passed = ticks > planned - 0.5 ? planned : ticks;
    // The rest of a frame that is cut short
    planned = Math.max(0, planned - (int) Math.round(passed));
    return passed;
  }

  private void schedule(int ticks) {
    cancel();
    for (HologramLine line : hologram.getLines()) {
      Display display = line.getEntity();
      if (display == null) {
        continue;
      }
      ScheduledTask[] mine = new ScheduledTask[1];
      try {
        mine[0] =
            display
                .getScheduler()
                .runDelayed(plugin, ignored -> frame(), () -> lost(mine[0]), ticks);
      } catch (IllegalPluginAccessException e) {
        return; // the server is stopping
      }
      if (mine[0] != null) {
        task = mine[0];
        lastFrame = System.nanoTime();
        planned = ticks;
        return;
      }
    }
  }

  /** Schedule the next frame. If no line is left, the chunk is not loaded and nobody can see it. */
  private void next(int ticks) {
    schedule(ticks);
    if (task == null && motion.isChanging() && plugin.isEnabled()) {
      hologram.position(motion.finish(hologram.position()));
      List<Runnable> finished = whenDone;
      whenDone = new ArrayList<>();
      hologram.continueAt(
          () -> {
            hologram.followRegion();
            finished.forEach(this::run);
          });
    }
  }

  /** The line with the task is gone, but others may still be there. */
  private synchronized void lost(ScheduledTask lost) {
    if (task != null && task == lost) {
      motion.advance(elapsed());
      next(1);
    }
  }

  private void frame() {
    List<Runnable> finished = List.of();
    double[] clickable = null;
    double size = 1;
    boolean arrived;
    synchronized (this) {
      if (task == null) {
        return;
      }
      motion.advance(elapsed());
      cancel();
      boolean changing = motion.isChanging();
      boolean sliding = motion.isSliding();
      double[] position = motion.positionAt(hologram.position(), motion.now());
      motion.settle();
      arrived = sliding && !motion.isSliding();
      if (!motion.isChanging() && !whenDone.isEmpty()) {
        finished = whenDone;
        whenDone = new ArrayList<>();
      }

      int interval = motion.interval(radius);
      if (!changing && motion.isEndless() && !isWatched()) {
        jump = true;
        next(CHECK_FOR_PLAYERS);
      } else {
        // One tick longer than needed, so a late packet does not stop it for a moment
        int ahead = jump ? 0 : interval == 0 ? 5 : interval + 1;
        if (!motion.isEndless() && motion.isChanging() && !jump) {
          ahead = (int) Math.clamp(Math.ceil(motion.remaining()), 1, ahead);
        }
        double time = motion.now() + (interval == 0 ? 0 : ahead);
        if (changing || jump) {
          place(motion.positionAt(position, time), motion.sizeAt(time), ahead);
        }
        show(time, ahead);
        if (changing || jump) {
          double middle = motion.now() + ahead / 2.0;
          clickable = motion.positionAt(position, middle);
          size = motion.sizeAt(middle);
        }
        if (interval > 0) {
          next(jump ? 1 : interval);
        }
        jump = false;
      }
    }
    // Without the lock, as the click area asks for the state of this
    if (clickable != null) {
      hologram.moveClickArea(clickable, size);
    }
    if (arrived) {
      hologram.followRegion();
    }
    finished.forEach(this::run);
  }

  private boolean isWatched() {
    for (HologramLine line : hologram.getLines()) {
      Display display = line.getEntity();
      if (HologramEntities.isHere(display) && !display.getTrackedBy().isEmpty()) {
        return true;
      }
    }
    return false;
  }

  /** Move the lines so that they arrive in this many ticks. */
  private void place(double[] position, double size, int ticks) {
    hologram.position(position);
    hologram.forEachPlace(
        size,
        (line, location) -> {
          Look look = lookOf(line);
          if (look != null) {
            HologramEntities.run(look.display, here -> move(look, location, ticks));
          }
        });
  }

  private synchronized void move(Look look, Location target, int ticks) {
    if (look.display.getLocation().distanceSquared(target) < 1e-8) {
      return;
    }
    if (look.teleportDuration < 0) {
      look.teleportDuration = look.display.getTeleportDuration();
    }
    look.display.setTeleportDuration(ticks);
    HologramEntities.teleport(look.display, target);
  }

  private Look lookOf(HologramLine line) {
    Display display = line.getEntity();
    if (display == null) {
      return null;
    }
    Look look = looks.get(line);
    if (look == null || look.display != display) {
      look = new Look(display);
      looks.put(line, look);
    }
    return look;
  }

  private void show(double time, int ticks) {
    boolean arrived = !motion.isChanging();
    for (HologramLine line : hologram.getLines()) {
      Look look = lookOf(line);
      if (look == null) {
        continue;
      }
      HologramEntities.run(
          look.display,
          here -> {
            synchronized (this) {
              look.read();
              pose(look, time, ticks);
              if (arrived && look.teleportDuration >= 0) {
                here.setTeleportDuration(look.teleportDuration);
                look.teleportDuration = -1;
              }
            }
          });
    }
  }

  private void pose(Look look, double time, int ticks) {
    Display display = look.display;
    double degrees = motion.turnedAt(time);
    if (display instanceof TextDisplay) {
      // Text that faces the player has no side to turn, and spinning text can't be read
      degrees = display.getBillboard() == Display.Billboard.FIXED ? degrees : 0;
    } else {
      degrees += motion.spunAt(time);
      if (rotates && display.getBillboard() != Display.Billboard.FIXED) {
        display.setBillboard(Display.Billboard.FIXED);
      }
    }
    Transformation next = pose(look.still, degrees, motion.sizeAt(time), motion.bobAt(time));
    if (!(display instanceof TextDisplay)) {
      Vector3f offset = look.still.getTranslation();
      radius = Math.max(radius, Math.hypot(offset.x, offset.z) * motion.sizeAt(time));
    }
    if (next.equals(look.sent)) {
      return;
    }
    display.setInterpolationDuration(ticks);
    display.setInterpolationDelay(0);
    display.setTransformation(next);
    look.sent = next;
  }

  /** Turn and resize something around the point where it was spawned. */
  static Transformation pose(Transformation still, double degrees, double size, double up) {
    // Clockwise seen from above, like the direction players look in
    Quaternionf turn = new Quaternionf().rotateY((float) (0 - Math.toRadians(degrees % 360)));
    float scale = (float) Math.max(size, 0.001); // the game can't draw 0
    return new Transformation(
        turn.transform(still.getTranslation().mul(scale, new Vector3f())).add(0, (float) up, 0),
        turn.mul(still.getLeftRotation(), new Quaternionf()),
        still.getScale().mul(scale, new Vector3f()),
        new Quaternionf(still.getRightRotation()));
  }

  private void run(Runnable action) {
    try {
      action.run();
    } catch (Throwable t) {
      ScriptErrorFormatter.log(plugin, "hologram movement", t);
    }
  }
}
