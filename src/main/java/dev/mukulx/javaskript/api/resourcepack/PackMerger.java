package dev.mukulx.javaskript.api.resourcepack;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.mukulx.javaskript.api.resourcepack.PackConflict.Reason;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Makes one pack out of several. Files that hold lists (languages, sounds, fonts, atlases) are
 * combined; for any other file that differs one pack wins, which is reported as a conflict.
 */
final class PackMerger {

  static final String EFFECTS_ID = "javaskript:text-effects";
  static final String TEXT_SHADERS = "text-shaders";

  private static final String META = "pack.mcmeta";
  private static final Pattern COMBINED =
      Pattern.compile("assets/[^/]+/(sounds\\.json|(lang|font|atlases)/.+\\.json)");
  private static final Gson GSON = new Gson();

  /** One pack to merge. */
  record Part(String id, int priority, Map<String, byte[]> files, List<TextEffect> effects) {}

  record Result(Map<String, byte[]> files, List<PackConflict> conflicts) {}

  private record Overlay(String directory, JsonObject entry) {}

  private record Range(long first, long last) {
    boolean contains(long format) {
      return format >= first && format <= last;
    }
  }

  private record Variant(Part part, String file, Range range, int order) {}

  private final List<Part> parts;
  private final Map<String, String> choices;
  private final boolean leaveOutTies;
  private final Map<String, byte[]> files = new TreeMap<>();
  private final Map<String, PackConflict> conflicts = new TreeMap<>();
  private final List<Overlay> overlays = new ArrayList<>();
  private final Set<String> usedDirectories = new HashSet<>();
  private final Set<String> reservedDirectories = new HashSet<>();
  private final Map<String, Map<List<JsonObject>, String>> overlayNames = new HashMap<>();
  private final Map<Range, String> generatedDirectories = new HashMap<>();

  private PackMerger(List<Part> parts, Map<String, String> choices, boolean leaveOutTies) {
    this.parts = parts;
    this.choices = choices;
    this.leaveOutTies = leaveOutTies;
  }

  /**
   * @param parts the packs, lowest priority first
   * @param choices the id of the pack to use by conflicting file
   * @param leaveOutTies use no pack's file, instead of the last one's, when priorities are equal
   */
  static Result merge(List<Part> parts, Map<String, String> choices, boolean leaveOutTies) {
    PackMerger merger =
        new PackMerger(parts.stream().map(PackMerger::copy).toList(), choices, leaveOutTies);
    merger.run();
    return new Result(merger.files, List.copyOf(merger.conflicts.values()));
  }

  private static Part copy(Part part) {
    return new Part(part.id(), part.priority(), new TreeMap<>(part.files()), part.effects());
  }

  private void run() {
    List<JsonObject> metas = new ArrayList<>();
    // Generated names must not overwrite original folders, including ones in later packs.
    for (Part part : parts) {
      part.files().keySet().forEach(file -> reservedDirectories.add(file.split("/", 2)[0]));
    }
    TextShaders.VERSIONS.forEach(version -> usedDirectories.add(version.directory()));
    for (Part part : parts) {
      byte[] meta = part.files().remove(META);
      JsonObject json = meta != null ? parse(meta) : null;
      if (json != null) {
        metas.add(json);
        addOverlays(part, json);
      }
    }
    List<TextEffect> effects = chooseEffects();
    effects = chooseTextShaders(effects);
    dropOverriddenOverlays();
    resolveOverlappingOverlays();

    Map<String, List<Part>> owners = new TreeMap<>();
    for (Part part : parts) {
      part.files()
          .keySet()
          .forEach(f -> owners.computeIfAbsent(f, k -> new ArrayList<>()).add(part));
    }
    owners.forEach(this::mergeFile);
    if (!effects.isEmpty()) {
      addEffects(effects);
    }
    if (!files.isEmpty()) {
      files.put(META, meta(metas, !effects.isEmpty()));
    }
  }

