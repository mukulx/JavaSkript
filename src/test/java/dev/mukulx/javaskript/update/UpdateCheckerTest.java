package dev.mukulx.javaskript.update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UpdateCheckerTest {

  @Test
  void comparesVersionsNumerically() {
    assertTrue(UpdateChecker.isNewer("2.10.0", "2.9.9"));
    assertTrue(UpdateChecker.isNewer("v2.1.1", "2.1"));
    assertTrue(UpdateChecker.isNewer("2.1.0", "2.1.0-beta"));
    assertFalse(UpdateChecker.isNewer("2.1.0", "2.1"));
    assertFalse(UpdateChecker.isNewer("2.0.9", "2.1.0"));
    assertFalse(UpdateChecker.isNewer("", "2.1.0"));
  }
}
