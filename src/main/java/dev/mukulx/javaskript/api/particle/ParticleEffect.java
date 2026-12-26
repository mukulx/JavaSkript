package dev.mukulx.javaskript.api.particle;

import dev.mukulx.javaskript.api.TaskHandle;
import dev.mukulx.javaskript.api.particle.ParticleType.Option;
import dev.mukulx.javaskript.util.ServerUtil;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Particles with everything they can do. Shown once, or again and again with {@link #every} and
 * {@link #duration}. Everything can be changed while it runs, from any thread.
 *
 * <pre>{@code
 * particle("flame").count(20).spread(0.5).spawn(location);
 * particle("dust red size:2").circle(player, 2);
 *
 * ParticleEffect aura = particle("dust aqua").every(2).spin(10).circle(player, 1);
 * aura.color("gold");
 * aura.remove();
 * }</pre>
 */
public final class ParticleEffect implements Cloneable {

  private static final double SEEN = 32;
  private static final double SEEN_FORCED = 512;
  private static final double DEFAULT_GAP = 0.25;
  private static final int DEFAULT_INTERVAL = 2;

  private enum State {
    NEW,
    SHOWN,
    RUNNING,
    ENDED
  }

  private final ParticleHelper owner;

  // Everything below is guarded by this
  private ParticleType type;
  private boolean strict = true; // complain about options the particle does not have

  private int count = 1;
  private double[] spread;
  private double[] speed;
  private double[] direction;
  private double outward;
  private Object randomization = ParticleSender.RANDOMIZATION;
  private boolean force;

  private Color color;
  private Color fade;
  private int alpha = -1;
  private boolean rainbow;
  private Double size;
  private BlockData block;
  private ItemStack item;
  private float power = 1;
  private double angle;
  private int delay;
  private int time = 20;
  private int water = 1;
  private float burst = 1;
  private float radius = 1;
  private float chance = 1;
  private Integer note;
  private Object aim; // Location or Entity
  private Object data;

  private Shape shape;
  private double gap = DEFAULT_GAP;
  private double[] shift;
  private double[] tilt;
  private double spin;
  private boolean facing;
  private int trace;

  private int viewDistance;
  private List<Player> viewers;
  private Predicate<Player> visibleTo;

  private Object target; // Location or Entity
  private int interval;
  private long duration;
  private String name;
  private Consumer<ParticleEffect> each;
  private Runnable onEnd;

  private State state = State.NEW;
  private volatile boolean replaced; // by another effect with this name
  private boolean paused;
  private long elapsed;
  private long runs;
  private TaskHandle task;
  private Plan plan; // what the settings above come to, until one of them changes

  ParticleEffect(ParticleHelper owner, ParticleType type) {
    this.owner = owner;
    this.type = type;
    if (type.missing()) {
      useReplacement();
    }
  }

  // ==========================================
  // The particle
  // ==========================================

  /** Use another particle. Options it does not have are ignored. */
  public synchronized ParticleEffect type(String name) {
    return type(ParticleType.parse(name));
  }

  public synchronized ParticleEffect type(Particle particle) {
    return type(ParticleType.of(particle));
  }

  private ParticleEffect type(ParticleType next) {
    type = next;
    strict = false;
    data = null;
    if (next.missing()) {
      useReplacement();
    }
    return changed();
  }

  private void useReplacement() {
    if (type.name().equals("item_snowball")) {
      type = ParticleType.find("item");
      item = new ItemStack(Material.SNOWBALL);
      strict = false;
    }
  }

  /** The particle to use if this Minecraft version does not have the wanted one. */
  public synchronized ParticleEffect orElse(String name) {
    ParticleType other = ParticleType.parse(name);
    return type.missing() ? type(other) : this;
  }

  /** The name of the particle, e.g. {@code flame}. */
  public synchronized String type() {
    return type.name();
  }

  /** Whether this Minecraft version has the particle. If not, nothing is shown. */
  public synchronized boolean exists() {
    return !type.missing();
  }

  private ParticleEffect changed() {
    plan = null;
    return this;
  }

  private void need(Option option) {
    if (strict && !type.missing() && !type.has(option)) {
      throw type.lacks(option);
    }
  }

  // ==========================================
  // Amount and movement
  // ==========================================

  /** How many, at every point of the shape. */
  public synchronized ParticleEffect count(int count) {
    this.count = Check.atLeast("count", 1, count);
    return changed();
  }

  /** How far they appear from the place, in blocks. */
  public ParticleEffect spread(double blocks) {
    return spread(blocks, blocks, blocks);
  }

  public synchronized ParticleEffect spread(double x, double y, double z) {
    Check.number("spread", x + y + z);
    spread = new double[] {x, y, z};
    return changed();
  }

  /** How fast they fly apart, or in the {@link #direction}. */
  public ParticleEffect speed(double speed) {
    return speed(speed, speed, speed);
  }

  /** A speed for every axis. Before Minecraft 26.3 the largest one is used for all. */
  public synchronized ParticleEffect speed(double x, double y, double z) {
    Check.number("speed", x + y + z);
    speed = new double[] {x, y, z};
    return changed();
  }

  /**
   * Fly this way, in blocks per tick. Particles like {@code portal} and {@code enchant} start there
   * and fly to the place.
   */
  public synchronized ParticleEffect direction(double x, double y, double z) {
    Check.number("direction", x + y + z);
    direction = new double[] {x, y, z};
    return changed();
  }

  /** Fly up, or down with a negative speed. */
  public ParticleEffect rise(double speed) {
    return direction(0, speed, 0);
  }

  /** Fly away from the middle of the shape, or to it with a negative speed. */
  public synchronized ParticleEffect outward(double speed) {
    outward = Check.number("outward speed", speed);
    return changed();
  }

  /**
   * How the server spreads them: {@code default}, {@code alternative} or {@code
   * alternative_with_speed}. Only Minecraft 26.3 and newer can do this.
   */
  public synchronized ParticleEffect randomization(String name) {
    randomization = ParticleSender.randomization(name);
    return changed();
  }

  // ==========================================
  // Color and what only some particles have
  // ==========================================

  /** A name like {@code red}, or {@code #rrggbb}, or {@code #aarrggbb}. */
  public ParticleEffect color(String color) {
    return color(ParticleColors.parse(color));
  }

  public ParticleEffect color(int red, int green, int blue) {
    return color(Color.fromRGB(red, green, blue));
  }

  public synchronized ParticleEffect color(Color color) {
    Check.given("color", color);
    need(Option.COLOR);
    this.color = color;
    rainbow = false;
    data = null;
    return changed();
  }

  /** Change from the first color to this one. Works for {@code dust}. */
  public ParticleEffect fade(String color) {
    return fade(ParticleColors.parse(color));
  }

  public synchronized ParticleEffect fade(Color color) {
    Check.given("color", color);
    need(Option.FADE);
    fade = color;
    data = null;
    return changed();
  }

  /** From 0 (invisible) to 1. Only {@code entity_effect} shows it. */
  public synchronized ParticleEffect alpha(double alpha) {
    Check.notNegative("alpha", alpha);
    need(Option.COLOR);
    this.alpha = (int) Math.round(Math.min(1, alpha) * 255);
    data = null;
    return changed();
  }

  /** All colors, along the shape and over time. */
  public synchronized ParticleEffect rainbow() {
    need(Option.COLOR);
    rainbow = true;
    data = null;
    return changed();
  }

  /** The size of {@code dust}, {@code explosion} and {@code sweep_attack}; 1 is normal. */
  public synchronized ParticleEffect size(double size) {
    Check.positive("size", size);
    need(Option.SIZE);
    this.size = size;
    data = null;
    return changed();
  }

  /** The block of {@code block}, {@code falling_dust}, {@code block_marker} and others. */
  public ParticleEffect block(Material block) {
    if (!Check.given("block", block).isBlock()) {
      throw new IllegalArgumentException(block + " is not a block");
    }
    return block(block.createBlockData());
  }

  public synchronized ParticleEffect block(BlockData block) {
    Check.given("block", block);
    need(Option.BLOCK);
    this.block = block.clone();
    data = null;
    return changed();
  }

  /** The item of {@code item}. */
  public ParticleEffect item(Material item) {
    Check.given("item", item);
    if (!item.isItem() || item.isAir()) {
      throw new IllegalArgumentException(item + " cannot be shown as an item");
    }
    return item(new ItemStack(item));
  }

  public synchronized ParticleEffect item(ItemStack item) {
    if (Check.given("item", item).isEmpty()) {
      throw new IllegalArgumentException("The item of a particle cannot be empty");
    }
    need(Option.ITEM);
    this.item = item.clone();
    data = null;
    return changed();
  }

  /** The strength of {@code effect}, {@code instant_effect} and {@code dragon_breath}. */
  public synchronized ParticleEffect power(double power) {
    Check.number("power", power);
    need(Option.POWER);
    this.power = (float) power;
    data = null;
    return changed();
  }

  /** How far {@code sculk_charge} is turned, in degrees. */
  public synchronized ParticleEffect angle(double degrees) {
    Check.number("angle", degrees);
    need(Option.ANGLE);
    angle = degrees;
    data = null;
    return changed();
  }

  /** The ticks before {@code shriek} appears. */
  public synchronized ParticleEffect delay(int ticks) {
    Check.atLeast("delay", 0, ticks);
    need(Option.DELAY);
    delay = ticks;
    data = null;
    return changed();
  }

  /** Where {@code trail} and {@code vibration} fly to. */
  public synchronized ParticleEffect to(Location target) {
    need(Option.TARGET);
    aim = place(target);
    data = null;
    return changed();
  }

  public synchronized ParticleEffect to(Entity target) {
    Check.given("target", target);
    need(Option.TARGET);
    aim = target;
    data = null;
    return changed();
  }

  /** The ticks {@code trail} and {@code vibration} need to arrive. */
  public synchronized ParticleEffect time(int ticks) {
    Check.atLeast("travel time", 1, ticks);
    need(Option.TIME);
    time = ticks;
    data = null;
    return changed();
  }

  /** The water blocks below a geyser, which make it higher. */
  public synchronized ParticleEffect water(int blocks) {
    Check.atLeast("water", 1, blocks);
    need(Option.WATER);
    water = blocks;
    data = null;
    return changed();
  }

  /** How strong {@code geyser_base} and {@code geyser_poof} burst. */
  public synchronized ParticleEffect burst(double burst) {
    Check.number("burst", burst);
    need(Option.BURST);
    this.burst = (float) burst;
    data = null;
    return changed();
  }

  /** The radius of {@code current_down}. Ignored before Minecraft 26.4. */
  public synchronized ParticleEffect radius(double radius) {
    Check.notNegative("radius", radius);
    need(Option.RADIUS);
    this.radius = (float) radius;
    data = null;
    return changed();
  }

  /** How likely {@code bubble_column_up} pops, from 0 to 1. Ignored before Minecraft 26.4. */
  public synchronized ParticleEffect chance(double chance) {
    Check.notNegative("chance", chance);
    need(Option.CHANCE);
    this.chance = (float) Math.min(1, chance);
    data = null;
    return changed();
  }

  /** The color of {@code note}, from 0 to 24 like a note block. */
  public synchronized ParticleEffect note(int note) {
    Check.atLeast("note", 0, note);
    if (note > 24) {
      throw new IllegalArgumentException("The note of a particle must be 0 to 24, not " + note);
    }
    need(Option.NOTE);
    this.note = note;
    return changed();
  }

  /** The data of the Paper API, e.g. {@code new Particle.DustOptions(...)}. */
  public synchronized ParticleEffect data(Object data) {
    Check.given("data", data);
    if (strict && !type.missing()) {
      if (type.data() == null) {
        throw new IllegalArgumentException("The particle '" + type.name() + "' has no data");
      }
      if (!type.data().isInstance(data)) {
        throw new IllegalArgumentException(
            "The particle '"
                + type.name()
                + "' needs "
                + type.data().getSimpleName()
                + " as data, not "
                + data.getClass().getSimpleName());
      }
    }
    this.data = data;
    fade = null;
    return changed();
  }

  // ==========================================
  // Shapes
  // ==========================================

  /** Draw this instead of a single point. Null is a single point again. */
  public synchronized ParticleEffect shape(Shape shape) {
    this.shape = shape;
    return changed();
  }

  /** The distance between the particles of a shape, in blocks. 0.25 if not set. */
  public synchronized ParticleEffect gap(double blocks) {
    gap = Math.max(0.01, Check.positive("gap", blocks));
    return changed();
  }

  /** Move away from the place, e.g. up. */
  public synchronized ParticleEffect shift(double x, double y, double z) {
    Check.number("shift", x + y + z);
    shift = new double[] {x, y, z};
    return changed();
  }

  /** Blocks above the place, or above the feet of an entity. */
  public ParticleEffect up(double blocks) {
    return shift(0, blocks, 0);
  }

  /** Turn the shape, in degrees. {@code tilt(90, 0, 0)} makes a circle stand. */
  public synchronized ParticleEffect tilt(double x, double y, double z) {
    tilt = Shape.rotation(x, y, z);
    return changed();
  }

  /** Turn the shape by this many degrees each time it is drawn. */
  public synchronized ParticleEffect spin(double degrees) {
    spin = Check.number("spin", degrees);
    return changed();
  }

  /** Turn the shape to where the entity or location looks. */
  public synchronized ParticleEffect facing(boolean facing) {
    this.facing = facing;
    return changed();
  }

  /** Draw only this many points of the shape each time, one after the other. 0 is all of it. */
  public synchronized ParticleEffect trace(int points) {
    trace = Check.atLeast("number of traced points", 0, points);
    return changed();
  }

  public ParticleEffect circle(Location location, double radius) {
    return shape(Shape.circle(radius)).spawn(location);
  }

  public ParticleEffect circle(Entity entity, double radius) {
    return shape(Shape.circle(radius)).spawn(entity);
  }

  public ParticleEffect sphere(Location location, double radius) {
    return shape(Shape.sphere(radius)).spawn(location);
  }

  public ParticleEffect sphere(Entity entity, double radius) {
    return shape(Shape.sphere(radius)).spawn(entity);
  }

  public ParticleEffect cube(Location location, double size) {
    return shape(Shape.cube(size)).spawn(location);
  }

  public ParticleEffect cube(Entity entity, double size) {
    return shape(Shape.cube(size)).spawn(entity);
  }

  public ParticleEffect helix(Location location, double radius, double height) {
    return shape(Shape.helix(radius, height)).spawn(location);
  }

  public ParticleEffect helix(Entity entity, double radius, double height) {
    return shape(Shape.helix(radius, height)).spawn(entity);
  }

  public ParticleEffect spiral(Location location, double radius) {
    return shape(Shape.spiral(radius)).spawn(location);
  }

  public ParticleEffect spiral(Entity entity, double radius) {
    return shape(Shape.spiral(radius)).spawn(entity);
  }

  /** A line between two places. Call it again to move the line of a running effect. */
  public ParticleEffect line(Location from, Location to) {
    Location start = place(from);
    Location end = place(to);
    if (!start.getWorld().equals(end.getWorld())) {
      throw new IllegalArgumentException("A particle line cannot go to another world");
    }
    Shape line =
        Shape.line(end.getX() - start.getX(), end.getY() - start.getY(), end.getZ() - start.getZ());
    synchronized (this) {
      return shape(line).spawn(start);
    }
  }

  // ==========================================
  // Who sees it
  // ==========================================

  /** Only players within this many blocks. More than 32 also shows it to players that far away. */
  public synchronized ParticleEffect viewers(int blocks) {
    viewDistance = Check.atLeast("view distance", 1, blocks);
    return changed();
  }

  /** Only these players. */
  public ParticleEffect viewers(Player... players) {
    return viewers(Arrays.asList(Check.given("viewers", players)));
  }

  public synchronized ParticleEffect viewers(Collection<? extends Player> players) {
    for (Player player : Check.given("viewers", players)) {
      Check.given("viewer", player);
    }
    viewers = List.copyOf(players);
    return changed();
  }

  /** Only players this is true for. It is asked each time. */
  public synchronized ParticleEffect visibleTo(Predicate<Player> condition) {
    visibleTo = Check.given("condition", condition);
    return changed();
  }

  /** Everyone again. */
  public synchronized ParticleEffect everyone() {
    viewDistance = 0;
    viewers = null;
    visibleTo = null;
    return changed();
  }

  /** Show it from far away and to players who turned particles down. */
  public synchronized ParticleEffect force(boolean force) {
    this.force = force;
    return changed();
  }

  // ==========================================
  // Showing and running
  // ==========================================

  /** Show it here: once, or until it ends if it has an interval or a duration. */
  public ParticleEffect spawn(Location location) {
    return show(place(location));
  }

  /** Show it at an entity or player, and stay with them while it runs. */
  public ParticleEffect spawn(Entity entity) {
    return show(Check.given("entity", entity));
  }

  /** Go on at another place. Does nothing if the effect has ended. */
  public synchronized ParticleEffect moveTo(Location location) {
    Location to = place(location);
    return state == State.ENDED ? this : show(to);
  }

  /** Stay with this entity or player. Repeats until it is removed or they are gone. */
  public synchronized ParticleEffect follow(Entity entity) {
    Check.given("entity", entity);
    if (state == State.ENDED) {
      return this;
    }
    if (interval == 0) {
      interval = checkInterval(DEFAULT_INTERVAL);
    }
    return show(entity);
  }

  /** Show it again after this many ticks, until it ends. */
  public synchronized ParticleEffect every(int ticks) {
    interval = checkInterval(Check.atLeast("interval", 1, ticks));
    if (state == State.RUNNING) {
      schedule(interval);
    } else if (state == State.SHOWN) {
      start(interval);
    }
    return this;
  }

  /** End after this many ticks. 0 is never. Shows it every 2 ticks if there is no interval. */
  public synchronized ParticleEffect duration(int ticks) {
    duration = Check.atLeast("duration", 0, ticks);
    return interval == 0 && ticks > 0 ? every(DEFAULT_INTERVAL) : this;
  }

  private int checkInterval(int ticks) {
    if (!owner.canRepeat()) {
      throw new IllegalStateException(
          "Only effects of a script can repeat. Use particle(...) of Script, or a field of type"
              + " ParticleHelper");
    }
    return ticks;
  }

  /** A name, to find or remove it later. Starting another effect with this name replaces it. */
  public synchronized ParticleEffect name(String name) {
    String old = this.name;
    this.name = Check.given("name", name);
    if (state == State.RUNNING) {
      owner.renamed(this, old, name);
    }
    return this;
  }

  /** Run this before every drawing, e.g. to change the size over time. */
  public synchronized ParticleEffect each(Consumer<ParticleEffect> action) {
    each = Check.given("action", action);
    return this;
  }

  /** Run this when it ends or is removed, but not when the script unloads. */
  public synchronized ParticleEffect onEnd(Runnable action) {
    onEnd = Check.given("action", action);
    return this;
  }

  /** Show nothing until {@link #resume()}. The time of the duration stops as well. */
  public synchronized ParticleEffect pause() {
    paused = true;
    return this;
  }

  public synchronized ParticleEffect resume() {
    paused = false;
    return this;
  }

  /** End it. Particles that players already see fade by themselves. */
  public void remove() {
    end(true);
  }

  /** A new effect with the same settings that is not shown yet. */
  public synchronized ParticleEffect copy() {
    try {
      ParticleEffect copy = (ParticleEffect) clone();
      copy.state = State.NEW;
      copy.target = null;
      copy.task = null;
      copy.name = null;
      copy.paused = false;
      copy.replaced = false;
      copy.elapsed = 0;
      copy.runs = 0;
      return copy;
    } catch (CloneNotSupportedException e) {
      throw new AssertionError(e);
    }
  }

  public synchronized boolean isRunning() {
    return state == State.RUNNING && !replaced;
  }

  /**
   * Stop drawing; the next tick ends it. Without a lock, because two effects may do this at once.
   */
  void replace() {
    replaced = true;
  }

  public synchronized boolean isPaused() {
    return paused;
  }

  public synchronized String name() {
    return name;
  }

  /** How often it was drawn. */
  public synchronized long runs() {
    return runs;
  }

  /** The entity it is at, or null. */
  public synchronized Entity entity() {
    return target instanceof Entity entity ? entity : null;
  }

  private static Location place(Location location) {
    Check.given("location", location);
    if (!location.isWorldLoaded() || location.getWorld() == null) {
      throw new IllegalArgumentException("The location of a particle needs a loaded world");
    }
    Check.number("location", location.getX() + location.getY() + location.getZ());
    return location.clone();
  }

  private synchronized ParticleEffect show(Object where) {
    plan(); // mistakes are thrown here, where the script can be seen in the error
    if (type.missing()) {
      owner.warnMissing(type.name());
    }
    Object before = target;
    target = where;
    if (state == State.RUNNING) {
      if (ServerUtil.isFolia() && !sameRegion(before, where)) {
        schedule(interval);
      }
      return this;
    }
    elapsed = 0;
    runs = 0;
    replaced = false;
    if (interval == 0) {
      state = State.SHOWN;
      owner.runAt(where, this::drawOnce);
    } else {
      start(1);
    }
    return this;
  }

  private static boolean sameRegion(Object a, Object b) {
    if (a instanceof Location x && b instanceof Location y) {
      return x.getWorld().equals(y.getWorld())
          && x.getBlockX() >> 4 == y.getBlockX() >> 4
          && x.getBlockZ() >> 4 == y.getBlockZ() >> 4;
    }
    return a == b;
  }

  private void start(int delay) {
    if (!owner.started(this, name)) {
      state = State.ENDED; // the script is unloading
      return;
    }
    state = State.RUNNING;
    schedule(delay);
  }

  private void schedule(int delay) {
    if (task != null) {
      task.cancel();
    }
    task = owner.repeatAt(target, this::tick, this::remove, delay, interval);
  }

  private void drawOnce() {
    Object where;
    synchronized (this) {
      where = target;
    }
    if (where instanceof Location location
        ? location.isWorldLoaded()
        : !gone((Entity) where) && !((Entity) where).isDead()) {
      draw(where);
    }
  }

  private static boolean gone(Entity entity) {
    // A dead player comes back, a player who left does not
    return entity instanceof Player player ? !player.isOnline() : !entity.isValid();
  }

  private void tick() {
    Consumer<ParticleEffect> before;
    synchronized (this) {
      if (state != State.RUNNING) {
        return;
      }
      boolean over = replaced || isGone() || duration > 0 && elapsed >= duration;
      if (paused && !over) {
        return;
      }
      before = over ? null : each != null ? each : effect -> {};
      elapsed += interval;
    }
    if (before == null) {
      remove();
      return;
    }
    try {
      before.accept(this);
      Object where;
      synchronized (this) {
        if (state != State.RUNNING || paused) {
          return;
        }
        where = target;
      }
      if (!(where instanceof Entity entity) || !entity.isDead()) {
        draw(where);
      }
    } catch (Throwable e) {
      // Once, not every tick
      owner.failed(e);
      remove();
    }
  }

  private synchronized boolean isGone() {
    return target instanceof Location location ? !location.isWorldLoaded() : gone((Entity) target);
  }

  /** Called by the owner with false when the script unloads. */
  void end(boolean tell) {
    Runnable action;
    synchronized (this) {
      if (state != State.RUNNING) {
        if (state != State.ENDED) {
          state = State.ENDED;
        }
        return;
      }
      state = State.ENDED;
      if (task != null) {
        task.cancel();
        task = null;
      }
      action = tell ? onEnd : null;
    }
    owner.ended(this);
    if (action != null) {
      try {
        action.run();
      } catch (Throwable e) {
        owner.failed(e);
      }
    }
  }

  // ==========================================
  // Drawing
  // ==========================================

  /** Settings that do not change while a frame is drawn. */
  private record Plan(
      ParticleType type,
      int count,
      double[] spread,
      double[] speed,
      double[] direction,
      double outward,
      Object data,
      Object[] rainbow,
      Object randomization,
      boolean force,
      double[] points,
      double reach) {}

  private synchronized Plan plan() {
    if (plan == null) {
      plan = createPlan();
    }
    return plan;
  }

  private Plan createPlan() {
    double[] points = shape == null ? null : shape.points(gap);
    double reach = 0;
    for (int i = 0; points != null && i < points.length; i += 3) {
      reach =
          Math.max(
              reach,
              points[i] * points[i]
                  + points[i + 1] * points[i + 1]
                  + points[i + 2] * points[i + 2]);
    }
    boolean far = force || viewDistance > SEEN;
    if (type.missing()) {
      return new Plan(
          type, count, null, null, null, 0, null, null, null, far, points, Math.sqrt(reach));
    }

    boolean plain = true; // the direction is a direction, not a size or note
    double[] fly = direction;
    double[] fast = speed;
    if (note != null && type.has(Option.NOTE)) {
      plain = false;
      fly = new double[] {note / 24.0, 0, 0};
      fast = null;
    } else if (size != null && type.scaled()) {
      plain = false;
      fly = new double[] {type.name().equals("explosion") ? 2 - size : 2 - 2 * size, 0, 0};
      fast = null;
    }
    if (fly != null && fast != null) {
      fly = new double[] {fly[0] * fast[0], fly[1] * fast[1], fly[2] * fast[2]};
    }
    if (fast == null) {
      double normal = type.defaultSpeed();
      fast = new double[] {normal, normal, normal};
    }

    Object fixed = null;
    Object[] colors = null;
    if (type.data() != null && !needsPlace()) {
      if (rainbow && type.has(Option.COLOR)) {
        colors = new Object[64];
        for (int i = 0; i < colors.length; i++) {
          colors[i] = createData(null, ParticleColors.rainbow(i / 64.0));
        }
      } else {
        fixed = createData(null, color);
      }
    }
    return new Plan(
        fade != null && type.data() == Particle.DustOptions.class
            ? ParticleType.of(Particle.DUST_COLOR_TRANSITION)
            : type,
        count,
        spread,
        fast,
        fly,
        plain ? outward : 0,
        fixed,
        colors,
        randomization,
        far,
        points,
        Math.sqrt(reach));
  }

  /** Trail and vibration data contain a place, which may move. */
  private boolean needsPlace() {
    return data == null && type.has(Option.TARGET);
  }

  private synchronized Object createData(Location at, Color paint) {
    if (data != null) {
      return data;
    }
    Class<?> needed = type.data();
    Color tint = paint == null ? Color.WHITE : paint;
    if (alpha >= 0) {
      tint = tint.setAlpha(alpha);
    }
    if (needed == Particle.DustOptions.class || needed == Particle.DustTransition.class) {
      float dust = size == null ? 1 : (float) Math.max(0.01, Math.min(4, size));
      if (fade != null || needed == Particle.DustTransition.class) {
        return new Particle.DustTransition(tint, fade == null ? tint : fade, dust);
      }
      return new Particle.DustOptions(tint, dust);
    }
    if (needed == Color.class) {
      return tint;
    }
    if (needed == BlockData.class) {
      return block != null ? block : Material.STONE.createBlockData();
    }
    if (needed == ItemStack.class) {
      return item != null ? item : new ItemStack(Material.STONE);
    }
    if (needed == Particle.Spell.class) {
      return new Particle.Spell(tint, power);
    }
    if (needed == Integer.class) {
      return delay;
    }
    if (needed == Float.class) {
      return switch (type.name()) {
        case "sculk_charge" -> (float) Math.toRadians(angle);
        case "current_down" -> radius;
        case "bubble_column_up" -> chance;
        default -> power;
      };
    }
    if (needed == Vibration.class) {
      Vibration.Destination destination =
          aim instanceof Entity entity
              ? new Vibration.Destination.EntityDestination(entity)
              : new Vibration.Destination.BlockDestination(aimAt(at));
      return new Vibration(destination, time);
    }
    if (needed == Particle.Trail.class) {
      return new Particle.Trail(aimAt(at), tint, time);
    }
    if (type.geyser("Geyser")) {
      return create(needed, new Class<?>[] {int.class}, water);
    }
    if (type.geyser("GeyserBase")) {
      return create(needed, new Class<?>[] {int.class, float.class}, water, burst);
    }
    throw new IllegalArgumentException(
        "The particle '"
            + type.name()
            + "' needs data(...) with "
            + needed.getName().replace('$', '.'));
  }

  private Location aimAt(Location at) {
    if (aim instanceof Entity entity) {
      return entity.getLocation().add(0, entity.getHeight() / 2, 0);
    }
    return aim instanceof Location location ? location : at.clone().add(0, 3, 0);
  }

  private static Object create(Class<?> type, Class<?>[] parameters, Object... values) {
    try {
      return type.getConstructor(parameters).newInstance(values);
    } catch (InvocationTargetException e) {
      throw new IllegalArgumentException(e.getCause().getMessage(), e.getCause());
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("This server has an unknown " + type.getName(), e);
    }
  }

  private void draw(Object where) {
    Plan now;
    double[] move;
    double[] turn;
    double turned;
    int part;
    long run;
    int distance;
    List<Player> only;
    Predicate<Player> condition;
    boolean look;
    synchronized (this) {
      now = plan();
      run = runs++;
      move = shift;
      turn = tilt;
      turned = Math.toRadians(spin * run);
      part = trace;
      distance = viewDistance;
      only = viewers;
      condition = visibleTo;
      look = facing;
    }
    if (now.type.missing()) {
      return;
    }

    Location center = where instanceof Entity entity ? entity.getLocation() : (Location) where;
    World world = center.getWorld();
    double x = center.getX();
    double y = center.getY();
    double z = center.getZ();
    double[] spread = now.spread;
    if (move != null) {
      x += move[0];
      y += move[1];
      z += move[2];
    } else if (now.points == null && where instanceof Entity entity) {
      y += entity.getHeight() / 2; // the body, not the feet
    }
    if (spread == null) {
      // A single point inside a body would be hidden by it
      spread =
          now.points == null && where instanceof Entity entity
              ? new double[] {entity.getWidth() / 2, entity.getHeight() / 4, entity.getWidth() / 2}
              : new double[3];
    }

    double seen = distance > 0 ? distance : now.force ? SEEN_FORCED : SEEN;
    List<Player> receivers = receivers(world, x, y, z, seen + now.reach, only, condition);
    if (receivers.isEmpty()) {
      return;
    }

    double[] points = now.points == null ? new double[3] : now.points;
    int total = points.length / 3;
    int amount = part > 0 ? Math.min(part, total) : total;
    if (!owner.allow((int) Math.min(Integer.MAX_VALUE, (long) amount * now.count))) {
      return;
    }

    if (look) {
      turned -= Math.toRadians(center.getYaw());
    }
    double sin = Math.sin(turned);
    double cos = Math.cos(turned);
    Object data = now.data;
    boolean placed = now.rainbow == null && data == null && now.type.data() != null;
    if (placed) {
      Color paint;
      synchronized (this) {
        paint = rainbow ? ParticleColors.rainbow(run / 64.0) : color;
      }
      data = createData(new Location(world, x, y, z), paint);
    }

    double[] point = new double[3];
    for (int n = 0; n < amount; n++) {
      int index = part > 0 ? (int) ((run * part + n) % total) : n;
      int i = index * 3;
      if (turn != null) {
        Shape.turn(turn, points[i], points[i + 1], points[i + 2], point, 0);
      } else {
        point[0] = points[i];
        point[1] = points[i + 1];
        point[2] = points[i + 2];
      }
      double px = point[0] * cos + point[2] * sin;
      double py = point[1];
      double pz = point[2] * cos - point[0] * sin;
      if (now.rainbow != null) {
        data = now.rainbow[(int) ((index * 64L / total + run) % 64)];
      }
      show(now, world, receivers, x, y, z, px, py, pz, spread, data);
    }
  }

  private static void show(
      Plan plan,
      World world,
      List<Player> receivers,
      double x,
      double y,
      double z,
      double px,
      double py,
      double pz,
      double[] spread,
      Object data) {
    Particle particle = plan.type.particle();
    if (plan.direction == null && plan.outward == 0) {
      ParticleSender.send(
          world,
          particle,
          receivers,
          x + px,
          y + py,
          z + pz,
          plan.count,
          spread[0],
          spread[1],
          spread[2],
          plan.speed[0],
          plan.speed[1],
          plan.speed[2],
          data,
          plan.force,
          plan.randomization);
      return;
    }
    double dx = plan.direction == null ? 0 : plan.direction[0];
    double dy = plan.direction == null ? 0 : plan.direction[1];
    double dz = plan.direction == null ? 0 : plan.direction[2];
    double length = Math.sqrt(px * px + py * py + pz * pz);
    if (plan.outward != 0 && length > 0) {
      dx += px / length * plan.outward;
      dy += py / length * plan.outward;
      dz += pz / length * plan.outward;
    }
    // With a count of 0 the client gets one particle and this exact direction
    ThreadLocalRandom random = ThreadLocalRandom.current();
    for (int i = 0; i < plan.count; i++) {
      ParticleSender.send(
          world,
          particle,
          receivers,
          x + px + (spread[0] == 0 ? 0 : random.nextGaussian() * spread[0]),
          y + py + (spread[1] == 0 ? 0 : random.nextGaussian() * spread[1]),
          z + pz + (spread[2] == 0 ? 0 : random.nextGaussian() * spread[2]),
          0,
          dx,
          dy,
          dz,
          1,
          1,
          1,
          data,
          plan.force,
          plan.randomization);
    }
  }

  private static List<Player> receivers(
      World world,
      double x,
      double y,
      double z,
      double distance,
      List<Player> only,
      Predicate<Player> condition) {
    List<Player> receivers = new ArrayList<>();
    for (Player player : only != null ? only : world.getPlayers()) {
      if (!player.isOnline() || !world.equals(player.getWorld())) {
        continue;
      }
      double dx = player.getX() - x;
      double dy = player.getY() - y;
      double dz = player.getZ() - z;
      if (dx * dx + dy * dy + dz * dz <= distance * distance
          && (condition == null || condition.test(player))) {
        receivers.add(player);
      }
    }
    return receivers;
  }

  @Override
  public synchronized String toString() {
    return "ParticleEffect["
        + (name == null ? "" : name + ": ")
        + type.name()
        + ", "
        + state.name().toLowerCase(Locale.ROOT)
        + "]";
  }
}