  // ── Who wins ───────────────────────────────────────────

  /** Pick one of several packs that disagree and remember the conflict. Null means none. */
  private Part resolve(String file, List<Part> contenders) {
    return resolve(file, file, contenders);
  }

  /** A precise key/range choice takes precedence over an older choice for the whole file. */
  private Part resolve(String conflict, String file, List<Part> contenders) {
    Part top = contenders.getLast();
    Reason reason = Reason.PRIORITY;
    String choice = choices.getOrDefault(conflict, choices.get(file));
    Part chosen = contenders.stream().filter(p -> p.id().equals(choice)).findFirst().orElse(null);
    if (chosen != null) {
      top = chosen;
      reason = Reason.CHOICE;
    } else if (contenders.get(contenders.size() - 2).priority() == top.priority()) {
      reason = leaveOutTies ? Reason.LEFT_OUT : Reason.TIE;
      top = leaveOutTies ? null : top;
    }
    conflicts.put(
        conflict,
        new PackConflict(
            conflict,
            contenders.stream().map(Part::id).toList(),
            top != null ? top.id() : null,
            reason));
    return top;
  }

  private void mergeFile(String file, List<Part> contenders) {
    byte[] first = contenders.getFirst().files().get(file);
    if (contenders.stream().allMatch(p -> Arrays.equals(first, p.files().get(file)))) {
      files.put(file, first);
      return;
    }
    if (file.equals("pack.png")) {
      files.put(file, contenders.getLast().files().get(file));
      return;
    }
    if (COMBINED.matcher(withoutOverlay(file)).matches()) {
      byte[] combined = combine(file, contenders);
      if (combined != null) {
        files.put(file, combined);
        return;
      }
    }
    Part winner = resolve(file, contenders);
    if (winner != null) {
      files.put(file, winner.files().get(file));
    }
  }

  // ── Files that hold lists ──────────────────────────────

  /** The combined file, or null if one of them is not valid. */
  private byte[] combine(String file, List<Part> contenders) {
    Map<Part, JsonObject> jsons = new LinkedHashMap<>();
    for (Part part : contenders) {
      JsonObject json = parse(part.files().get(file));
      if (json == null) {
        return null;
      }
      jsons.put(part, json);
    }
    String list =
        file.contains("/font/") ? "providers" : file.contains("/atlases/") ? "sources" : null;
    return list != null
        ? combineLists(list, jsons.values())
        : GSON.toJson(combineEntries(file, jsons)).getBytes(StandardCharsets.UTF_8);
  }

