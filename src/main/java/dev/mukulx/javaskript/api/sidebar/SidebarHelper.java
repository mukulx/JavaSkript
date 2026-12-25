package dev.mukulx.javaskript.api.sidebar;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.entity.Player;

/** Creates the sidebars of one script and removes them when it unloads. */
public final class SidebarHelper {

  private final SidebarManager manager;
  private final String scriptKey;
  private final Set<Sidebar> created = ConcurrentHashMap.newKeySet();

  public SidebarHelper(SidebarManager manager, String scriptKey) {
    this.manager = manager;
    this.scriptKey = scriptKey;
  }

  /** A sidebar that nobody sees until {@link Sidebar#show} or {@link Sidebar#showAll}. */
  public Sidebar create(String title) {
    created.removeIf(Sidebar::isRemoved);
    Sidebar sidebar = new Sidebar(manager, scriptKey, title);
    created.add(sidebar);
    return sidebar;
  }

  public Sidebar create(String title, Function<Player, List<String>> lines) {
    return create(title).lines(lines);
  }

  public void removeAll() {
    created.forEach(Sidebar::remove);
    created.clear();
  }
}
