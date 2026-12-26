package dev.mukulx.javaskript.api.particle;

import dev.mukulx.javaskript.api.particle.ParticleType.Option;
import java.util.Locale;
import java.util.function.DoubleFunction;
import org.bukkit.Color;
import org.bukkit.Material;

/**
 * The short form of an effect: the name, then options in any order, e.g. {@code dust red size:2
 * count:20}. It fits into a config as well.
 */
final class ParticleText {

  private static final String OPTIONS =
      "count, spread, speed, direction, rise, outward, random, color, fade, alpha, rainbow, size,"
          + " block, item, power, angle, delay, time, water, burst, radius, chance, note, up, shift,"
          + " tilt, spin, facing, trace, gap, viewers, force, every, duration, name, orelse, circle,"
          + " disc, sphere, cube, box, polygon, star, heart, helix, spiral, line";

  private ParticleText() {}

  static ParticleEffect parse(ParticleHelper owner, String text) {
    String[] words = Check.given("name", text).trim().split("\\s+");
    ParticleType type = ParticleType.parse(words[0]);
    ParticleEffect effect = new ParticleEffect(owner, type);
    boolean colored = false;
    for (int i = 1; i < words.length; i++) {
      String word = words[i];
      int colon = word.indexOf(':');
      try {
        if (colon > 0 && !word.startsWith("minecraft:")) {
          String key = word.substring(0, colon).toLowerCase(Locale.ROOT);
          option(effect, key, word.substring(colon + 1));
          colored |= key.equals("color");
        } else {
          colored |= word(effect, type, word, colored);
        }
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("'" + word + "' in '" + text + "' needs a number", e);
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException(e.getMessage() + " (in '" + text + "')", e);
      }
    }
    return effect;
  }

  /**
   * An option without a name: what it means is clear from the particle.
   *
   * @return true if it was a color
   */
  private static boolean word(
      ParticleEffect effect, ParticleType type, String word, boolean colored) {
    switch (word.toLowerCase(Locale.ROOT)) {
      case "rainbow" -> {
        effect.rainbow();
        return true;
      }
      case "force" -> {
        effect.force(true);
        return false;
      }
      case "facing" -> {
        effect.facing(true);
        return false;
      }
      default -> {}
    }
    if (word.matches("\\d+")) {
      effect.count(Integer.parseInt(word));
      return false;
    }
    if (type.has(Option.BLOCK) || type.has(Option.ITEM)) {
      material(effect, type, word);
      return false;
    }
    Color color = ParticleColors.find(word);
    if (color != null) {
      if (colored) {
        effect.fade(color);
      } else {
        effect.color(color);
      }
      return true;
    }
    if (type.missing() && Material.matchMaterial(word) != null) {
      return false;
    }
    throw new IllegalArgumentException(
        "'" + word + "' is not a color or an option. Options: " + OPTIONS);
  }

  private static void material(ParticleEffect effect, ParticleType type, String word) {
    boolean block = type.has(Option.BLOCK);
    Material material = ParticleType.material(word, block);
    if (block) {
      effect.block(material);
    } else {
      effect.item(material);
    }
  }

