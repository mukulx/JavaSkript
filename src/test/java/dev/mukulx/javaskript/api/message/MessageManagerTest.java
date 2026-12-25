package dev.mukulx.javaskript.api.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MessageManagerTest {

  @TempDir Path temp;
  private MessageManager messages;

  @BeforeEach
  void setUp() {
    messages = new MessageManager(TestPlugin.create(temp.toFile()));
  }

  private static String plain(Component component) {
    return PlainTextComponentSerializer.plainText().serialize(component);
  }

  @Test
  void valuesWithAmpersandsOrTagsAreShownAsTyped() {
    assertEquals(
        "Team R&B won",
        plain(messages.get("x", "<green>Team {team}</green> won", "{team}", "R&B")));
    assertEquals(
        "Team <red>x won", plain(messages.get("x", "<b>Team {team}</b> won", "{team}", "<red>x")));
  }

  @Test
  void bothColorFormatsWork() {
    assertEquals("Hello", plain(messages.parse("&aHello")));
    assertEquals("Hello", plain(messages.parse("<green>Hello")));
    assertEquals("Fish & Chips", plain(messages.parse("<green>Fish & Chips")));
  }
}
