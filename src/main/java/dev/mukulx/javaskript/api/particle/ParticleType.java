package dev.mukulx.javaskript.api.particle;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

/**
 * A particle by name. The particles and what they need are read from the running server, so new
 * ones work without an update; {@code particle} is null if this Minecraft version does not have it.
 */
record ParticleType(String name, Particle particle, Class<?> data) {

  /** What only some particles have. */
  enum Option {
    COLOR("color"),
    FADE("second color"),
    SIZE("size"),
    BLOCK("block"),
    ITEM("item"),
    POWER("power"),
    ANGLE("angle"),
    DELAY("delay"),
    TARGET("target"),
    TIME("travel time"),
    WATER("water"),
    BURST("burst"),
    RADIUS("radius"),
    CHANCE("chance"),
    NOTE("note");

    final String label;

    Option(String label) {
      this.label = label;
    }
  }

  private static final Map<String, ParticleType> TYPES = new TreeMap<>();

  /** Particles that some supported version does not have. Any other unknown name is a typo. */
  private static final Set<String> NOT_EVERYWHERE =
      Set.of(
          "item_snowball",
          "pause_mob_growth",
          "reset_mob_growth",
          "geyser",
          "geyser_base",
          "geyser_plume",
          "geyser_poof",
          "noxious_gas",
          "noxious_gas_cloud",
          "sulfur_bubbles",
          "sulfur_cube_goo",
          "orange_poplar_leaves",
          "red_poplar_leaves",
          "yellow_poplar_leaves",
          "freezing");

  /** Names from before Minecraft 1.20.5, as many guides still use them. */
  private static final Map<String, String> OLD_NAMES = new HashMap<>();

  static {
    for (Particle particle : Particle.values()) {
      Class<?> data = particle.getDataType();
      String name = particle.name().toLowerCase(Locale.ROOT);
      TYPES.put(name, new ParticleType(name, particle, data == Void.class ? null : data));
    }
    String old =
        "redstone=dust villager_happy=happy_villager villager_angry=angry_villager"
            + " smoke_normal=smoke smoke_large=large_smoke explosion_normal=poof"
            + " explosion_large=explosion explosion_huge=explosion_emitter"
            + " fireworks_spark=firework water_bubble=bubble water_splash=splash"
            + " water_wake=fishing suspended=underwater crit_magic=enchanted_hit spell=effect"
            + " spell_instant=instant_effect spell_mob=entity_effect spell_witch=witch"
            + " drip_water=dripping_water drip_lava=dripping_lava town_aura=mycelium"
            + " enchantment_table=enchant snowball=item_snowball slime=item_slime item_crack=item"
            + " block_crack=block block_dust=block water_drop=rain mob_appearance=elder_guardian"
            + " totem=totem_of_undying";
    for (String pair : old.split(" ")) {
      String[] names = pair.split("=");
      OLD_NAMES.put(names[0], names[1]);
    }
  }

  static Collection<ParticleType> all() {
    return TYPES.values();
  }

  static ParticleType of(Particle particle) {
    return TYPES.get(Check.given("type", particle).name().toLowerCase(Locale.ROOT));
  }

  /** The particle, a missing one, or null if no version has it. */
  static ParticleType find(String text) {
    String name = Check.given("name", text).trim().toLowerCase(Locale.ROOT);
    if (name.startsWith("minecraft:")) {
      name = name.substring("minecraft:".length());
    }
    name = name.replace('-', '_').replace(' ', '_');
    ParticleType type = TYPES.get(name);
    if (type == null && OLD_NAMES.containsKey(name)) {
      name = OLD_NAMES.get(name);
      type = TYPES.get(name);
    }
    return type == null && NOT_EVERYWHERE.contains(name)
        ? new ParticleType(name, null, null)
        : type;
  }

  static ParticleType parse(String text) {
    ParticleType type = find(text);
    if (type != null) {
      return type;
    }
    String name = text.trim().toLowerCase(Locale.ROOT);
    String close = null;
    int best = Math.max(2, name.length() / 3) + 1;
    for (String known : TYPES.keySet()) {
      int distance = distance(name, known);
      if (distance < best) {
        best = distance;
        close = known;
      }
    }
    throw new IllegalArgumentException(
        "There is no particle '"
            + text
            + "'."
            + (close != null ? " Did you mean '" + close + "'?" : ""));
  }

  private static int distance(String a, String b) {
    int[] row = new int[b.length() + 1];
    for (int j = 0; j < row.length; j++) {
      row[j] = j;
    }
    for (int i = 1; i <= a.length(); i++) {
      int diagonal = row[0];
      row[0] = i;
      for (int j = 1; j < row.length; j++) {
        int replaced = diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
        diagonal = row[j];
        row[j] = Math.min(replaced, Math.min(row[j], row[j - 1]) + 1);
      }
    }
    return row[b.length()];
  }

  boolean missing() {
    return particle == null;
  }

  /** Its size is not part of the data, but hidden in the direction. */
  boolean scaled() {
    return name.equals("sweep_attack") || name.equals("explosion");
  }

  /** These fly to the place instead of away from it, and stand still without a speed. */
  double defaultSpeed() {
    return switch (name) {
      case "portal", "enchant", "nautilus", "vault_connection", "ominous_spawning", "note" -> 1;
      default -> 0;
    };
  }

  /** By name, because the class only exists on 26.2 and newer. */
  boolean geyser(String simpleName) {
    return data != null && data.getName().equals("org.bukkit.Particle$" + simpleName);
  }

  private boolean dust() {
    return data == Particle.DustOptions.class || data == Particle.DustTransition.class;
  }

  boolean has(Option option) {
    return switch (option) {
      case COLOR ->
          dust()
              || data == Color.class
              || data == Particle.Spell.class
              || data == Particle.Trail.class;
      case FADE -> dust();
      case SIZE -> dust() || scaled();
      case BLOCK -> data == BlockData.class;
      case ITEM -> data == ItemStack.class;
      case POWER -> data == Particle.Spell.class || name.equals("dragon_breath");
      case ANGLE -> name.equals("sculk_charge");
      case DELAY -> name.equals("shriek");
      case TARGET, TIME -> data == Vibration.class || data == Particle.Trail.class;
      case WATER -> geyser("Geyser") || geyser("GeyserBase");
      case BURST -> geyser("GeyserBase");
      case RADIUS -> name.equals("current_down");
      case CHANCE -> name.equals("bubble_column_up");
      case NOTE -> name.equals("note");
    };
  }

  IllegalArgumentException lacks(Option option) {
    List<String> others =
        all().stream().filter(t -> t.has(option)).map(ParticleType::name).toList();
    return new IllegalArgumentException(
        "The particle '"
            + name
            + "' has no "
            + option.label
            + "."
            + (others.isEmpty()
                ? ""
                : " These have one: " + others.stream().collect(Collectors.joining(", "))));
  }

  static Material material(String text, boolean block) {
    Material material = Material.matchMaterial(Check.given(block ? "block" : "item", text));
    if (material == null) {
      throw new IllegalArgumentException("There is no block or item '" + text + "'");
    }
    return material;
  }
}
