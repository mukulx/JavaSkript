package dev.mukulx.javaskript.dependency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.TestPlugin;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Resolves against a Maven repository laid out in a temporary folder. */
class DependencyManagerTest {

  @TempDir Path temp;
  private Path repository;
  private JavaSkriptPlugin plugin;
  private DependencyManager manager;

  @BeforeEach
  void setUp() throws Exception {
    repository = Files.createDirectories(temp.resolve("repo"));
    plugin = TestPlugin.create(temp.resolve("plugin").toFile());
    manager = newManager();
  }

  private DependencyManager newManager() {
    return new DependencyManager(plugin, repository.toUri().toString());
  }

  private void publish(String artifact, String version, boolean jar, String body) throws Exception {
    Path folder = repository.resolve("g/" + artifact + "/" + version);
    Files.createDirectories(folder);
    String base = artifact + "-" + version;
    Files.writeString(folder.resolve(base + ".pom"), "<project>" + body + "</project>");
    if (jar) {
      Files.writeString(folder.resolve(base + ".jar"), base);
    }
  }

  private static String dependency(String artifact, String version, String extra) {
    return "<dependency><groupId>g</groupId><artifactId>"
        + artifact
        + "</artifactId>"
        + (version != null ? "<version>" + version + "</version>" : "")
        + extra
        + "</dependency>";
  }

  private static String dependencies(String... entries) {
    return "<dependencies>" + String.join("", entries) + "</dependencies>";
  }

  private static List<String> names(List<File> files) {
    return files.stream().map(File::getName).toList();
  }

  @Test
  void followsDependenciesOfDependenciesAndPrefersTheNearestVersion() throws Exception {
    publish("a", "1", true, dependencies(dependency("b", "1", ""), dependency("c", "1", "")));
    publish("b", "1", true, dependencies(dependency("c", "2", ""), dependency("d", "1", "")));
    publish("c", "1", true, "");
    publish("d", "1", true, dependencies(dependency("a", "1", "")));

    assertEquals(
        List.of("g-a-1.jar", "g-b-1.jar", "g-c-1.jar", "g-d-1.jar"),
        names(manager.resolveDependency("g:a:1")));
  }

  @Test
  void readsVersionsFromParentsPropertiesAndImportedBoms() throws Exception {
    publish(
        "bom",
        "1",
        false,
        "<dependencyManagement>"
            + dependencies(dependency("fromBom", "5", ""))
            + "</dependencyManagement>");
    publish(
        "parent",
        "1",
        false,
        "<properties><v>3</v><w>${v}.1</w></properties><dependencyManagement>"
            + dependencies(
                dependency("managed", "${w}", ""),
                dependency("bom", "1", "<type>pom</type><scope>import</scope>"))
            + "</dependencyManagement>");
    publish(
        "a",
        "1",
        true,
        "<parent><groupId>g</groupId><artifactId>parent</artifactId><version>1</version></parent>"
            + dependencies(
                dependency("managed", null, ""),
                dependency("fromBom", null, ""),
                dependency("sibling", "${project.version}", "")));
    publish("managed", "3.1", true, "");
    publish("fromBom", "5", true, "");
    publish("sibling", "1", true, "");

    assertEquals(
        List.of("g-a-1.jar", "g-managed-3.1.jar", "g-fromBom-5.jar", "g-sibling-1.jar"),
        names(manager.resolveDependency("g:a:1")));
  }

  @Test
  void skipsTestProvidedOptionalAndExcludedDependencies() throws Exception {
    String exclusion =
        "<exclusions><exclusion><groupId>g</groupId><artifactId>unwanted</artifactId>"
            + "</exclusion></exclusions>";
    publish(
        "a",
        "1",
        true,
        dependencies(
            dependency("test", "1", "<scope>test</scope>"),
            dependency("provided", "1", "<scope>provided</scope>"),
            dependency("optional", "1", "<optional>true</optional>"),
            dependency("b", "1", exclusion)));
    publish("b", "1", true, dependencies(dependency("unwanted", "1", "")));

    assertEquals(List.of("g-a-1.jar", "g-b-1.jar"), names(manager.resolveDependency("g:a:1")));
  }

  @Test
  void asksABusyRepositoryAgain() throws Exception {
    publish("a", "1", true, "");
    Map<String, Integer> requests = new ConcurrentHashMap<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          Path file = repository.resolve(path.substring(1));
          exchange.getResponseHeaders().add("Retry-After", "0");
          if (requests.merge(path, 1, Integer::sum) < 3) {
            exchange.sendResponseHeaders(429, -1);
          } else if (Files.exists(file)) {
            exchange.sendResponseHeaders(200, 0);
            Files.copy(file, exchange.getResponseBody());
          } else {
            exchange.sendResponseHeaders(404, -1);
          }
          exchange.close();
        });
    server.start();
    try {
      String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
      List<File> files = new DependencyManager(plugin, url).resolveDependency("g:a:1");
      assertEquals(List.of("g-a-1.jar"), names(files));
      assertEquals(3, requests.get("/g/a/1/a-1.jar"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void whatTheMirrorDoesNotHaveComesFromMavenCentral() throws Exception {
    publish("a", "1", true, dependencies(dependency("b", "1", "")));
    Path mirror = temp.resolve("mirror");
    Files.move(repository, mirror);
    publish("b", "1", true, "");

    DependencyManager both =
        new DependencyManager(plugin, mirror.toUri().toString(), repository.toUri().toString());

    assertEquals(List.of("g-a-1.jar", "g-b-1.jar"), names(both.resolveDependency("g:a:1")));
    assertTrue(both.resolveDependency("g:nowhere:1").isEmpty());
  }

  @Test
  void worksWithoutTheRepositoryOnceEverythingIsDownloaded() throws Exception {
    publish("a", "1", true, dependencies(dependency("b", "1", "")));
    publish("b", "1", true, "");
    assertNull(manager.resolveFromCache("g:a:1"));
    assertEquals(2, manager.resolveDependency("g:a:1").size());

    Files.move(repository, temp.resolve("offline"));

    List<File> cached = newManager().resolveFromCache("g:a:1");
    assertNotNull(cached);
    assertEquals(List.of("g-a-1.jar", "g-b-1.jar"), names(cached));
  }

  @Test
  void aMissingTransitiveJarIsRetriedOnTheNextResolve() throws Exception {
    publish("a", "1", true, dependencies(dependency("late", "1", "")));
    assertEquals(1, manager.resolveDependency("g:a:1").size());

    publish("late", "1", true, "");

    assertEquals(2, manager.resolveDependency("g:a:1").size());
  }

  @Test
  void damagedDownloadsAreRejected() throws Exception {
    publish("a", "1", true, "");
    Files.writeString(repository.resolve("g/a/1/a-1.jar.sha1"), "0".repeat(40) + "  a-1.jar");

    assertTrue(manager.resolveDependency("g:a:1").isEmpty());
    File[] left = manager.getLibsDirectory().listFiles(File::isFile);
    assertEquals(0, left.length, "no partial file may stay behind");
  }

  @Test
  void invalidCoordinatesNeverLeaveTheLibsFolder() {
    for (String bad : List.of("g:a", "g:a:1:x", "g:../../a:1", "g:a:..", ":a:1", "")) {
      assertTrue(manager.resolveDependency(bad).isEmpty(), bad);
      assertNull(manager.resolveFromCache(bad), bad);
    }
  }
}
