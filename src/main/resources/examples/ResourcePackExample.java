// A resource pack with a custom item, a picture for text and text effects, built in code. Players
// get it when they join. Packs of all scripts are merged into one. Commands: /ruby and /fx
//
// The texture is drawn here so the example needs no files. Real packs load files from
// plugins/JavaSkript/resourcepacks/, e.g. .itemModel("ruby", Path.of("ruby.png")) or a whole
// folder with .folder("my-pack").

import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

@FoliaSupport
public class ResourcePackExample extends Script {

  private ResourcePackHelper resourcePacks;
  private ResourcePack pack;

  @Override
  public void onEnable() {
    pack =
        resourcePacks
            .create("main")
            .description("Ruby example")
            .itemModel("ruby", rubyTexture())
            .glyph("ruby", rubyTexture(), 9) // <glyph:ruby> in any text
            .textEffects() // <fx:rainbow>, <fx:wave>, <fx:shake>, <fx:pulse> and <fx:shimmer>
            // An own effect, in GLSL: a color that moves through the text
            .textEffect("fire", "color.rgb = vec3(1.0, 0.5 + 0.4 * sin(position.x - time * 8.0), 0.1);")
            .onLoaded(player -> send(player, "<glyph:ruby> <fx:wave:green>Ruby pack loaded!</fx>"))
            .register();

    command(
        "ruby",
        player ->
            Players.give(
                player, pack.applyModel(item(Material.EMERALD, "<red>Ruby").build(), "ruby")));
    command(
        "fx",
        player -> {
          for (String effect : List.of("rainbow", "wave:aqua", "shake:red", "pulse", "shimmer:gold", "fire")) {
            send(player, "<glyph:ruby> <fx:" + effect + ">This text is " + effect + "</fx>");
          }
        });
  }

  /** A 16x16 red gem. */
  private static byte[] rubyTexture() {
    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
    Color dark = new Color(140, 10, 30);
    Color light = new Color(235, 60, 80);
    for (int y = 3; y < 13; y++) {
      int half = y < 8 ? y - 2 : 13 - y;
      for (int x = 8 - half; x < 8 + half; x++) {
        image.setRGB(x, y, (x + y) % 3 == 0 ? light.getRGB() : dark.getRGB());
      }
    }
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, "png", png);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return png.toByteArray();
  }
}
