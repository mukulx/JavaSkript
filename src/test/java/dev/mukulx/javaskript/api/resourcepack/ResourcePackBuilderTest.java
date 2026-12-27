package dev.mukulx.javaskript.api.resourcepack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mukulx.javaskript.TestPlugin;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourcePackBuilderTest {

  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2};

  @TempDir Path temp;
  private ResourcePackManager manager;

  @BeforeEach
  void setUp() {
    manager = new ResourcePackManager(TestPlugin.create(temp.toFile()));
  }

  @Test
  void sameContentGivesTheSameZip() {
    byte[] first = manager.builder("Weapons", "main").itemModel("ruby", PNG).buildZip();
    byte[] second = manager.builder("Weapons", "main").itemModel("ruby", PNG).buildZip();

    assertArrayEquals(first, second);
  }

  @Test
  void itemModelGeneratesTextureModelAndDefinition() throws IOException {
    Map<String, byte[]> files =
        unzip(manager.builder("PvP/Arena", "main").handheldItemModel("ruby_sword", PNG).buildZip());

    assertArrayEquals(PNG, files.get("assets/pvp_arena/textures/item/ruby_sword.png"));
    JsonObject model = json(files.get("assets/pvp_arena/models/item/ruby_sword.json"));
    assertEquals("minecraft:item/handheld", model.get("parent").getAsString());
    assertEquals(
        "pvp_arena:item/ruby_sword", model.getAsJsonObject("textures").get("layer0").getAsString());
    JsonObject definition = json(files.get("assets/pvp_arena/items/ruby_sword.json"));
    assertEquals(
        "pvp_arena:item/ruby_sword",
        definition.getAsJsonObject("model").get("model").getAsString());
    JsonObject meta = json(files.get("pack.mcmeta")).getAsJsonObject("pack");
    assertEquals(ResourcePackBuilder.DEFAULT_PACK_FORMAT, meta.get("min_format").getAsInt());
  }

  @Test
  void soundsAreMergedIntoSoundsJson() throws IOException {
    byte[] ogg = {'O', 'g', 'g', 'S', 0};
    Map<String, byte[]> files =
        unzip(
            manager
                .builder("fx", "main")
                .file("assets/fx/sounds.json", "{\"old\":{\"sounds\":[\"fx:old\"]}}")
                .sound("boom", ogg)
                .buildZip());

    JsonObject sounds = json(files.get("assets/fx/sounds.json"));
    assertTrue(sounds.has("old"));
    assertEquals(
        "fx:boom", sounds.getAsJsonObject("boom").getAsJsonArray("sounds").get(0).getAsString());
  }

  @Test
  void folderKeepsItsPackMcmeta() throws IOException {
    Path folder = temp.resolve("resourcepacks/custom");
    Files.createDirectories(folder.resolve("assets/minecraft/textures"));
    Files.writeString(folder.resolve("pack.mcmeta"), "{\"pack\":{\"description\":\"mine\"}}");
    Files.write(folder.resolve("assets/minecraft/textures/stone.png"), PNG);

    Map<String, byte[]> files = unzip(manager.builder("s", "main").folder("custom").buildZip());

    assertEquals(
        "mine",
        json(files.get("pack.mcmeta")).getAsJsonObject("pack").get("description").getAsString());
    assertArrayEquals(PNG, files.get("assets/minecraft/textures/stone.png"));
  }

  @Test
  void invalidInputIsRejectedWithAClearError() {
    ResourcePackBuilder builder = manager.builder("s", "main");

    assertThrows(IllegalArgumentException.class, () -> builder.file("../escape.txt", "x"));
    assertThrows(IllegalArgumentException.class, () -> builder.itemModel("Ruby", PNG));
    assertThrows(
        IllegalArgumentException.class, () -> builder.texture("item/ruby", new byte[] {1}));
    assertThrows(IllegalArgumentException.class, () -> manager.builder("s", "Bad Name"));
    builder.itemModel("ruby", PNG);
    assertThrows(IllegalStateException.class, () -> builder.namespace("other"));
  }

  /** The start of a PNG, up to its size. */
  private static byte[] png(int width, int height) {
    return java.nio.ByteBuffer.allocate(24)
        .put(PNG, 0, 8)
        .putInt(13)
        .putInt(0x49484452)
        .putInt(width)
        .putInt(height)
        .array();
  }

  @Test
  void glyphsGetAFontAndACharacter() throws IOException {
    Map<String, byte[]> files =
        unzip(manager.builder("ui", "main").glyph("coin", PNG, 16).buildZip());

    JsonObject provider =
        json(files.get("assets/ui/font/glyphs.json"))
            .getAsJsonArray("providers")
            .get(0)
            .getAsJsonObject();
    assertEquals("ui:font/coin.png", provider.get("file").getAsString());
    assertEquals(11, provider.get("ascent").getAsInt());
    assertEquals(
        String.valueOf(PackText.glyphChar("ui", "coin")),
        provider.getAsJsonArray("chars").get(0).getAsString());
  }

  @Test
  void animatedTexturesNeedSquareFrames() throws IOException {
    ResourcePackBuilder builder = manager.builder("fx", "main");
    Map<String, byte[]> files = unzip(builder.animatedItemModel("fire", png(16, 64), 2).buildZip());

    assertEquals(
        2,
        json(files.get("assets/fx/textures/item/fire.png.mcmeta"))
            .getAsJsonObject("animation")
            .get("frametime")
            .getAsInt());
    assertThrows(
        IllegalArgumentException.class, () -> builder.animated("item/bad", png(16, 40), 2));
  }

  @Test
  void aShaderForSomeVersionsGoesIntoAnOverlay() throws IOException {
    ResourcePackBuilder builder = manager.builder("fx", "main");
    Map<String, byte[]> files =
        unzip(builder.shader("core/entity.fsh", "void main() {}", 97, 104).buildZip());

    assertTrue(files.containsKey("shaders_97_104/assets/minecraft/shaders/core/entity.fsh"));
    JsonObject meta = json(files.get("pack.mcmeta"));
    assertEquals(104, meta.getAsJsonObject("pack").get("max_format").getAsInt());
    assertEquals(
        "shaders_97_104",
        meta.getAsJsonObject("overlays")
            .getAsJsonArray("entries")
            .get(0)
            .getAsJsonObject()
            .get("directory")
            .getAsString());
    assertThrows(IllegalArgumentException.class, () -> builder.shader("core/entity.json", "{}"));
  }

  @Test
  void mergeCombinesRegisteredPacksAndRemembersChoices() throws IOException {
    try (var bukkit =
        org.mockito.Mockito.mockStatic(
            org.bukkit.Bukkit.class, org.mockito.Mockito.RETURNS_DEEP_STUBS)) {
      bukkit.when(org.bukkit.Bukkit::getOnlinePlayers).thenReturn(java.util.List.of());
      String file = "assets/minecraft/textures/item/diamond.png";
      byte[] other = png(1, 1);
      manager.builder("a", "main").replaceTexture("item/diamond", PNG).register();
      manager.builder("b", "main").replaceTexture("item/diamond", other).register();
      manager.builder("c", "main").separate().itemModel("ruby", PNG).register();

      ResourcePackManager.Merged merged = manager.merge();
      assertEquals(java.util.Set.of("a:main", "b:main"), merged.parts().keySet());
      assertArrayEquals(other, unzip(merged.pack().data()).get(file));
      assertEquals(merged.pack().getHash(), manager.merge().pack().getHash());

      manager.choose(file, "a:main");
      ResourcePackManager restarted = new ResourcePackManager(TestPlugin.create(temp.toFile()));
      assertEquals(Map.of(file, "a:main"), restarted.getChoices());
      assertArrayEquals(PNG, unzip(manager.merge().pack().data()).get(file));
    }
  }

  @Test
  void serverOnlyServesPublishedPacks() throws Exception {
    PackHttpServer server = PackHttpServer.start(new InetSocketAddress("127.0.0.1", 0));
    try {
      byte[] zip = manager.builder("s", "main").itemModel("ruby", PNG).buildZip();
      String hash = ResourcePackBuilder.sha1(zip);
      server.publish(hash, zip);
      HttpClient client = HttpClient.newHttpClient();
      String base = "http://127.0.0.1:" + server.port() + "/";

      HttpResponse<byte[]> found =
          client.send(
              HttpRequest.newBuilder(URI.create(base + hash + ".zip")).build(),
              HttpResponse.BodyHandlers.ofByteArray());
      HttpResponse<byte[]> missing =
          client.send(
              HttpRequest.newBuilder(URI.create(base + "../config.yml")).build(),
              HttpResponse.BodyHandlers.ofByteArray());

      assertEquals(200, found.statusCode());
      assertArrayEquals(zip, found.body());
      assertEquals(404, missing.statusCode());
    } finally {
      server.stop();
    }
  }

  private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
    Map<String, byte[]> files = new TreeMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      ZipEntry entry;
      while ((entry = in.getNextEntry()) != null) {
        files.put(entry.getName(), in.readAllBytes());
      }
    }
    return files;
  }

  private static JsonObject json(byte[] data) {
    return JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
  }
}
