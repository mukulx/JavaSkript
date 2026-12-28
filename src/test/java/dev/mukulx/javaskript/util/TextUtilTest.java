package dev.mukulx.javaskript.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class TextUtilTest {

  @Test
  void repeatedTextIsParsedOnce() {
    String text = "<gold>Shop <bold>open";
    assertSame(TextUtil.mini(text), TextUtil.mini(new String(text)));
    assertEquals(TextUtil.miniMessage().deserialize(text), TextUtil.mini(text));
  }

  @Test
  void veryLongTextIsNotKept() {
    String text = "<gold>" + "x".repeat(2000);
    assertEquals(TextUtil.miniMessage().deserialize(text), TextUtil.mini(text));
    assertNotSame(TextUtil.mini(text), TextUtil.mini(text));
  }

  @Test
  void inFlightParseCannotRestoreInvalidatedText() throws Exception {
    CountDownLatch parsing = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Component old = Component.text("old glyph");
    Component updated = Component.text("new glyph");
    AtomicReference<Component> glyph = new AtomicReference<>(old);
    TextUtil.Remembered cache =
        new TextUtil.Remembered(
            text -> {
              Component parsed = glyph.get();
              if (parsed == old) {
                parsing.countDown();
                try {
                  if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("parse was not released");
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                  throw new AssertionError(e);
                }
              }
              return parsed;
            });

    FutureTask<Component> stale = new FutureTask<>(() -> cache.get("glyph"));
    Thread.ofVirtual().start(stale);
    try {
      assertTrue(parsing.await(5, TimeUnit.SECONDS));
      glyph.set(updated);
      cache.clear();
      assertSame(updated, cache.get("glyph"));
    } finally {
      release.countDown();
    }
    assertSame(old, stale.get(5, TimeUnit.SECONDS));
    assertSame(updated, cache.get("glyph"));
  }
}
