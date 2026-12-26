// Permissions that permission plugins like LuckPerms can see. /permissionexample shows yours.

@FoliaSupport
public class PermissionExample extends Script {

  private static final List<String> ALL = List.of("example.admin", "example.mod", "example.vip");

  @Override
  public void onEnable() {
    var permissions = JavaSkriptPlugin.getInstance().getPermissionRegistry();
    permissions.registerPermission("example.admin", "Admin access", PermissionDefault.OP);
    permissions.registerPermission("example.mod", "Moderator access", PermissionDefault.OP);
    permissions.registerPermission("example.vip", "VIP access", PermissionDefault.FALSE);

    // example.* contains all of them
    permissions.registerPermissionWithChildren(
        "example.*",
        "Everything",
        PermissionDefault.FALSE,
        ALL.stream().collect(Collectors.toMap(name -> name, name -> true)));

    command(
        "permissionexample",
        player ->
            ALL.forEach(
                name ->
                    send(
                        player,
                        (player.hasPermission(name) ? "<green>✓ " : "<red>✗ ") + "<gray>" + name)));

    // Only for players with a permission
    commands
        .create("viponly")
        .permission("example.vip")
        .executesPlayer((player, ctx) -> send(player, "<gold>Hello VIP!"))
        .register();
  }
}
