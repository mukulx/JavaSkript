// Your own team command with the Teams API: /myteam
//
// JavaSkript already has a complete /team. Use this to build something different.

import dev.mukulx.javaskript.event.team.TeamDamageTeammateEvent;

public class TeamExample extends Script {

  @Override
  public void onEnable() {
    commands
        .create("myteam")
        .executesPlayer((player, ctx) -> withTeam(player, team -> showInfo(player, team)))
        .subcommand(
            "create",
            sub ->
                sub.argument(CommandArgs.string("name"))
                    .executesPlayer((player, ctx) -> create(player, ctx.getString("name"))))
        .subcommand(
            "invite",
            sub ->
                sub.argument(CommandArgs.player("player"))
                    .executesPlayer(
                        (player, ctx) ->
                            asCaptain(
                                player,
                                team -> Teams.invite(team, ctx.getPlayer("player"), player))))
        .subcommand(
            "join",
            sub ->
                sub.argument(CommandArgs.string("name"))
                    .executesPlayer((player, ctx) -> join(player, ctx.getString("name"))))
        .subcommand(
            "leave",
            sub ->
                sub.executesPlayer(
                    (player, ctx) -> withTeam(player, team -> Teams.leave(team, player))))
        .subcommand(
            "chat",
            sub ->
                sub.argument(CommandArgs.greedyString("message"))
                    .executesPlayer(
                        (player, ctx) -> Teams.sendTeamChat(player, ctx.getString("message"))))
        .subcommand(
            "sethome",
            sub ->
                sub.executesPlayer(
                    (player, ctx) ->
                        asCaptain(
                            player,
                            team -> {
                              Teams.setHome(team, player.getLocation());
                              Teams.broadcast(team, "<green>The team has a new home");
                            })))
        .subcommand(
            "home",
            sub ->
                sub.executesPlayer(
                    (player, ctx) -> withTeam(player, team -> Teams.teleportHome(team, player))))
        .subcommand(
            "deposit",
            sub ->
                sub.argument(CommandArgs.doubleNum("amount", 0.01, 1_000_000))
                    .executesPlayer(
                        (player, ctx) ->
                            withTeam(
                                player,
                                team -> Teams.deposit(team, player, ctx.getDouble("amount")))))
        .register();

    on(
        TeamDamageTeammateEvent.class,
        e -> send(e.getDamager(), "<red>" + e.getVictim().getName() + " is in your team!"));
  }

  private void create(Player player, String name) {
    try {
      Teams.create(name.toLowerCase(), name, player);
    } catch (IllegalArgumentException e) {
      send(player, "<red>" + safe(e.getMessage())); // name taken or not allowed, or already in a team
    }
  }

  private void join(Player player, String name) {
    Team team = Teams.getByName(name).orElse(null);
    if (team == null || !(team.isOpen() || Teams.hasInvite(team, player))) {
      send(player, "<red>You have no invite from that team");
    } else if (team.isOpen()) {
      Teams.join(team, player);
    } else {
      Teams.acceptInvite(team, player);
    }
  }

  private void showInfo(Player player, Team team) {
    send(player, "<gold>" + safe(team.getName()) + " <gray>(" + team.getSize() + " members)");
    send(player, "<gray>Bank: <yellow>" + Economy.format(team.getBalance()));
  }

  private void withTeam(Player player, Consumer<Team> action) {
    Teams.get(player).ifPresentOrElse(action, () -> send(player, "<red>You are not in a team"));
  }

  private void asCaptain(Player player, Consumer<Team> action) {
    withTeam(
        player,
        team -> {
          if (team.isCaptain(player.getUniqueId())) {
            action.accept(team);
          } else {
            send(player, "<red>Only captains can do that");
          }
        });
  }
}
