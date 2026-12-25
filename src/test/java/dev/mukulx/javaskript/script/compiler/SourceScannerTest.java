package dev.mukulx.javaskript.script.compiler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class SourceScannerTest {

  @Test
  void findsThePublicTopLevelType() {
    assertEquals("A", SourceScanner.publicTypeName("public final class A {}"));
    assertEquals("B", SourceScanner.publicTypeName("class X {} public record B(int x) {}"));
    assertEquals("C", SourceScanner.publicTypeName("@Foo(\"public class No\") public enum C {}"));
    assertEquals("D", SourceScanner.publicTypeName("public @interface D {}"));
  }

  @Test
  void ignoresNestedTypes() {
    String source = "class Helper { public static class Inner {} } public class Main {}";
    assertEquals("Main", SourceScanner.publicTypeName(source));
    assertNull(SourceScanner.publicTypeName("class Helper { public class Inner {} }"));
  }

  @Test
  void ignoresCommentsAndLiterals() {
    assertEquals(
        "Real",
        SourceScanner.publicTypeName(
            """
            // public class One {}
            /* public class Two { */
            class T {
              String s = "} public class Three {";
              char quote = '"', brace = '}', escaped = '\\'';
              String block = \"""
                  } "public class Four {" \\\""" }
                  \""";
            }
            public class Real {}
            """));
  }

  @Test
  void survivesUnterminatedSource() {
    assertNull(SourceScanner.publicTypeName("/* public class A"));
    assertNull(SourceScanner.publicTypeName("class A { String s = \"\\"));
    assertNull(SourceScanner.publicTypeName("\"\"\" public class A"));
  }
}
