// /balance, /pay, /baltop and /eco. Works with Vault plugins and with the built-in economy.

@FoliaSupport
public class EconomyExample extends Script {

  @Override
  public void onEnable() {
    commands
        .create("balance")
        .aliases("bal", "money")
        .optionalArgument(CommandArgs.player("player"))
        .executesPlayer(
            (player, ctx) -> {
              Player target = ctx.getOrDefault("player", player);
              send(player, "<gold>" + target.getName() + ": " + money(Economy.getBalance(target)));
            })
        .register();

    commands
        .create("pay")
        .argument(CommandArgs.player("player"))
        .argument(CommandArgs.doubleNum("amount", 0.01, 1_000_000_000))
        .executesPlayer(
            (player, ctx) -> pay(player, ctx.getPlayer("player"), ctx.getDouble("amount")))
        .register();

    command("baltop", this::showRichest);

    commands
        .create("eco")
        .permission("javaskript.admin.eco")
        .argument(CommandArgs.choice("action", "give", "take", "set"))
        .argument(CommandArgs.player("player"))
        .argument(CommandArgs.doubleNum("amount", 0, 1_000_000_000))
        .executes(
            (sender, ctx) -> {
              Player target = ctx.getPlayer("player");
              double amount = ctx.getDouble("amount");
              EconomyResult result =
                  switch (ctx.getString("action")) {
                    case "give" -> Economy.deposit(target, amount);
                    case "take" -> Economy.withdraw(target, amount);
                    default -> Economy.set(target, amount);
                  };
              send(
                  sender,
                  result.isSuccess()
                      ? "<gold>" + target.getName() + " has " + money(Economy.getBalance(target))
                      : "<red>" + result.getErrorMessage());
            })
        .register();
  }

  private void pay(Player from, Player to, double amount) {
    if (from.equals(to)) {
      send(from, "<red>You cannot pay yourself");
      return;
    }
    // Takes and gives in one step, so no money is lost or doubled
    EconomyResult result = Economy.transfer(from, to, amount);
    if (!result.isSuccess()) {
      send(from, "<red>" + result.getErrorMessage());
      return;
    }
    send(from, "<gray>You sent " + money(amount) + "<gray> to " + to.getName());
    send(to, "<gray>You got " + money(amount) + "<gray> from " + from.getName());
  }

  private void showRichest(Player player) {
    int place = 1;
    for (Map.Entry<UUID, Double> entry : Economy.getTopBalances(10)) {
      String name = Bukkit.getOfflinePlayer(entry.getKey()).getName();
      send(player, "<yellow>#" + place++ + " <white>" + name + " " + money(entry.getValue()));
    }
  }

  private String money(double amount) {
    return "<green>" + Economy.format(amount) + "</green>";
  }
}
