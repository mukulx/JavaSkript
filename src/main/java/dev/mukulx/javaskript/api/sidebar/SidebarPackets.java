package dev.mukulx.javaskript.api.sidebar;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Draws a sidebar with packets. Folia does not support Bukkit scoreboards, and on Paper this leaves
 * the scoreboard a player has from other plugins alone.
 */
final class SidebarPackets implements SidebarManager.Screen {

  private static final String OBJECTIVE = "javaskript_sidebar";
  private static final int ADD = 0;
  private static final int REMOVE = 1;
  private static final int CHANGE = 2;

  /** The server's classes, looked up when the first sidebar opens. */
  private static final class Server {
    static final Server INSTANCE = create();

    final Constructor<?> objective;
    final Constructor<?> setObjective;
    final Constructor<?> display;
    final Constructor<?> setScore;
    final Constructor<?> resetScore;
    final Method toVanilla;
    final Object dummy;
    final Object integer;
    final Object blank;
    final Object slot;

    private static Server create() {
      try {
        return new Server();
      } catch (ReflectiveOperationException e) {
        throw new LinkageError("Unknown server internals", e);
      }
    }

    private Server() throws ReflectiveOperationException {
      String game = "net.minecraft.network.protocol.game.Clientbound";
      String scores = "net.minecraft.world.scores.";
      Class<?> objectiveClass = Class.forName(scores + "Objective");
      Class<?> slotClass = Class.forName(scores + "DisplaySlot");
      Class<?> criteria = Class.forName(scores + "criteria.ObjectiveCriteria");
      Class<?> renderType = Class.forName(scores + "criteria.ObjectiveCriteria$RenderType");
      Class<?> component = Class.forName("net.minecraft.network.chat.Component");
      Class<?> format = Class.forName("net.minecraft.network.chat.numbers.NumberFormat");

      objective =
          objectiveClass.getConstructor(
              Class.forName(scores + "Scoreboard"),
              String.class,
              criteria,
              component,
              renderType,
              boolean.class,
              format);
      setObjective =
          Class.forName(game + "SetObjectivePacket").getConstructor(objectiveClass, int.class);
      display =
          Class.forName(game + "SetDisplayObjectivePacket")
              .getConstructor(slotClass, objectiveClass);
      setScore =
          Class.forName(game + "SetScorePacket")
              .getConstructor(
                  String.class, String.class, int.class, Optional.class, Optional.class);
      resetScore =
          Class.forName(game + "ResetScorePacket").getConstructor(String.class, String.class);
      toVanilla =
          Class.forName("io.papermc.paper.adventure.PaperAdventure")
              .getMethod("asVanilla", Component.class);
      dummy = criteria.getField("DUMMY").get(null);
      integer = renderType.getField("INTEGER").get(null);
      blank =
          Class.forName("net.minecraft.network.chat.numbers.BlankFormat")
              .getField("INSTANCE")
              .get(null);
      slot = slotClass.getField("SIDEBAR").get(null);
    }

    Object objective(Component title) throws ReflectiveOperationException {
      return objective.newInstance(
          null, OBJECTIVE, dummy, toVanilla.invoke(null, title), integer, false, blank);
    }
  }

  @Override
  public void open(Player player, Component title) throws ReflectiveOperationException {
    Server server = Server.INSTANCE;
    Object objective = server.objective(title);
    send(player, server.setObjective.newInstance(objective, ADD));
    send(player, server.display.newInstance(server.slot, objective));
  }

  @Override
  public void title(Player player, Component title) throws ReflectiveOperationException {
    Server server = Server.INSTANCE;
    send(player, server.setObjective.newInstance(server.objective(title), CHANGE));
  }

  // The client sorts by score, highest first
  @Override
  public void line(Player player, int index, Component text) throws ReflectiveOperationException {
    Server server = Server.INSTANCE;
    Object line = server.toVanilla.invoke(null, text);
    send(
        player,
        server.setScore.newInstance(
            owner(index),
            OBJECTIVE,
            Sidebar.MAX_LINES - index,
            Optional.of(line),
            Optional.empty()));
  }

  @Override
  public void removeLine(Player player, int index) throws ReflectiveOperationException {
    send(player, Server.INSTANCE.resetScore.newInstance(owner(index), OBJECTIVE));
  }

  @Override
  public void close(Player player) throws ReflectiveOperationException {
    Server server = Server.INSTANCE;
    send(player, server.setObjective.newInstance(server.objective(Component.empty()), REMOVE));
  }

  private static String owner(int index) {
    return "javaskript_" + index;
  }

  private static void send(Player player, Object packet) throws ReflectiveOperationException {
    Route route = Route.known;
    if (route == null || route.player != player.getClass()) {
      route = Route.find(player.getClass());
      Route.known = route;
    }
    Object connection = route.connection.get(route.handle.invoke(player));
    if (connection != null) { // not already disconnected
      route.send.invoke(connection, packet);
    }
  }

  /** The way from a player to their connection. Looking it up takes longer than sending. */
  private record Route(Class<?> player, Method handle, Field connection, Method send) {
    static volatile Route known;

    static Route find(Class<?> player) throws ReflectiveOperationException {
      Method handle = player.getMethod("getHandle");
      Field connection = handle.getReturnType().getField("connection");
      Class<?> packet = Class.forName("net.minecraft.network.protocol.Packet");
      return new Route(player, handle, connection, connection.getType().getMethod("send", packet));
    }
  }
}
