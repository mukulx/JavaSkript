package dev.mukulx.javaskript.api.resourcepack;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.mukulx.javaskript.api.resourcepack.PackConflict.Reason;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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

  private final List<Part> parts;
  private final Map<String, String> choices;
  private final boolean leaveOutTies;
  private final Map<String, byte[]> files = new TreeMap<>();
  private final Map<String, PackConflict> conflicts = new TreeMap<>();
  private final List<Overlay> overlays = new ArrayList<>();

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
    Part top = contenders.getLast();
    Reason reason = Reason.PRIORITY;
    String choice = choices.get(file);
    Part chosen = contenders.stream().filter(p -> p.id().equals(choice)).findFirst().orElse(null);
    if (chosen != null) {
      top = chosen;
      reason = Reason.CHOICE;
    } else if (contenders.get(contenders.size() - 2).priority() == top.priority()) {
      reason = leaveOutTies ? Reason.LEFT_OUT : Reason.TIE;
      top = leaveOutTies ? null : top;
    }
    conflicts.put(
        file,
        new PackConflict(
            file,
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
    if (!clashing.isEmpty()) {
      List<Part> contenders =
          jsons.entrySet().stream()
              .filter(e -> clashing.stream().anyMatch(e.getValue()::has))
              .map(Map.Entry::getKey)
              .toList();
      Part winner = resolve(file, contenders);
      for (String key : clashing) {
        if (winner == null) {
          result.remove(key);
        } else if (jsons.get(winner).has(key)) {
          result.add(key, jsons.get(winner).get(key));
        }
      }
    }
    return result;
  }

  // ── Overlays and pack.mcmeta ───────────────────────────

  /** Give a pack's overlay another folder if a different pack already uses its name. */
  private void addOverlays(Part part, JsonObject meta) {
    if (!(meta.get("overlays") instanceof JsonObject section)
        || !(section.get("entries") instanceof JsonArray entries)) {
      return;
    }
    // Entries of one pack may share a folder, so names are only compared with earlier packs
    Map<String, JsonObject> earlier = new HashMap<>();
    overlays.forEach(o -> earlier.put(o.directory(), o.entry()));
    for (JsonElement element : entries) {
      if (!(element instanceof JsonObject entry)
          || !entry.has("directory")
          || !entry.get("directory").isJsonPrimitive()) {
        continue;
      }
      String directory = entry.get("directory").getAsString();
      JsonObject same = earlier.get(directory);
      if (same != null && same.equals(entry)) {
        continue;
      }
      String name = directory;
      for (int i = 2; earlier.containsKey(name); i++) {
        name = directory + "_" + i;
      }
      JsonObject renamed = entry.deepCopy();
      renamed.addProperty("directory", name);
      if (!name.equals(directory)) {
        String prefix = directory + "/";
        for (String file : List.copyOf(part.files().keySet())) {
          if (file.startsWith(prefix)) {
            part.files()
                .put(name + "/" + file.substring(prefix.length()), part.files().remove(file));
          }
        }
      }
      overlays.add(new Overlay(name, renamed));
    }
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
