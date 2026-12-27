package dev.mukulx.javaskript.api.resourcepack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes the game's text shaders with the text effects of all packs in them. Shaders differ per
 * game version, so each supported one gets its own overlay; other versions show plain text.
 *
 * <p>To support a new version, compare its {@code core/text} shaders with the templates in {@code
 * resources/shaders} and add it to {@link #VERSIONS}.
 */
final class TextShaders {

  /** One supported resource pack format. */
  record Version(int format, String template, List<Shader> shaders) {
    String directory() {
      return "js_text_" + format;
    }
  }

  private record Shader(String name, String... defines) {}

  static final List<Version> VERSIONS =
      List.of(
          // 1.21.11
          new Version(
              75,
              "text_legacy",
              List.of(
                  new Shader("rendertype_text", "JS_FOG"),
                  new Shader("rendertype_text_see_through"),
                  new Shader("rendertype_text_intensity", "JS_FOG", "JS_GRAYSCALE"),
                  new Shader("rendertype_text_intensity_see_through", "JS_GRAYSCALE"))),
          // 26.3
          new Version(97, "text_modern", List.of(new Shader("text", "JS_FORMAT_97"))),
          // 26.4.1
          new Version(104, "text_modern", List.of(new Shader("text"))));

  /** Paths of every file that decides how text is drawn, in any version. */
  static final Set<String> FILES =
      VERSIONS.stream()
          .flatMap(v -> v.shaders().stream())
          .flatMap(s -> Stream.of(path(s, ".vsh"), path(s, ".fsh")))
          .collect(Collectors.toUnmodifiableSet());

  private TextShaders() {}

  /** The files of a version's overlay, by their path inside of it. */
  static Map<String, String> write(Version version, List<TextEffect> effects) {
    Map<String, String> files = new TreeMap<>();
    for (Shader shader : version.shaders()) {
      for (String stage : List.of(".vsh", ".fsh")) {
        files.put(
            path(shader, stage),
            template(version.template() + stage)
                .replace("//@DEFINES", defines(shader))
                .replace("//@EFFECTS", stage.equals(".vsh") ? motions(effects) : colors(effects)));
      }
    }
    return files;
  }

  private static String path(Shader shader, String stage) {
    return "assets/minecraft/shaders/core/" + shader.name() + stage;
  }

  private static String defines(Shader shader) {
    StringBuilder lines = new StringBuilder();
    for (String define : shader.defines()) {
      lines.append("#define ").append(define).append('\n');
    }
    return lines.toString();
  }

  private static String motions(List<TextEffect> effects) {
    StringBuilder code = new StringBuilder();
    List<String> known = new ArrayList<>();
    StringBuilder calls = new StringBuilder();
    for (TextEffect effect : effects) {
      int id = PackText.effectId(effect.name());
      known.add("id == " + id);
      if (!effect.motion().isEmpty()) {
        function(code, "Move", id, effect.motion(), "inout vec2 offset, ", ", float letter");
        calls.append(call("Move", id, "offset, position, time, letter"));
      }
    }
    return code
        + "bool jsKnown(int id) {\n    return "
        + String.join(" || ", known)
        + ";\n}\n\nvoid jsMove(int id, inout vec2 offset, vec2 position, float time, float letter)"
        + " {\n"
        + calls
        + "}\n";
  }

  private static String colors(List<TextEffect> effects) {
    StringBuilder code = new StringBuilder();
    StringBuilder calls = new StringBuilder();
    for (TextEffect effect : effects) {
      if (!effect.color().isEmpty()) {
        int id = PackText.effectId(effect.name());
        function(code, "Color", id, effect.color(), "inout vec4 color, ", "");
        calls.append(call("Color", id, "color, position, time"));
      }
    }
    return code
        + "void jsColor(int id, inout vec4 color, vec2 position, float time) {\n"
        + calls
        + "}\n";
  }

  private static void function(
      StringBuilder code, String kind, int id, String body, String first, String last) {
    // On a line of its own, so a trailing comment cannot swallow the closing brace
    code.append("void js").append(kind).append(id).append('(').append(first);
    code.append("vec2 position, float time").append(last).append(") {\n");
    code.append(body).append("\n}\n\n");
  }

  private static String call(String kind, int id, String arguments) {
    return "    if (id == " + id + ") js" + kind + id + "(" + arguments + ");\n";
  }

  private static String template(String name) {
    try (InputStream in = TextShaders.class.getResourceAsStream("/shaders/" + name)) {
      if (in == null) {
        throw new IllegalStateException("Missing shader template " + name);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
