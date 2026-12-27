package dev.mukulx.javaskript.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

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
}
