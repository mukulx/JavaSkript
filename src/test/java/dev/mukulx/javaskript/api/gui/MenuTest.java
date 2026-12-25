package dev.mukulx.javaskript.api.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Collections;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class MenuTest {

  private final ItemStack icon = mock(ItemStack.class);

  @Test
  void growsWithItsItems() {
    Menu menu = Menu.of("Shop");
    assertEquals(1, menu.rows(9));
    assertEquals(2, menu.rows(10));
    assertEquals(6, menu.rows(54));
    assertEquals(6, menu.rows(500));
  }

  @Test
  void aChosenSizeStaysAndTheRestGoesToOtherPages() {
    assertEquals(3, Menu.of("Shop", 3).rows(100));
    // One row has no room for both items and arrows
    assertEquals(2, Menu.of("Shop", 1).rows(100));
    assertEquals(1, Menu.of("Shop", 1).rows(9));
  }

  @Test
  void fixedItemsMakeRoomAndAreNotCovered() {
    Menu menu = Menu.of("Shop").item(20, icon);
    assertEquals(3, menu.rows(0));
    assertFalse(menu.contentSlots(3, false).contains(20));
    assertEquals(26, menu.contentSlots(3, false).size());
    assertEquals(18, menu.contentSlots(3, true).size());
  }

  @Test
  void aBackButtonGetsItsOwnRow() {
    assertEquals(2, Menu.of("Shop").back(player -> {}).rows(1));
    assertEquals(3, Menu.of("Shop").back(player -> {}).rows(10));
  }

  @Test
  void entriesFollowTheOrderTheyWereAdded() {
    Menu menu = Menu.of("Shop").add(icon).list(Collections.nCopies(3, "x"), x -> icon).add(icon);
    assertEquals(5, menu.entries(mock(Player.class)).size());
  }

  @Test
  void belongsToTheScriptOfItsCallbacksAlsoThroughBackLinks() {
    ClassLoader script = getClass().getClassLoader();
    Menu first = Menu.of("A");
    Menu second = Menu.of("B").back(first);
    first.back(second);
    assertFalse(first.hasCallbacksFrom(script));
    second.add(icon, player -> {});
    assertTrue(first.hasCallbacksFrom(script));
    assertFalse(first.hasCallbacksFrom(ClassLoader.getPlatformClassLoader()));
  }

  @Test
  void mistakesAreReportedWhereTheyAreMade() {
    assertThrows(IllegalArgumentException.class, () -> Menu.of("A").item(54, icon));
    assertThrows(IllegalArgumentException.class, () -> Menu.of("A").add("text"));
    assertThrows(IllegalArgumentException.class, () -> Menu.of("A", 7));
  }
}
