package dev.mukulx.javaskript.script;

import dev.mukulx.javaskript.script.compiler.SourceScanner;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Orders scripts for a batch load according to their {@link LoadAfter} declarations. */
final class ScriptLoadOrder {

  /** A script to load: its file, its script key, and the names it wants to load after. */
  record Entry(File file, String key, List<String> after) {}

  // Same shape as the @Disabled marker: an annotation at the start of a line, optionally after
  // other annotations. Declarations inside comments or strings are not picked up.
  private static final Pattern LOAD_AFTER_PATTERN =
      Pattern.compile(
          "(?m)^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(@LoadAfter)\\s*\\(\\s*(?:value\\s*=\\s*)?"
              + "(\\{[^}]*\\}|\"[^\"]*\")\\s*\\)");
  private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");

  private ScriptLoadOrder() {}

  /** The names listed in the script's {@code @LoadAfter}, in source order. */
  static List<String> parseLoadAfter(String source) {
    List<String> names = new ArrayList<>();
    if (!source.contains("@LoadAfter")) return names;
    String code = SourceScanner.code(source);
    Matcher annotation = LOAD_AFTER_PATTERN.matcher(source);
    while (annotation.find()) {
      if (code.charAt(annotation.start(1)) != '@') continue;
      Matcher quoted = QUOTED.matcher(annotation.group(2));
      while (quoted.find()) {
        String name = quoted.group(1).trim();
        if (!name.isEmpty() && !names.contains(name)) {
          names.add(name);
        }
      }
    }
    return names;
  }

  /**
   * Return the entries' files with every script after the ones it names. Scripts without a
   * constraint keep their original relative order. Problems are reported through {@code warn} and
   * never prevent a script from being loaded.
   */
  static List<File> sort(List<Entry> entries, Consumer<String> warn) {
    int count = entries.size();
    if (entries.stream().allMatch(entry -> entry.after().isEmpty())) {
      return new ArrayList<>(entries.stream().map(Entry::file).toList());
    }
    Map<String, List<Integer>> byKey = new HashMap<>();
    Map<String, List<Integer>> byName = new HashMap<>();
    List<List<Integer>> dependents = new ArrayList<>(count);
    int[] waiting = new int[count];
    for (int i = 0; i < count; i++) {
      String key = stripJava(entries.get(i).key()).toLowerCase(Locale.ROOT);
      byKey.computeIfAbsent(key, ignored -> new ArrayList<>()).add(i);
      String name = key.substring(key.lastIndexOf('/') + 1);
      byName.computeIfAbsent(name, ignored -> new ArrayList<>()).add(i);
      dependents.add(new ArrayList<>());
    }

    // Among ready scripts, the earliest file always wins, as in the original file-order walk.
    PriorityQueue<Integer> ready = new PriorityQueue<>();
    for (int i = 0; i < count; i++) {
      Entry entry = entries.get(i);
      Set<Integer> deps = new LinkedHashSet<>();
      for (String name : entry.after()) {
        String wanted = stripJava(name.replace('\\', '/')).toLowerCase(Locale.ROOT);
        List<Integer> matches = (wanted.contains("/") ? byKey : byName).get(wanted);
        boolean found = false;
        if (matches != null) {
          for (int candidate : matches) {
            if (candidate != i) {
              deps.add(candidate);
              found = true;
            }
          }
        }
        if (!found) {
          warn.accept(
              entry.key()
                  + " declares @LoadAfter(\""
                  + name
                  + "\") but no such script is being loaded; ignoring it");
        }
      }
      for (int dep : deps) {
        dependents.get(dep).add(i);
      }
      waiting[i] = deps.size();
      if (waiting[i] == 0) {
        ready.add(i);
      }
    }

    List<File> ordered = new ArrayList<>(count);
    while (!ready.isEmpty()) {
      int next = ready.remove();
      waiting[next] = -1;
      ordered.add(entries.get(next).file());
      for (int dependent : dependents.get(next)) {
        if (--waiting[dependent] == 0) {
          ready.add(dependent);
        }
      }
    }
    if (ordered.size() < count) {
      List<String> stuck = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        if (waiting[i] != -1) {
          stuck.add(entries.get(i).key());
          ordered.add(entries.get(i).file());
        }
      }
      warn.accept(
          "Circular @LoadAfter between " + String.join(", ", stuck) + "; loading in file order");
    }
    return ordered;
  }

  private static String stripJava(String value) {
    return value.endsWith(".java") ? value.substring(0, value.length() - 5) : value;
  }
}