  private static void option(ParticleEffect effect, String key, String value) {
    switch (key) {
      case "count" -> effect.count(Integer.parseInt(value));
      case "spread" -> {
        double[] n = sides(value);
        effect.spread(n[0], n[1], n[2]);
      }
      case "speed" -> {
        double[] n = sides(value);
        effect.speed(n[0], n[1], n[2]);
      }
      case "direction" -> {
        double[] n = numbers(value, 3, 3);
        effect.direction(n[0], n[1], n[2]);
      }
      case "rise" -> effect.rise(number(value));
      case "outward" -> effect.outward(number(value));
      case "random", "randomization" -> effect.randomization(value);
      case "color" -> effect.color(value);
      case "fade" -> effect.fade(value);
      case "alpha" -> effect.alpha(number(value));
      case "size", "scale" -> effect.size(number(value));
      case "block" -> effect.block(ParticleType.material(value, true));
      case "item" -> effect.item(ParticleType.material(value, false));
      case "power" -> effect.power(number(value));
      case "angle" -> effect.angle(number(value));
      case "delay" -> effect.delay(Integer.parseInt(value));
      case "time" -> effect.time(Integer.parseInt(value));
      case "water" -> effect.water(Integer.parseInt(value));
      case "burst" -> effect.burst(number(value));
      case "radius" -> effect.radius(number(value));
      case "chance" -> effect.chance(number(value));
      case "note" -> effect.note(Integer.parseInt(value));
      case "up" -> effect.up(number(value));
      case "shift" -> {
        double[] n = numbers(value, 3, 3);
        effect.shift(n[0], n[1], n[2]);
      }
      case "tilt" -> {
        double[] n = numbers(value, 3, 3);
        effect.tilt(n[0], n[1], n[2]);
      }
      case "spin" -> effect.spin(number(value));
      case "facing" -> effect.facing(Boolean.parseBoolean(value));
      case "trace" -> effect.trace(Integer.parseInt(value));
      case "gap" -> effect.gap(number(value));
      case "viewers" -> effect.viewers(Integer.parseInt(value));
      case "force" -> effect.force(Boolean.parseBoolean(value));
      case "every" -> effect.every(Integer.parseInt(value));
      case "duration" -> effect.duration(Integer.parseInt(value));
      case "name" -> effect.name(value);
      case "orelse" -> effect.orElse(value);
      case "circle" -> shape(effect, value, Shape::circle);
      case "disc" -> shape(effect, value, Shape::disc);
      case "sphere" -> shape(effect, value, Shape::sphere);
      case "cube" -> shape(effect, value, Shape::cube);
      case "heart" -> shape(effect, value, Shape::heart);
      case "box" -> {
        double[] n = numbers(value, 3, 3);
        effect.shape(Shape.box(n[0], n[1], n[2]));
      }
      case "line" -> {
        double[] n = numbers(value, 3, 3);
        effect.shape(Shape.line(n[0], n[1], n[2]));
      }
      case "polygon" -> {
        double[] n = numbers(value, 2, 2);
        effect.shape(Shape.polygon((int) n[0], n[1]));
      }
      case "star" -> {
        double[] n = numbers(value, 2, 2);
        effect.shape(Shape.star((int) n[0], n[1]));
      }
      case "helix" -> {
        double[] n = numbers(value, 2, 3);
        effect.shape(n.length == 3 ? Shape.helix(n[0], n[1], n[2]) : Shape.helix(n[0], n[1]));
      }
      case "spiral" -> {
        double[] n = numbers(value, 1, 2);
        effect.shape(n.length == 2 ? Shape.spiral(n[0], n[1]) : Shape.spiral(n[0]));
      }
      default ->
          throw new IllegalArgumentException(
              "There is no particle option '" + key + "'. Options: " + OPTIONS);
    }
  }

  private static void shape(ParticleEffect effect, String value, DoubleFunction<Shape> shape) {
    effect.shape(shape.apply(number(value)));
  }

  private static double number(String text) {
    return Double.parseDouble(text);
  }

  /** One number for all sides, or x, y and z. */
  private static double[] sides(String text) {
    if (text.indexOf(',') < 0) {
      double all = number(text);
      return new double[] {all, all, all};
    }
    return numbers(text, 3, 3);
  }

  private static double[] numbers(String text, int least, int most) {
    String[] parts = text.split(",", -1);
    if (parts.length < least || parts.length > most) {
      throw new IllegalArgumentException(
          "'"
              + text
              + "' should be "
              + (least == most ? least : least + " to " + most)
              + " numbers with commas, like 1,2,3");
    }
    double[] numbers = new double[parts.length];
    for (int i = 0; i < parts.length; i++) {
      numbers[i] = number(parts[i]);
    }
    return numbers;
  }
}
