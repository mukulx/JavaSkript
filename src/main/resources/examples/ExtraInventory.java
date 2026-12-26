// A second inventory for every player: /extrainventory
//
// Shows how to use libraries: they are downloaded once. The database is used on a thread of its
// own,
// one step after the other, so loading never misses the save before it.
//
// @dependency com.zaxxer:HikariCP:5.1.0
// @dependency org.xerial:sqlite-jdbc:3.53.1.0

import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.logging.Level;
import org.bukkit.util.io.BukkitObjectInputStream;

@FoliaSupport
public class ExtraInventory extends Script {

  private final ExecutorService storage = Executors.newSingleThreadExecutor();
  private final Map<UUID, Inventory> open = new ConcurrentHashMap<>();
  private final Set<UUID> busy = ConcurrentHashMap.newKeySet(); // loading or open
  private HikariDataSource database;

  @Override
  public void onEnable() {
    File folder =
        new File(JavaSkriptPlugin.getInstance().getDataFolder(), "script-data/ExtraInventory");
    folder.mkdirs();
    database = new HikariDataSource();
    database.setJdbcUrl("jdbc:sqlite:" + new File(folder, "inventories.db").getAbsolutePath());
    try (var connection = database.getConnection();
        var statement = connection.createStatement()) {
      statement.execute(
          """
          CREATE TABLE IF NOT EXISTS extra_inventories (
            uuid TEXT PRIMARY KEY, inventory BLOB NOT NULL, last_modified INTEGER NOT NULL)
          """);
    } catch (SQLException e) {
      throw new IllegalStateException("The database could not be opened", e);
    }

    commands
        .create("extrainventory")
        .aliases("extrainv")
        .permission("extrainv.use")
        .executesPlayer((player, ctx) -> open(player))
        .register();
    on(
        InventoryCloseEvent.class,
        e -> {
          if (e.getInventory().equals(open.get(e.getPlayer().getUniqueId()))) {
            save(e.getPlayer().getUniqueId());
          }
        });
    on(PlayerQuitEvent.class, e -> save(e.getPlayer().getUniqueId()));
  }

  @Override
  public void onDisable() {
    List<HumanEntity> viewers =
        open.values().stream().flatMap(inventory -> inventory.getViewers().stream()).toList();
    open.keySet().forEach(this::save);

    // Wait for the saves: closing the database first would lose the items
    storage.close();
    if (database != null) {
      database.close();
    }

    // Nobody saves these windows anymore
    for (HumanEntity viewer : viewers) {
      if (Bukkit.isOwnedByCurrentRegion(viewer)) {
        viewer.closeInventory();
      } else {
        viewer
            .getScheduler()
            .run(JavaSkriptPlugin.getInstance(), task -> viewer.closeInventory(), null);
      }
    }
  }

  private void open(Player player) {
    if (!busy.add(player.getUniqueId())) {
      return;
    }
    CompletableFuture.supplyAsync(() -> load(player.getUniqueId()), storage)
        .whenComplete((items, error) -> later(player, 1, () -> show(player, items, error)));
  }

  private void show(Player player, ItemStack[] items, Throwable error) {
    if (!player.isOnline()) {
      return;
    }
    if (error != null) {
      // Do not show an empty window: closing it would overwrite the saved items
      busy.remove(player.getUniqueId());
      send(player, "<red>Your inventory could not be loaded. Please tell an admin.");
      Bukkit.getLogger().log(Level.SEVERE, "[ExtraInventory] " + player.getName(), error);
      return;
    }
    Inventory inventory = Bukkit.createInventory(null, 54, Component.text("Extra Inventory"));
    inventory.setContents(items);
    if (player.openInventory(inventory) == null) {
      busy.remove(player.getUniqueId()); // another plugin did not allow it
      return;
    }
    open.put(player.getUniqueId(), inventory);
  }

  private void save(UUID player) {
    busy.remove(player);
    Inventory inventory = open.remove(player);
    if (inventory == null) {
      return;
    }
    byte[] items = ItemStack.serializeItemsAsBytes(inventory.getContents());
    storage.execute(
        () -> {
          try (var connection = database.getConnection();
              var statement =
                  connection.prepareStatement(
                      "INSERT OR REPLACE INTO extra_inventories VALUES (?, ?, ?)")) {
            statement.setString(1, player.toString());
            statement.setBytes(2, items);
            statement.setLong(3, System.currentTimeMillis());
            statement.executeUpdate();
          } catch (SQLException e) {
            Bukkit.getLogger().log(Level.SEVERE, "[ExtraInventory] Could not save " + player, e);
          }
        });
  }

  private ItemStack[] load(UUID player) {
    try (var connection = database.getConnection();
        var statement =
            connection.prepareStatement("SELECT inventory FROM extra_inventories WHERE uuid = ?")) {
      statement.setString(1, player.toString());
      try (var rows = statement.executeQuery()) {
        if (!rows.next()) {
          return new ItemStack[0];
        }
        byte[] items = rows.getBytes(1);
        return items[0] == (byte) 0xAC
            ? loadOld(items)
            : ItemStack.deserializeItemsFromBytes(items);
      }
    } catch (Exception e) {
      throw new IllegalStateException("Could not load the inventory of " + player, e);
    }
  }

  /** Inventories saved by the first version of this script. */
  private static ItemStack[] loadOld(byte[] bytes) throws Exception {
    try (var in = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
      ItemStack[] items = new ItemStack[in.readInt()];
      for (int i = 0; i < items.length; i++) {
        items[i] = (ItemStack) in.readObject();
      }
      return items;
    }
  }
}