  /** Higher priority first, because the game uses the first font provider that has a character. */
  private static byte[] combineLists(String list, Collection<JsonObject> jsons) {
    Set<JsonElement> all = new LinkedHashSet<>();
    JsonObject result = new JsonObject();
    for (JsonObject json : new ArrayList<>(jsons).reversed()) {
      for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
        if (!entry.getKey().equals(list) && !result.has(entry.getKey())) {
          result.add(entry.getKey(), entry.getValue());
        }
      }
      if (!(json.get(list) instanceof JsonArray entries)) {
        if (json.has(list)) {
          return null;
        }
        continue;
      }
      entries.forEach(all::add);
    }
    JsonArray entries = new JsonArray();
    all.forEach(entries::add);
    result.add(list, entries);
    return GSON.toJson(result).getBytes(StandardCharsets.UTF_8);
  }

  private JsonObject combineEntries(String file, Map<Part, JsonObject> jsons) {
    JsonObject result = new JsonObject();
    Set<String> clashing = new LinkedHashSet<>();
    for (JsonObject json : jsons.values()) {
      for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
        JsonElement old = result.get(entry.getKey());
        if (old != null && !old.equals(entry.getValue())) {
          clashing.add(entry.getKey());
        }
        result.add(entry.getKey(), entry.getValue());
      }
    }
    for (String key : clashing) {
      List<Part> contenders =
          jsons.entrySet().stream()
              .filter(e -> e.getValue().has(key))
              .map(Map.Entry::getKey)
              .toList();
      String conflict = file + "#" + URLEncoder.encode(key, StandardCharsets.UTF_8);
      Part winner = resolve(conflict, file, contenders);
      if (winner == null) {
        result.remove(key);
      } else {
        result.add(key, jsons.get(winner).get(key));
      }
    }
    return result;
  }

  // ── Overlays and pack.mcmeta ───────────────────────────

  /** Give each pack its own overlay folders, without overwriting other folders. */
  private void addOverlays(Part part, JsonObject meta) {
    if (!(meta.get("overlays") instanceof JsonObject section)
        || !(section.get("entries") instanceof JsonArray entries)) {
      return;
    }
    Map<String, List<JsonObject>> declarations = new LinkedHashMap<>();
    for (JsonElement element : entries) {
      if (element instanceof JsonObject entry
          && entry.has("directory")
          && entry.get("directory").isJsonPrimitive()) {
        String directory = entry.get("directory").getAsString();
        reservedDirectories.add(directory);
        declarations.computeIfAbsent(directory, key -> new ArrayList<>()).add(entry);
      }
    }
    Map<String, String> names = new LinkedHashMap<>();
    Set<String> added = new HashSet<>();
    declarations.forEach(
        (directory, group) -> {
          // Identical declarations can share a folder and merge JSON files just like base files.
          Map<List<JsonObject>, String> known =
              overlayNames.computeIfAbsent(directory, key -> new HashMap<>());
          String name = known.get(group);
          if (name == null) {
            name = uniqueDirectory(directory);
            known.put(List.copyOf(group), name);
            added.add(directory);
          }
          names.put(directory, name);
        });
    // Preserve the declaration order even when a folder appears more than once.
    for (JsonElement element : entries) {
      if (element instanceof JsonObject entry
          && entry.has("directory")
          && entry.get("directory").isJsonPrimitive()) {
        String directory = entry.get("directory").getAsString();
        if (added.contains(directory)) {
          JsonObject renamed = entry.deepCopy();
          renamed.addProperty("directory", names.get(directory));
          overlays.add(new Overlay(names.get(directory), renamed));
        }
      }
    }
    // Rewrite paths together, so an entry sharing a directory is not renamed twice.
    Map<String, byte[]> renamed = new TreeMap<>();
    part.files()
        .forEach(
            (file, bytes) -> {
              int slash = file.indexOf('/');
              String destination =
                  slash > 0
                      ? names.getOrDefault(file.substring(0, slash), file.substring(0, slash))
                          + file.substring(slash)
                      : file;
              renamed.put(destination, bytes);
            });
    part.files().clear();
    part.files().putAll(renamed);
  }

  private String uniqueDirectory(String directory) {
    String name = directory;
    if (usedDirectories.contains(name)) {
      for (int i = 2; usedDirectories.contains(name) || reservedDirectories.contains(name); i++) {
        name = directory + "_" + i;
      }
    }
    usedDirectories.add(name);
    return name;
  }

  /**
   * Different overlay folders can replace the same logical file at the same client format. Preserve
   * the original folders when their ordering already produces the right result; otherwise rewrite
   * only that resource into non-overlapping format ranges.
   */
  private void resolveOverlappingOverlays() {
    Map<String, List<Variant>> byPath = new TreeMap<>();
    Map<String, List<Integer>> directories = new HashMap<>();
    for (int i = 0; i < overlays.size(); i++) {
      directories.computeIfAbsent(overlays.get(i).directory(), key -> new ArrayList<>()).add(i);
    }
    for (Part part : parts) {
      for (String file : part.files().keySet()) {
        int slash = file.indexOf('/');
        if (slash < 0 || !directories.containsKey(file.substring(0, slash))) {
          continue;
        }
        String path = file.substring(slash + 1);
        if (COMBINED.matcher(path).matches()) {
          continue;
        }
        for (int order : directories.get(file.substring(0, slash))) {
          Range range = range(overlays.get(order).entry());
          if (range != null) {
            byPath
                .computeIfAbsent(path, key -> new ArrayList<>())
                .add(new Variant(part, file, range, order));
          }
        }
      }
    }
    byPath.forEach(this::resolveVariants);
  }

  private void resolveVariants(String path, List<Variant> variants) {
    if (variants.stream().map(v -> v.part().id()).distinct().count() < 2
        || variants.stream().map(Variant::file).distinct().count() < 2) {
      return;
    }
    TreeSet<Long> edges = new TreeSet<>();
    for (Variant variant : variants) {
      edges.add(variant.range().first());
      edges.add(variant.range().last() + 1);
    }
    List<Long> limits = List.copyOf(edges);
    Map<Range, Variant> selected = new LinkedHashMap<>();
    boolean rewrite = false;
    for (int i = 0; i + 1 < limits.size(); i++) {
      Range slice = new Range(limits.get(i), limits.get(i + 1) - 1);
      Map<String, Variant> active = new LinkedHashMap<>();
      for (Variant variant : variants) {
        if (variant.range().contains(slice.first())) {
          active.merge(variant.part().id(), variant, (a, b) -> a.order() > b.order() ? a : b);
        }
      }
      if (active.isEmpty()) {
        continue;
      }
      List<Variant> contenders = new ArrayList<>(active.values());
      Variant natural = contenders.getFirst();
      for (Variant variant : contenders) {
        if (variant.order() >= natural.order()) {
          natural = variant;
        }
      }
      Variant winner = natural;
      byte[] naturalBytes = bytes(natural);
      if (contenders.size() > 1
          && contenders.stream().anyMatch(v -> !Arrays.equals(bytes(v), naturalBytes))) {
        String conflict = path + "@" + label(slice.first()) + "-" + label(slice.last());
        Part choice = resolve(conflict, path, contenders.stream().map(Variant::part).toList());
        winner = choice == null ? null : active.get(choice.id());
      }
      if (winner != null) {
        selected.put(slice, winner);
      }
      rewrite |= winner == null || !Arrays.equals(bytes(winner), bytes(natural));
    }
    if (!rewrite) {
      return;
    }
    // Copy the winning bytes before removing the original files. Only this path is rewritten.
    Map<Range, byte[]> resolved = new LinkedHashMap<>();
    selected.forEach((range, variant) -> resolved.put(range, bytes(variant)));
    for (Variant variant : variants) {
      variant.part().files().remove(variant.file());
    }
    resolved.forEach(
        (range, data) -> {
          String name =
              generatedDirectories.computeIfAbsent(
                  range,
                  key -> {
                    String candidate = "js_overlay";
                    for (int i = 2;
                        reservedDirectories.contains(candidate)
                            || usedDirectories.contains(candidate);
                        i++) {
                      candidate = "js_overlay_" + i;
                    }
                    usedDirectories.add(candidate);
                    JsonObject entry = new JsonObject();
                    entry.addProperty("directory", candidate);
                    entry.add("min_format", formatValue(key.first(), false));
                    entry.add("max_format", formatValue(key.last(), true));
                    overlays.add(new Overlay(candidate, entry));
                    return candidate;
                  });
          files.put(name + "/" + path, data);
        });
  }

  private static byte[] bytes(Variant variant) {
    return variant.part().files().get(variant.file());
  }

  // A numeric format bound covers the entire major format; arrays can specify the minor format.
  private static final long MINOR_COUNT = 1L << 31;

  private static Range range(JsonObject entry) {
    try {
      long first;
      long last;
      if (entry.has("min_format") && entry.has("max_format")) {
        first = bound(entry.get("min_format"), false);
        last = bound(entry.get("max_format"), true);
      } else {
        JsonElement legacy = entry.get("formats");
        if (legacy instanceof JsonObject range) {
          first = bound(range.get("min_inclusive"), false);
          last = bound(range.get("max_inclusive"), true);
        } else if (legacy instanceof JsonArray range) {
          first = bound(range.get(0), false);
          last = bound(range.get(1), true);
        } else {
          first = bound(legacy, false);
          last = bound(legacy, true);
        }
      }
      return first <= last ? new Range(first, last) : null;
    } catch (RuntimeException invalid) {
      return null;
    }
  }

  private static long bound(JsonElement value, boolean upper) {
    int major;
    int minor = upper ? Integer.MAX_VALUE : 0;
    if (value instanceof JsonArray array) {
      major = array.get(0).getAsInt();
      if (array.size() > 1) {
        minor = array.get(1).getAsInt();
      }
    } else {
      major = value.getAsInt();
    }
    if (major < 0 || minor < 0) {
      throw new IllegalArgumentException("Negative pack format");
    }
    return major * MINOR_COUNT + minor;
  }

  private static JsonElement formatValue(long value, boolean upper) {
    int major = (int) (value / MINOR_COUNT);
    int minor = (int) (value % MINOR_COUNT);
    if (minor == (upper ? Integer.MAX_VALUE : 0)) {
      return new JsonPrimitive(major);
    }
    JsonArray pair = new JsonArray();
    pair.add(major);
    pair.add(minor);
    return pair;
  }

  private static String label(long value) {
    long minor = value % MINOR_COUNT;
    return (value / MINOR_COUNT) + "." + (minor == Integer.MAX_VALUE ? "*" : minor);
  }

  /**
   * An overlay covers the normal files of every pack once they are merged. Where it hides another
   * pack's file, the two packs are compared like for any other file.
   */
  private void dropOverriddenOverlays() {
    for (Part part : parts) {
      for (String file : List.copyOf(part.files().keySet())) {
        String path = withoutOverlay(file);
        if (path.equals(file) || COMBINED.matcher(path).matches()) {
          continue;
        }
        byte[] content = part.files().get(file);
        List<Part> contenders =
            parts.stream()
                .filter(
                    p ->
                        p == part
                            || p.files().containsKey(path)
                                && !Arrays.equals(content, p.files().get(path)))
                .toList();
        if (contenders.size() > 1 && resolve(path, contenders) != part) {
          part.files().remove(file);
        }
      }
    }
  }

  /** The path a file replaces, for a file in an overlay folder. */
  private String withoutOverlay(String file) {
    int slash = file.indexOf('/');
    if (slash > 0) {
      String folder = file.substring(0, slash);
      if (overlays.stream().anyMatch(o -> o.directory().equals(folder))) {
        return file.substring(slash + 1);
      }
    }
    return file;
  }

  private byte[] meta(List<JsonObject> metas, boolean effects) {
    int min = Integer.MAX_VALUE;
    int max = 0;
    JsonObject result = new JsonObject();
    JsonArray filters = new JsonArray();
    JsonObject languages = new JsonObject();
    for (JsonObject meta : metas) {
      if (meta.get("pack") instanceof JsonObject pack) {
        min = Math.min(min, format(pack, "min_format", Integer.MAX_VALUE));
        max = Math.max(max, format(pack, "max_format", 0));
      }
      if (meta.get("filter") instanceof JsonObject filter
          && filter.get("block") instanceof JsonArray block) {
        filters.addAll(block);
      }
      if (meta.get("language") instanceof JsonObject language) {
        language.entrySet().forEach(e -> languages.add(e.getKey(), e.getValue()));
      }
    }
    if (effects) {
      max = Math.max(max, TextShaders.VERSIONS.getLast().format());
    }
    // Every client that can join uses at least this; older formats need fields that are gone now
    min = Math.min(Math.max(min, ResourcePackBuilder.DEFAULT_PACK_FORMAT), Math.max(max, 75));
    max = Math.max(max, min);

    JsonObject pack = new JsonObject();
    pack.addProperty("description", "Server resources");
    pack.addProperty("pack_format", min);
    pack.addProperty("min_format", min);
    pack.addProperty("max_format", max);
    result.add("pack", pack);
    if (!overlays.isEmpty()) {
      JsonArray entries = new JsonArray();
      overlays.forEach(o -> entries.add(o.entry()));
      JsonObject section = new JsonObject();
      section.add("entries", entries);
      result.add("overlays", section);
    }
    if (!filters.isEmpty()) {
      JsonObject filter = new JsonObject();
      filter.add("block", filters);
      result.add("filter", filter);
    }
    if (!languages.isEmpty()) {
      result.add("language", languages);
    }
    return GSON.toJson(result).getBytes(StandardCharsets.UTF_8);
  }

  /** A format is a number, or a list of its major and minor number. */
  private static int format(JsonObject pack, String key, int otherwise) {
    JsonElement value = pack.has(key) ? pack.get(key) : pack.get("pack_format");
    if (value instanceof JsonArray list && !list.isEmpty()) {
      value = list.get(0);
    }
    try {
      return value != null ? value.getAsInt() : otherwise;
    } catch (RuntimeException e) {
      return otherwise;
    }
  }

  // ── Text effects ───────────────────────────────────────

  private List<TextEffect> chooseEffects() {
    Map<String, Map<Part, TextEffect>> byName = new TreeMap<>();
    for (Part part : parts) {
      for (TextEffect effect : part.effects()) {
        byName.computeIfAbsent(effect.name(), k -> new LinkedHashMap<>()).put(part, effect);
      }
    }
    List<TextEffect> chosen = new ArrayList<>();
    byName.forEach(
        (name, versions) -> {
          if (Set.copyOf(versions.values()).size() == 1) {
            chosen.add(versions.values().iterator().next());
            return;
          }
          Part winner = resolve("text-effect/" + name, List.copyOf(versions.keySet()));
          if (winner != null) {
            chosen.add(versions.get(winner));
          }
        });
    return chosen;
  }

  /** A pack with its own text shaders and the text effects cannot both be used. */
  private List<TextEffect> chooseTextShaders(List<TextEffect> effects) {
    List<Part> own =
        parts.stream()
            .filter(
                p ->
                    p.files().keySet().stream()
                        .anyMatch(f -> TextShaders.FILES.contains(withoutOverlay(f))))
            .toList();
    if (effects.isEmpty() || own.isEmpty()) {
      return effects;
    }
    int priority =
        parts.stream().filter(p -> !p.effects().isEmpty()).mapToInt(Part::priority).max().orElse(0);
    Part effectPart = new Part(EFFECTS_ID, priority, Map.of(), effects);
    List<Part> contenders = new ArrayList<>(own);
    int index = 0;
    while (index < own.size() && own.get(index).priority() < priority) {
      index++;
    }
    contenders.add(index, effectPart);
    Part winner = resolve(TEXT_SHADERS, contenders);
    if (winner == effectPart || winner == null) {
      own.forEach(
          p -> p.files().keySet().removeIf(f -> TextShaders.FILES.contains(withoutOverlay(f))));
    }
    return winner == effectPart ? effects : List.of();
  }

  private void addEffects(List<TextEffect> effects) {
    for (TextShaders.Version version : TextShaders.VERSIONS) {
      JsonObject entry = new JsonObject();
      entry.addProperty("directory", version.directory());
      entry.addProperty("min_format", version.format());
      entry.addProperty("max_format", version.format());
      overlays.add(new Overlay(version.directory(), entry));
      TextShaders.write(version, effects)
          .forEach(
              (path, code) ->
                  files.put(
                      version.directory() + "/" + path, code.getBytes(StandardCharsets.UTF_8)));
    }
  }

  private static JsonObject parse(byte[] json) {
    try {
      return JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
    } catch (JsonParseException | IllegalStateException e) {
      return null;
    }
  }
}
