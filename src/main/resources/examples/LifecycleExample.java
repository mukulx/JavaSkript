// onEnable runs when the script loads, onDisable before it unloads or reloads.
//
// Commands, events, tasks, menus and holograms are cleaned up for you. Use onDisable for the rest,
// like saving something you kept in a field.

import java.util.concurrent.atomic.AtomicInteger;

@FoliaSupport
public class LifecycleExample extends Script {

  private final AtomicInteger joins = new AtomicInteger();

  @Override
  public void onEnable() {
    // The helpers of Script work from here on, not in field values or a constructor
    joins.set(config.getInt("joins", 0));
    on(
        PlayerJoinEvent.class,
        e -> send(e.getPlayer(), "<gray>Server joins: <yellow>" + joins.incrementAndGet()));
  }

  @Override
  public void onDisable() {
    config.set("joins", joins.get());
  }
}
