package dev.mukulx.javaskript.api.hologram;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.api.HologramHelper;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class HologramHelperTest {

  private final MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);

  @AfterEach
  void tearDown() {
    bukkit.close();
  }

  private World world(boolean loaded) {
    World world = mock(World.class);
    UUID id = UUID.randomUUID();
    when(world.getUID()).thenReturn(id);
    bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(loaded ? world : null);
    return world;
  }

  @Test
  void nearbySearchSkipsHologramsWithoutALoadedWorld(@TempDir Path temp) {
    HologramHelper holograms = new HologramHelper(TestPlugin.create(temp.toFile()));
    World overworld = world(true);
    Hologram near = holograms.create(new Location(overworld, 1, 0, 0));
    holograms.create(new Location(overworld, 50, 0, 0));
    holograms.create(new Location(world(false), 0, 0, 0));
    holograms.create(new Location(null, 0, 0, 0));

    assertEquals(List.of(near), holograms.findNearby(new Location(overworld, 0, 0, 0), 5));
  }

  @Test
  void aHologramInAnUnloadedWorldCanBeForgotten(@TempDir Path temp) {
    Hologram hologram =
        new Hologram(TestPlugin.create(temp.toFile()), new Location(world(false), 0, 0, 0));

    assertDoesNotThrow(() -> HologramChunkListener.untrack(hologram));
  }
}
