package dev.mukulx.javaskript.api.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.papermc.paper.dialog.DialogResponseView;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class FormTest {

  private final DialogResponseView sent = mock(DialogResponseView.class);

  private Object answer(Form form) {
    return form.inputs().iterator().next().answer(sent);
  }

  @Test
  void textIsCutToTheAllowedLength() {
    when(sent.getText("nick")).thenReturn("abcdefgh");
    assertEquals("abcd", answer(Form.of("").textField("nick", "Nick", "", 4)));
  }

  @Test
  void slidersStayInRangeAndOnTheirSteps() {
    Form form = Form.of("").slider("size", "Size", 0.5, 2, 1, 0.1);
    when(sent.getFloat("size")).thenReturn(0.7f, 900f, Float.NaN, null);
    assertEquals(0.7, answer(form));
    assertEquals(2.0, answer(form));
    assertEquals(1.0, answer(form));
    assertEquals(1.0, answer(form));
  }

  @Test
  void aChoiceIsOneOfTheOptions() {
    Form form = Form.of("").choice("team", "Team", "Red", "Blue");
    when(sent.getText("team")).thenReturn("Blue", "Hacked");
    assertEquals("Blue", answer(form));
    assertEquals("Red", answer(form));
  }

  @Test
  void togglesFallBackToTheirStart() {
    Form form = Form.of("").toggle("pvp", "PvP", true);
    when(sent.getBoolean("pvp")).thenReturn(null, false);
    assertEquals(true, answer(form));
    assertEquals(false, answer(form));
  }

  @Test
  void answersConvertNumbersAndNameWrongKeys() {
    Answers answers = new Answers(Map.of("price", " 2,5 ", "size", 3.0, "bad", "abc", "on", true));
    assertEquals(2.5, answers.number("price"));
    assertEquals(3, answers.whole("size"));
    assertEquals(7, answers.whole("bad", 7));
    assertTrue(answers.bool("on"));
    assertThrows(IllegalArgumentException.class, () -> answers.text("prize"));
  }

  @Test
  void mistakesInTheScriptAreFoundEarly() {
    Form form = Form.of("").textField("a", "A");
    assertThrows(IllegalArgumentException.class, () -> form.toggle("a", "Again", true));
    assertThrows(IllegalArgumentException.class, () -> form.textField("two words", ""));
    assertThrows(IllegalArgumentException.class, () -> form.slider("s", "", 5, 5, 5));
    assertThrows(IllegalArgumentException.class, () -> form.choice("c", ""));
  }

  @Test
  void listsAreReadAgainAndLinesBecomeTooltips() {
    List<String> names = new java.util.ArrayList<>(List.of("One\nmore"));
    Form form = Form.of("").list(names, name -> name, (player, name) -> {});
    Player viewer = mock(Player.class);
    assertEquals(1, form.buttons(viewer).size());
    assertTrue(form.buttons(viewer).getFirst().tooltip() != null);
    names.add("Two");
    assertEquals(2, form.buttons(viewer).size());
  }

  @Test
  void belongsToTheScriptOfItsCallbacksAlsoThroughBackLinks() {
    ClassLoader script = getClass().getClassLoader();
    Form first = Form.of("A");
    Form second = Form.of("B").back(first);
    first.back(second);
    assertFalse(second.hasCallbacksFrom(script));
    first.button("x", player -> {});
    assertTrue(second.hasCallbacksFrom(script));
  }
}
