package dev.mukulx.javaskript.api.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The rest needs a server: see benchmarks/bot/AbilityCheck.java. */
class ItemAbilitiesTest {

  public interface Shield {
    CharSequence sound();

    default String quiet() {
      return null;
    }

    default String broken() {
      throw new IllegalArgumentException("broken");
    }
  }

  public interface ShieldBuilder {
    void sound(CharSequence sound);

    void quiet(String sound);

    void broken(String sound);
  }

  private static final class Builder implements ShieldBuilder {
    private Object sound;

    @Override
    public void sound(CharSequence sound) {
      this.sound = sound;
    }

    @Override
    public void quiet(String sound) {
      throw new AssertionError("there was no value");
    }

    @Override
    public void broken(String sound) {}
  }

  private static Object copied(String property) {
    Shield shield = () -> "clang";
    Builder builder = new Builder();
    ItemAbilities.copy(shield, Shield.class, builder, ShieldBuilder.class, property);
    return builder.sound;
  }

  @Test
  void propertiesAreCopiedWhateverTheirTypeIs() {
    assertEquals("clang", copied("sound"));
  }

  @Test
  void whatIsNotSetOrDoesNotExistIsLeftOut() {
    assertNull(copied("quiet"));
    assertNull(copied("addedInANewerVersion"));
  }

  @Test
  void errorsAreNotHidden() {
    assertThrows(IllegalStateException.class, () -> copied("broken"));
  }

  @Test
  void keysAreCheckedWhereTheyAreWritten() {
    assertEquals("mypack:ruby", ItemAbilities.key("mypack:ruby").toString());
    assertEquals("minecraft:diamond", ItemAbilities.key("diamond").toString());
    assertThrows(IllegalArgumentException.class, () -> ItemAbilities.key("My Ruby"));
    assertThrows(IllegalArgumentException.class, () -> ItemAbilities.key(null));
  }
}
