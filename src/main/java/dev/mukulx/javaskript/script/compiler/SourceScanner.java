package dev.mukulx.javaskript.script.compiler;

import java.util.List;
import java.util.function.Consumer;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds declarations in script source without being misled by comments, strings or nesting. */
public final class SourceScanner {

  private static final Pattern PUBLIC_TYPE =
      Pattern.compile(
          "\\bpublic\\s+(?:(?:final|abstract|sealed|non-sealed|strictfp)\\s+)*"
              + "(?:class|record|enum|@?interface)\\s+(\\w+)");

  private static final String NAME = "[\\p{L}_$][\\p{L}\\p{N}_$]*";
  private static final Pattern WORD = Pattern.compile(NAME);
  private static final Pattern TYPE =
      Pattern.compile("\\b(?:class|record|enum|interface)\\s+(" + NAME + ")");

  private SourceScanner() {}

  /** Names of all types that are not inside another one. */
  static List<String> topLevelTypes(String source) {
    return TYPE.matcher(topLevelCode(source)).results().map(match -> match.group(1)).toList();
  }

  /** Every name and keyword in code whose comments and literals were blanked. */
  static List<String> words(String code) {
    return WORD.matcher(code).results().map(MatchResult::group).toList();
  }

  /** Name of the public top-level type, which javac requires the file to be named after. */
  static String publicTypeName(String source) {
    Matcher matcher = PUBLIC_TYPE.matcher(topLevelCode(source));
    return matcher.find() ? matcher.group(1) : null;
  }

  /** The source with comments, literals and everything inside braces or parentheses blanked. */
  static String topLevelCode(String source) {
    String code = code(source);
    StringBuilder out = new StringBuilder(code.length());
    int depth = 0;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      if (c == '}' || c == ')') {
        depth = Math.max(0, depth - 1);
      } else if (depth == 0) {
        out.append(c == '{' || c == '(' ? ' ' : c);
      }
      if (c == '{' || c == '(') {
        depth++;
      }
    }
    return out.toString();
  }

  /** The source with comments and literals replaced by as many spaces; line breaks stay. */
  public static String code(String source) {
    return code(source, null);
  }

  /** Also reports real comments before they are blanked, for script directives. */
  public static String code(String source, Consumer<String> comments) {
    StringBuilder out = new StringBuilder(source);
    int length = source.length();
    int i = 0;
    while (i < length) {
      char c = source.charAt(i);
      int start = i;
      if (source.startsWith("//", i)) {
        int end = source.indexOf('\n', i);
        i = end < 0 ? length : end;
        if (comments != null) comments.accept(source.substring(start, i));
      } else if (source.startsWith("/*", i)) {
        int end = source.indexOf("*/", i + 2);
        i = end < 0 ? length : end + 2;
        if (comments != null) comments.accept(source.substring(start, i));
      } else if (source.startsWith("\"\"\"", i)) {
        i = skipLiteral(source, i + 3, "\"\"\"", true);
      } else if (c == '"' || c == '\'') {
        i = skipLiteral(source, i + 1, String.valueOf(c), false);
      } else {
        i++;
        continue;
      }
      for (int at = start; at < Math.min(i, length); at++) {
        if (source.charAt(at) != '\n') {
          out.setCharAt(at, ' ');
        }
      }
    }
    return out.toString();
  }

  private static int skipLiteral(String source, int from, String close, boolean multiline) {
    int i = from;
    while (i < source.length()) {
      if (source.charAt(i) == '\\') {
        i += 2;
      } else if (source.startsWith(close, i)) {
        return i + close.length();
      } else if (!multiline && source.charAt(i) == '\n') {
        return i; // unterminated; the compiler reports it
      } else {
        i++;
      }
    }
    return source.length();
  }
}
