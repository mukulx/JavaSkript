package dev.mukulx.javaskript.api.hologram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.TestPlugin;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HologramClicksTest {

  private static Transformation scaled(float scale, Vector3f translation) {
    return new Transformation(
        translation, new Quaternionf(), new Vector3f(scale), new Quaternionf());
  }

  @Test
  void theAreaFitsWhatIsShown() {
    HologramClicks.Area block =
        HologramClicks.measure(
            mock(BlockDisplay.class), scaled(1, new Vector3f(-0.5f, 0, -0.5f)), 2, -1);
    assertEquals(new HologramClicks.Area(2, -1, 1), block);

    ItemDisplay item = mock(ItemDisplay.class);
    when(item.getItemDisplayTransform()).thenReturn(ItemDisplay.ItemDisplayTransform.FIXED);
    assertEquals(
        new HologramClicks.Area(1, -0.5, 0.5),
        HologramClicks.measure(item, scaled(1, new Vector3f()), 1, 0));

    TextDisplay text = mock(TextDisplay.class);
    when(text.getLineWidth()).thenReturn(200);
    when(text.text()).thenReturn(Component.text("abcde\nab"));
    HologramClicks.Area lines = HologramClicks.measure(text, scaled(1, new Vector3f()), 1, 0);
    assertEquals(0.75, lines.width(), 1e-9);
    assertEquals(0.5, lines.height(), 1e-9);
  }

  @Test
  void smallThingsAreStillEasyToHit() {
    HologramClicks.Area area = new HologramClicks.Area(0.1, 0, 0.2).atLeast(0.5, 0.5);

    assertEquals(0.5, area.width());
    assertEquals(-0.15, area.bottom(), 1e-9);
    assertEquals(0.35, area.top(), 1e-9);
  }

  @Test
  void clicksReachOnlyPlayersWhoSeeIt(@TempDir Path temp) {
    HologramLine line = mock(HologramLine.class);
    Display display = mock(Display.class);
    when(line.getEntity()).thenReturn(display);
    Hologram hologram =
        new Hologram(TestPlugin.create(temp.toFile()), new Location(null, 0, 0, 0)).addLine(line);
    HologramClicks clicks = new HologramClicks(TestPlugin.create(temp.toFile()), hologram);
    List<String> seen = new ArrayList<>();
    clicks.onLeft(player -> seen.add("left"));
    clicks.onRight(
        player -> {
          throw new IllegalStateException("a mistake in a script");
        });
    clicks.onRight(player -> seen.add("right"));

    Player player = mock(Player.class);
    when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
    clicks.leftClick(player);
    assertTrue(seen.isEmpty(), "hidden from the player");

    when(player.canSee(display)).thenReturn(true);
    clicks.leftClick(player);
    clicks.rightClick(player);
    assertEquals(List.of("left", "right"), seen);

    when(player.getGameMode()).thenReturn(GameMode.SPECTATOR);
    clicks.leftClick(player);
    assertEquals(2, seen.size());
  }

  @Test
  void wrongValuesAreExplained(@TempDir Path temp) {
    Hologram hologram = new Hologram(TestPlugin.create(temp.toFile()), new Location(null, 0, 0, 0));

    assertThrows(IllegalArgumentException.class, () -> hologram.spin(0));
    assertThrows(IllegalArgumentException.class, () -> hologram.spin(Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> hologram.bob(1, 0));
    assertThrows(IllegalArgumentException.class, () -> hologram.grow(-1, 1));
    assertThrows(IllegalArgumentException.class, () -> hologram.slide(1, 0, 0, Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> hologram.clickArea(0, 1));
  }
}
