package dev.mukulx.javaskript.api.mannequin;

import dev.mukulx.javaskript.util.ServerUtil;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Lets a mannequin look at players and walk. Ticked by the scheduler of its entity. */
final class MannequinMotion {

  private static final int LOOK_INTERVAL = 2;
  private static final double STEP_HEIGHT = 1.0;
  private static final int MAX_DROP = 3;

  private record Path(List<Location> points, boolean patrol, Runnable onArrive) {}

  private final CustomMannequin npc;
  private volatile double lookRadius = 0;
  private volatile double blocksPerTick = 2.5 / 20;
  private volatile Path path;
  private int nextPoint = 0;
  private Path walked;
  private int ticks = 0;
  private boolean lookingAtPlayer = false;

  MannequinMotion(CustomMannequin npc) {
    this.npc = npc;
  }

  void lookRadius(double radius) {
    lookRadius = Math.max(0, radius);
  }

  void speed(double blocksPerSecond) {
    if (!(blocksPerSecond > 0)) {
      throw new IllegalArgumentException("Walk speed must be positive");
    }
    blocksPerTick = blocksPerSecond / 20;
  }

  void follow(List<Location> points, boolean patrol, Runnable onArrive) {
    path = new Path(points, patrol, onArrive);
  }

  void stop() {
    path = null;
  }

  boolean isWalking() {
    return path != null;
  }

  /** True while there is a reason to keep ticking. */
  boolean isActive() {
    return path != null || lookRadius > 0 || lookingAtPlayer;
  }

  void tick(Mannequin entity) {
    ticks++;
    Path current = path;
    if (current != null && !(current.patrol() && hasCompany(entity))) {
      if (current != walked) {
        walked = current;
        nextPoint = 0;
      }
      lookingAtPlayer = false;
      walk(entity, current);
    } else if (ticks % LOOK_INTERVAL == 0) {
      look(entity);
    }
  }

  /** A patrol waits while someone is talking to the mannequin or standing next to it. */
  private boolean hasCompany(Mannequin entity) {
    return npc.isTalking() || (lookRadius > 0 && nearestPlayer(entity) != null);
  }

  // ==========================================
  // Looking
  // ==========================================

  private void look(Mannequin entity) {
    Player player = lookRadius > 0 ? nearestPlayer(entity) : null;
    if (player != null) {
      Location eyes = entity.getEyeLocation();
      Vector direction = player.getEyeLocation().toVector().subtract(eyes.toVector());
      if (direction.lengthSquared() > 0.0001) {
        eyes.setDirection(direction);
        turn(entity, eyes.getYaw(), eyes.getPitch());
        lookingAtPlayer = true;
      }
    } else if (lookingAtPlayer) {
      Location home = npc.home();
      turn(entity, home.getYaw(), home.getPitch());
      lookingAtPlayer = false;
    }
  }

  private static void turn(Mannequin entity, float yaw, float pitch) {
    if (Math.abs(Location.normalizeYaw(yaw - entity.getYaw())) > 1
        || Math.abs(pitch - entity.getPitch()) > 1) {
      entity.setRotation(yaw, pitch);
    }
  }

  private Player nearestPlayer(Mannequin entity) {
    Location at = entity.getLocation();
    double nearest = lookRadius * lookRadius;
    Player found = null;
    // Only the players the entity is sent to: no search, and nobody who cannot see it
    for (Player player : entity.getTrackedBy()) {
      if (!ownsRegionOf(player) || player.getGameMode() == GameMode.SPECTATOR) {
        continue;
      }
      Location other = player.getLocation();
      if (other.getWorld() == at.getWorld() && other.distanceSquared(at) <= nearest) {
        nearest = other.distanceSquared(at);
        found = player;
      }
    }
    return found;
  }

  private static boolean ownsRegionOf(Player player) {
    return !ServerUtil.isFolia() || Bukkit.isOwnedByCurrentRegion(player);
  }

  // ==========================================
  // Walking
  // ==========================================

  private void walk(Mannequin entity, Path current) {
    Location from = entity.getLocation();
    Location target = current.points().get(nextPoint);
    if (from.getWorld() != target.getWorld()) {
      stop();
      return;
    }

    double dx = target.getX() - from.getX();
    double dz = target.getZ() - from.getZ();
    double distance = Math.hypot(dx, dz);
    boolean arrived = distance <= blocksPerTick;
    double part = arrived ? 1 : blocksPerTick / distance;
    Location next = from.clone().add(dx * part, 0, dz * part);
    if (!next.isChunkLoaded()) {
      return;
    }
    if (distance > 0.001) {
      next.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }
    next.setPitch(0);
    next.setY(height(next, from.getY() + (target.getY() - from.getY()) * part));
    npc.moveTo(entity, next);

    if (arrived && ++nextPoint >= current.points().size()) {
      nextPoint = 0;
      // Compared, because the script may have started another walk in the meantime
      if (!current.patrol() && path == current) {
        stop();
        current.onArrive().run();
      }
    }
  }

  private static double height(Location at, double withoutGround) {
    if (ServerUtil.isFolia() && !Bukkit.isOwnedByCurrentRegion(at)) {
      return withoutGround;
    }
    double ground = groundBelow(at.getWorld(), at.getX(), at.getY(), at.getZ());
    return Double.isNaN(ground) ? withoutGround : ground;
  }

  /**
   * The surface to stand on when stepping to a position, going up one block or down a few.
   *
   * @return NaN if there is a wall or no ground
   */
  static double groundBelow(World world, double x, double y, double z) {
    int top = (int) Math.floor(y + STEP_HEIGHT);
    for (int blockY = top; blockY >= top - MAX_DROP - 1; blockY--) {
      Block block = world.getBlockAt((int) Math.floor(x), blockY, (int) Math.floor(z));
      if (!block.isPassable()) {
        double surface = block.getBoundingBox().getMaxY();
        return surface <= y + STEP_HEIGHT + 0.001 ? surface : Double.NaN;
      }
    }
    return Double.NaN;
  }
}
