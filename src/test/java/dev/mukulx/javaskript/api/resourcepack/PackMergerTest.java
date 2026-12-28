package dev.mukulx.javaskript.api.resourcepack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mukulx.javaskript.api.resourcepack.PackConflict.Reason;
import dev.mukulx.javaskript.api.resourcepack.PackMerger.Part;
import dev.mukulx.javaskript.api.resourcepack.PackMerger.Result;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PackMergerTest {

  private static final String STONE = "assets/minecraft/textures/block/stone.png";

  private static Part part(String id, int priority, String... pathsAndContent) {
    Map<String, byte[]> files = new HashMap<>();
    for (int i = 0; i < pathsAndContent.length; i += 2) {
      files.put(pathsAndContent[i], pathsAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
    }
    return new Part(id, priority, files, List.of());
  }

  private static Part effects(String id, int priority, TextEffect... effects) {
    return new Part(id, priority, Map.of(), List.of(effects));
  }

  private static Result merge(Part... parts) {
    return PackMerger.merge(List.of(parts), Map.of(), false);
  }

  private static String text(Result result, String path) {
    byte[] data = result.files().get(path);
    return data == null ? null : new String(data, StandardCharsets.UTF_8);
  }

  private static JsonObject json(Result result, String path) {
    return JsonParser.parseString(text(result, path)).getAsJsonObject();
  }

  @Test
  void equalFilesAreNoConflict() {
    Result result = merge(part("a", 0, STONE, "x"), part("b", 0, STONE, "x", "other", "y"));

    assertTrue(result.conflicts().isEmpty());
    assertEquals("x", text(result, STONE));
    assertEquals("y", text(result, "other"));
  }

  @Test
  void aConflictIsSettledByChoiceThenPriorityThenConfig() {
    Part a = part("a", 0, STONE, "from a");
    Part b = part("b", 0, STONE, "from b");
    Part top = part("top", 5, STONE, "from top");

    Result tie = merge(a, b);
    assertEquals("from b", text(tie, STONE));
    assertEquals(
        List.of(new PackConflict(STONE, List.of("a", "b"), "b", Reason.TIE)), tie.conflicts());

    Result priority = merge(a, b, top);
    assertEquals("from top", text(priority, STONE));
    assertFalse(priority.conflicts().getFirst().isUndecided());

    Result choice = PackMerger.merge(List.of(a, b, top), Map.of(STONE, "a"), true);
    assertEquals("from a", text(choice, STONE));
    assertEquals(Reason.CHOICE, choice.conflicts().getFirst().reason());

    Result none = PackMerger.merge(List.of(a, b), Map.of(STONE, "removed pack"), true);
    assertEquals(null, text(none, STONE));
    assertEquals(Reason.LEFT_OUT, none.conflicts().getFirst().reason());
  }

  @Test
  void languagesAreCombinedAndOnlyClashingKeysConflict() {
    String lang = "assets/minecraft/lang/en_us.json";
    Result apart = merge(part("a", 0, lang, "{\"x\":\"1\"}"), part("b", 0, lang, "{\"y\":\"2\"}"));
    assertTrue(apart.conflicts().isEmpty());
    assertEquals(2, json(apart, lang).size());

    Result clash =
        PackMerger.merge(
            List.of(
                part("a", 0, lang, "{\"x\":\"1\",\"z\":\"3\"}"),
                part("b", 0, lang, "{\"x\":\"2\"}")),
            Map.of(lang, "a"),
            false);
    assertEquals("1", json(clash, lang).get("x").getAsString());
    assertEquals("3", json(clash, lang).get("z").getAsString());
    assertEquals(1, clash.conflicts().size());
  }

  @Test
  void differentLanguageKeysResolveTheirOwnConflicts() {
    String lang = "assets/minecraft/lang/en_us.json";
    List<Part> packs =
        List.of(
            part("a", 0, lang, "{\"x\":\"A\",\"y\":\"A\"}"),
            part("b", 0, lang, "{\"x\":\"B\"}"),
            part("c", 9, lang, "{\"y\":\"C\"}"));
    Result result = PackMerger.merge(packs, Map.of(), true);
    assertFalse(json(result, lang).has("x"));
    assertEquals("C", json(result, lang).get("y").getAsString());
    assertEquals(2, result.conflicts().size());
    assertEquals(Reason.LEFT_OUT, result.conflicts().getFirst().reason());
    assertEquals(Reason.PRIORITY, result.conflicts().getLast().reason());

    Result picked = PackMerger.merge(packs, Map.of(lang + "#x", "a"), true);
    assertEquals("A", json(picked, lang).get("x").getAsString());
    assertEquals("C", json(picked, lang).get("y").getAsString());
    Result oldChoice = PackMerger.merge(packs, Map.of(lang, "b"), true);
    assertEquals("B", json(oldChoice, lang).get("x").getAsString());
    assertEquals("C", json(oldChoice, lang).get("y").getAsString());
  }

  @Test
  void fontProvidersOfTheHigherPackComeFirst() {
    String font = "assets/minecraft/font/default.json";
    Result result =
        merge(
            part("a", 0, font, "{\"providers\":[{\"id\":1},{\"id\":2}]}"),
            part("b", 1, font, "{\"providers\":[{\"id\":3},{\"id\":1}]}"));

    assertTrue(result.conflicts().isEmpty());
    assertEquals(
        "[{\"id\":3},{\"id\":1},{\"id\":2}]", json(result, font).get("providers").toString());
  }

  @Test
  void overlaysWithTheSameFolderStayApart() {
    String meta =
        "{\"pack\":{\"min_format\":75,\"max_format\":%d},\"overlays\":{\"entries\":["
            + "{\"directory\":\"new\",\"min_format\":%d,\"max_format\":104}]}}";
    Result result =
        merge(
            part("a", 0, "pack.mcmeta", meta.formatted(90, 80), "new/assets/x/a.json", "a"),
            part("b", 0, "pack.mcmeta", meta.formatted(100, 90), "new/assets/x/a.json", "b"));

    assertEquals("a", text(result, "new/assets/x/a.json"));
    assertEquals("b", text(result, "new_2/assets/x/a.json"));
    JsonObject merged = json(result, "pack.mcmeta");
    assertEquals(100, merged.getAsJsonObject("pack").get("max_format").getAsInt());
    assertEquals(2, merged.getAsJsonObject("overlays").getAsJsonArray("entries").size());
  }

  private static String overlayMeta(String... directories) {
    var entries = new com.google.gson.JsonArray();
    for (int i = 0; i < directories.length; i += 3) {
      JsonObject entry = new JsonObject();
      entry.addProperty("directory", directories[i]);
      entry.addProperty("min_format", Integer.parseInt(directories[i + 1]));
      entry.addProperty("max_format", Integer.parseInt(directories[i + 2]));
      entries.add(entry);
    }
    JsonObject section = new JsonObject();
    section.add("entries", entries);
    JsonObject meta = new JsonObject();
    meta.add("overlays", section);
    return meta.toString();
  }

  @Test
  void renamingAnOverlayDoesNotOverwriteAnotherFolderInTheSamePack() {
    Part a = part("a", 0, "pack.mcmeta", overlayMeta("o", "75", "79"), "o/" + STONE, "A");
    Part b =
        part(
            "b",
            1,
            "pack.mcmeta",
            overlayMeta("o", "80", "89", "o_2", "90", "100"),
            "o/" + STONE,
            "B",
            "o_2/" + STONE,
            "C");
    Result result = merge(a, b);
    assertEquals("A", text(result, "o/" + STONE));
    assertEquals("C", text(result, "o_2/" + STONE));
    assertEquals("B", text(result, "o_3/" + STONE));
    assertEquals(
        3,
        json(result, "pack.mcmeta").getAsJsonObject("overlays").getAsJsonArray("entries").size());
  }

  @Test
  void overlappingOverlayTiesAreReportedAndOnlyTheOverlapIsLeftOut() {
    Part a = part("a", 0, "pack.mcmeta", overlayMeta("a", "75", "85"), "a/" + STONE, "A");
    Part b = part("b", 0, "pack.mcmeta", overlayMeta("b", "80", "90"), "b/" + STONE, "B");
    Result result = PackMerger.merge(List.of(a, b), Map.of(), true);
    assertEquals(1, result.conflicts().size());
    assertEquals(Reason.LEFT_OUT, result.conflicts().getFirst().reason());
    assertEquals("A", activeAsset(result, 76));
    assertEquals(null, activeAsset(result, 82));
    assertEquals("B", activeAsset(result, 89));

    Result priority =
        merge(a, part("b", 1, "pack.mcmeta", overlayMeta("b", "80", "90"), "b/" + STONE, "B"));
    assertEquals(Reason.PRIORITY, priority.conflicts().getFirst().reason());
    assertEquals("B", activeAsset(priority, 82));

    String conflict = priority.conflicts().getFirst().file();
    Result picked = PackMerger.merge(List.of(a, b), Map.of(conflict, "a"), true);
    assertEquals("A", activeAsset(picked, 82));
    assertEquals("B", activeAsset(picked, 89));
  }

  /** Read the final texture at a major format, in client overlay order. */
  private static String activeAsset(Result result, int format) {
    return activeAsset(result, format, 0);
  }

  private static String activeAsset(Result result, int major, int minor) {
    long format = ((long) major << 31) + minor;
    String found = text(result, STONE);
    for (var entry :
        json(result, "pack.mcmeta").getAsJsonObject("overlays").getAsJsonArray("entries")) {
      JsonObject overlay = entry.getAsJsonObject();
      long lo = formatBound(overlay.get("min_format"), false);
      long hi = formatBound(overlay.get("max_format"), true);
      if (lo <= format && format <= hi) {
        String asset = text(result, overlay.get("directory").getAsString() + "/" + STONE);
        if (asset != null) {
          found = asset;
        }
      }
    }
    return found;
  }

  private static long formatBound(com.google.gson.JsonElement value, boolean upper) {
    int major = value.isJsonArray() ? value.getAsJsonArray().get(0).getAsInt() : value.getAsInt();
    int minor =
        value.isJsonArray()
            ? value.getAsJsonArray().get(1).getAsInt()
            : (upper ? Integer.MAX_VALUE : 0);
    return ((long) major << 31) + minor;
  }

  @Test
  void overlayRangesWithMinorVersionsRetainNonOverlappingAssets() {
    String aMeta =
        "{\"overlays\":{\"entries\":[{\"directory\":\"a\",\"min_format\":[75,1],\"max_format\":[75,3]}]}}";
    String bMeta =
        "{\"overlays\":{\"entries\":[{\"directory\":\"b\",\"min_format\":[75,3],\"max_format\":[75,5]}]}}";
    Part a = part("a", 0, "pack.mcmeta", aMeta, "a/" + STONE, "A");
    Part b = part("b", 0, "pack.mcmeta", bMeta, "b/" + STONE, "B");
    Result result = PackMerger.merge(List.of(a, b), Map.of(), true);
    assertEquals(1, result.conflicts().size());
    assertEquals("A", activeAsset(result, 75, 2));
    assertEquals(null, activeAsset(result, 75, 3));
    assertEquals("B", activeAsset(result, 75, 4));
  }

  @Test
  void repeatedOverlayFolderDoesNotChangeDeclarationOrder() {
    String meta = overlayMeta("one", "75", "80", "two", "75", "85", "one", "80", "85");
    Result result =
        merge(part("a", 0, "pack.mcmeta", meta, "one/" + STONE, "one", "two/" + STONE, "two"));
    assertEquals("two", activeAsset(result, 76));
    assertEquals("one", activeAsset(result, 83));
  }

  @Test
  void identicalOverlayDeclarationsStillCombineLanguageFiles() {
    String lang = "overlay/assets/minecraft/lang/en_us.json";
    String meta = overlayMeta("overlay", "75", "85");
    Result result =
        merge(
            part("a", 0, "pack.mcmeta", meta, lang, "{\"a\":\"1\"}"),
            part("b", 0, "pack.mcmeta", meta, lang, "{\"b\":\"2\"}"));
    assertEquals(2, json(result, lang).size());
    assertTrue(result.conflicts().isEmpty());
  }

  @Test
  void anOverlayDoesNotHideAFileOfAHigherPack() {
    String meta =
        "{\"overlays\":{\"entries\":[{\"directory\":\"o\",\"min_format\":75,\"max_format\":80}]}}";
    Result result =
        merge(
            part("a", 0, "pack.mcmeta", meta, "o/" + STONE, "overlay"),
            part("b", 1, STONE, "normal"));

    assertEquals(null, text(result, "o/" + STONE));
    assertEquals("normal", text(result, STONE));
    assertEquals("b", result.conflicts().getFirst().winner());
  }

  @Test
  void effectsOfAllPacksShareOneShader() {
    Result result =
        merge(
            effects("a", 0, new TextEffect("one", "color.r = 0.25; // note", "")),
            effects("b", 0, new TextEffect("two", "", "offset.x += 7.5;")));

    assertTrue(result.conflicts().isEmpty());
    for (TextShaders.Version version : TextShaders.VERSIONS) {
      String shader = version.format() == 75 ? "rendertype_text" : "text";
      String path = version.directory() + "/assets/minecraft/shaders/core/" + shader;
      assertTrue(text(result, path + ".fsh").contains("color.r = 0.25; // note\n}"));
      assertTrue(text(result, path + ".vsh").contains("offset.x += 7.5;"));
      assertFalse(text(result, path + ".vsh").contains("//@"));
    }
  }

  @Test
  void differentEffectsWithOneNameConflict() {
    Result result =
        merge(
            effects("a", 0, new TextEffect("fire", "color.r = 1.0;", "")),
            effects("b", 0, new TextEffect("fire", "color.r = 0.5;", "")));

    assertEquals("text-effect/fire", result.conflicts().getFirst().file());
  }

  @Test
  void ownTextShadersAndEffectsAreNeverMixed() {
    String shader = "assets/minecraft/shaders/core/text.fsh";
    Part own = part("own", 0, shader, "custom");
    Part effects = effects("fx", 0, TextEffect.BUILT_IN.getFirst());

    Result ownWins = merge(effects, own);
    assertEquals("custom", text(ownWins, shader));
    assertFalse(ownWins.files().keySet().stream().anyMatch(f -> f.startsWith("js_text_")));

    Result effectsWin =
        PackMerger.merge(
            List.of(effects, own), Map.of(PackMerger.TEXT_SHADERS, PackMerger.EFFECTS_ID), false);
    assertEquals(null, text(effectsWin, shader));
    assertTrue(effectsWin.files().keySet().stream().anyMatch(f -> f.startsWith("js_text_")));
  }

  @Test
  void nothingToMergeGivesNoPack() {
    assertTrue(merge().files().isEmpty());
  }
}
