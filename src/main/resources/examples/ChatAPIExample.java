// Chat with buttons, questions and pages: /chatdemo

@FoliaSupport
public class ChatAPIExample extends Script {

  private final Map<String, Consumer<Player>> demos = new TreeMap<>();

  @Override
  public void onEnable() {
    demos.put("buttons", this::buttons);
    demos.put(
        "confirm",
        p ->
            chat.confirm(p)
                .question("<gold>Buy the fly perk?")
                .accept("<green>[YES]", who -> send(who, "<green>Bought!"), "Buy it")
                .deny("<red>[NO]", who -> send(who, "<red>Maybe later"), "Keep your money")
                .timeout(Duration.ofSeconds(20))
                .onTimeout(who -> send(who, "<gray>Too slow"))
                .send());

    // The next message of the player is the answer, and nobody else sees it. {title} shows it as
    // typed: "Title: " + text would let players write colors and buttons into your messages
    demos.put(
        "question",
        p ->
            chat.prompt(
                p,
                "<yellow>Your title?",
                (who, text) -> send(who, "<gold>Title: <white>{title}", "title", text)));
    demos.put(
        "number",
        p ->
            chat.promptInteger(
                p, "<yellow>Bet 1 to 1000", 1, 1000, (who, bet) -> send(who, "<aqua>Bet: " + bet)));
    demos.put(
        "pages",
        p ->
            chat.pager(p, "Warps", IntStream.rangeClosed(1, 25).mapToObj(i -> "Warp " + i).toList())
                .pageSize(6)
                .send(1));
    demos.put("centered", p -> chat.sendCentered(p, "<gold><bold>✦ EVENT ✦"));

    commands
        .create("chatdemo")
        .argument(CommandArgs.choice("demo", demos::keySet))
        .executesPlayer((player, ctx) -> demos.get(ctx.getString("demo")).accept(player))
        .register();
  }

  private void buttons(Player player) {
    chat.builder()
        .clickRun("<green>[Help]", "/help", "Runs a command")
        .space()
        .clickSuggest("<aqua>[Message]", "/msg ", "Writes into the chat box")
        .space()
        .clickCopy("<light_purple>[Copy IP]", "play.example.net", "Copies text")
        .space()
        .clickUrl("<gold>[Website]", "https://papermc.io", "Opens a page")
        .space()
        .clickAction("<yellow>[Surprise]", p -> send(p, "<yellow>Boo!"), "Runs your code")
        .send(player);
  }
}
