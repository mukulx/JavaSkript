package dev.mukulx.javaskript.dependency;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The parts of a Maven POM needed to find runtime dependencies, with parent POMs and imported BOMs
 * already merged in.
 */
final class PomModel {

  /** Supplies the raw POM of an artifact. */
  @FunctionalInterface
  interface Source {
    byte[] pom(String groupId, String artifactId, String version) throws IOException;
  }

  /** A runtime dependency declared by a POM. Exclusions are "group:artifact", with * allowed. */
  record Dependency(String groupId, String artifactId, String version, Set<String> exclusions) {}

  private record Declared(
      String groupId,
      String artifactId,
      String version,
      String type,
      String classifier,
      String scope,
      boolean optional,
      Set<String> exclusions) {

    String key() {
      return groupId + ":" + artifactId;
    }
  }

  private static final int MAX_NESTING = 16;

  private final Map<String, String> properties = new HashMap<>();
  private final Map<String, Declared> managed = new HashMap<>();
  private final Map<String, Declared> declared = new HashMap<>();
  private final List<String> order = new ArrayList<>();

  private PomModel() {}

  static PomModel load(Source source, String groupId, String artifactId, String version)
      throws IOException {
    return load(source, groupId, artifactId, version, 0);
  }

  private static PomModel load(
      Source source, String groupId, String artifactId, String version, int nesting)
      throws IOException {
    if (nesting > MAX_NESTING) {
      throw new IOException("POM parents or imports are nested too deeply");
    }
    Element project = parse(source.pom(groupId, artifactId, version));
    PomModel model = new PomModel();

    Element parent = child(project, "parent");
    if (parent != null) {
      String parentGroup = text(parent, "groupId");
      String parentArtifact = text(parent, "artifactId");
      String parentVersion = text(parent, "version");
      if (parentGroup != null && parentArtifact != null && parentVersion != null) {
        PomModel inherited = load(source, parentGroup, parentArtifact, parentVersion, nesting + 1);
        model.properties.putAll(inherited.properties);
        model.managed.putAll(inherited.managed);
        model.declared.putAll(inherited.declared);
        model.order.addAll(inherited.order);
        model.properties.put("project.parent.groupId", parentGroup);
        model.properties.put("project.parent.version", parentVersion);
      }
    }

    for (Element property : children(child(project, "properties"))) {
      model.properties.put(property.getTagName(), property.getTextContent().trim());
    }
    for (String prefix : List.of("project.", "pom.", "")) {
      model.properties.put(prefix + "groupId", groupId);
      model.properties.put(prefix + "artifactId", artifactId);
      model.properties.put(prefix + "version", version);
    }

    // Own entries win over imported BOMs, which win over nothing at all
    Map<String, Declared> own = new HashMap<>();
    Element management = child(project, "dependencyManagement");
    for (Element element :
        children(management == null ? null : child(management, "dependencies"))) {
      Declared entry = model.read(element);
      if (entry == null) {
        continue;
      }
      if ("import".equals(entry.scope()) && "pom".equals(entry.type())) {
        if (isConcrete(entry.version())) {
          load(source, entry.groupId(), entry.artifactId(), entry.version(), nesting + 1)
              .managed
              .forEach(model.managed::putIfAbsent);
        }
      } else if (isPlainJar(entry)) {
        own.put(entry.key(), entry);
      }
    }
    model.managed.putAll(own);

    for (Element element : children(child(project, "dependencies"))) {
      Declared entry = model.read(element);
      if (entry != null) {
        String id = entry.key() + ":" + entry.type() + ":" + entry.classifier();
        if (model.declared.put(id, entry) == null) {
          model.order.add(id);
        }
      }
    }
    return model;
  }

  /** Dependencies needed at runtime, in declaration order, with managed versions applied. */
  List<Dependency> runtimeDependencies() {
    List<Dependency> result = new ArrayList<>();
    for (String id : order) {
      Declared entry = declared.get(id);
      Declared management = managed.get(entry.key());
      String version = entry.version();
      String scope = entry.scope();
      Set<String> exclusions = new HashSet<>(entry.exclusions());
      if (management != null) {
        version = version != null ? version : management.version();
        scope = scope != null ? scope : management.scope();
        exclusions.addAll(management.exclusions());
      }
      if (entry.optional()
          || !isPlainJar(entry)
          || !(scope == null || scope.equals("compile") || scope.equals("runtime"))) {
        continue;
      }
      result.add(
          new Dependency(entry.groupId(), entry.artifactId(), exactVersion(version), exclusions));
    }
    return result;
  }

  /** False for missing versions, unresolved properties and version ranges. */
  static boolean isConcrete(String version) {
    return version != null
        && !version.contains("${")
        && !version.startsWith("[")
        && !version.startsWith("(");
  }

  /** "[1.2]" is Maven's way of writing exactly 1.2. */
  private static String exactVersion(String version) {
    if (version != null
        && version.startsWith("[")
        && version.endsWith("]")
        && !version.contains(",")) {
      return version.substring(1, version.length() - 1).trim();
    }
    return version;
  }

  private static boolean isPlainJar(Declared entry) {
    return entry.classifier() == null
        && (entry.type() == null || entry.type().equals("jar") || entry.type().equals("bundle"));
  }

  private Declared read(Element element) {
    String groupId = resolve(text(element, "groupId"));
    String artifactId = resolve(text(element, "artifactId"));
    if (groupId == null || artifactId == null) {
      return null;
    }
    Set<String> exclusions = new HashSet<>();
    for (Element exclusion : children(child(element, "exclusions"))) {
      String excludedGroup = resolve(text(exclusion, "groupId"));
      String excludedArtifact = resolve(text(exclusion, "artifactId"));
      exclusions.add(
          (excludedGroup != null ? excludedGroup : "*")
              + ":"
              + (excludedArtifact != null ? excludedArtifact : "*"));
    }
    return new Declared(
        groupId,
        artifactId,
        resolve(text(element, "version")),
        resolve(text(element, "type")),
        resolve(text(element, "classifier")),
        resolve(text(element, "scope")),
        "true".equals(resolve(text(element, "optional"))),
        exclusions);
  }

  private String resolve(String value) {
    // A few passes cover properties defined in terms of other properties
    for (int pass = 0; value != null && pass < 5 && value.contains("${"); pass++) {
      StringBuilder out = new StringBuilder();
      int position = 0;
      int start;
      while ((start = value.indexOf("${", position)) >= 0) {
        int end = value.indexOf('}', start);
        if (end < 0) {
          break;
        }
        String replacement = properties.get(value.substring(start + 2, end));
        out.append(value, position, start)
            .append(replacement != null ? replacement : value.substring(start, end + 1));
        position = end + 1;
      }
      String resolved = out.append(value.substring(position)).toString();
      if (resolved.equals(value)) {
        break;
      }
      value = resolved;
    }
    return value;
  }

  private static Element parse(byte[] xml) throws IOException {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
    } catch (IOException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException("Invalid POM: " + e.getMessage(), e);
    }
  }

  private static List<Element> children(Element parent) {
    List<Element> result = new ArrayList<>();
    if (parent != null) {
      for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
        if (node instanceof Element element) {
          result.add(element);
        }
      }
    }
    return result;
  }

  private static Element child(Element parent, String tagName) {
    for (Element element : children(parent)) {
      if (element.getTagName().equals(tagName)) {
        return element;
      }
    }
    return null;
  }

  private static String text(Element parent, String tagName) {
    Element child = child(parent, tagName);
    String text = child != null ? child.getTextContent().trim() : "";
    return text.isEmpty() ? null : text;
  }
}
