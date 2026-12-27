// What BeforeJoinCheck needs on the server. The name of the bot chooses what happens.

@FoliaSupport
public class JoinTestScript extends Script {

  private final Set<UUID> accepted = ConcurrentHashMap.newKeySet();

  @Override
  public void onEnable() {
    dialogs
        .beforeJoin(this::ask)
        .skipIf(p -> p.name().equals("Skipped"))
        .timeout(4, "<red>Too slow");
    on(PlayerJoinEvent.class, this::joined);
  }

  private void ask(JoiningPlayer p) {
    if (Bukkit.isPrimaryThread()) {
      p.kick("wrong thread");
      return;
    }
    switch (p.name()) {
      case "AllInputs" -> allInputs(p);
      case "Steps" -> steps(p);
      case "Notice" ->
          p.show(
              dialogs.notice("News", "Version 2 is here").button(p.button("Continue", p::allow)));
      case "Confirm" ->
          p.show(
              dialogs
                  .confirmation("Rules", "No griefing")
                  .onYes(p.button("I agree", p::allow))
                  .onNo("Leave", p.action(() -> p.kick("<red>Rules are needed"))));
      case "Multi" ->
          p.show(
              dialogs
                  .multiAction("Team", "Choose one")
                  .textInput("note", "Note", "hi", 5)
                  .booleanInput("news", "News", true)
                  .numberInput("size", "Size", 0f, 1f, 0.1f, 0.1f)
                  .optionInput(
                      "color",
                      "Color",
                      dialogsOption("r", "Red", false),
                      dialogsOption("b", "Blue", true))
                  .button(p.button("Red\nThe red team", a -> team(p, "Red")))
                  .button(p.button("Blue", a -> team(p, "Blue")))
                  .exitAction(p.button("Leave", () -> p.kick("bye"))));
      case "ListDialog" ->
          p.show(
              dialogs
                  .dialogList("More")
                  .dialog(
                      dialogs
                          .notice("Inner")
                          .textInput("code", "Code", "", 20)
                          .button(
                              p.button(
                                  "Send",
                                  a -> {
                                    if (a.text("code").equals("secret")) {
                                      p.allow();
                                    }
                                  }))
                          .build())
                  .dialog(dialogs.notice("Other").build())
                  .exitAction(p.button("Leave", () -> p.kick("bye"))));
      case "Links" ->
          p.show(dialogs.serverLinks("Links").exitAction(p.button("Continue", p::allow)));
      case "RawDialog" ->
          p.show(
              dialogs
                  .notice("Raw")
                  .textInput("word", "Word", "", 20)
                  .afterAction(
                      io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction.NONE)
                  .button(
                      p.button(
                          "Send",
                          a -> {
                            if (a.has("word") && a.text("word").equals("x")) p.allow();
                          }))
                  .build());
      case "Waits", "Quits", "Reloads", "Stops" ->
          p.form("Wait here").button("Join", p::allow).open();
      case "Hangs" ->
          p.form("Hang")
              .button(
                  "Hang",
                  () -> {
                    try {
                      Thread.sleep(8000);
                    } catch (InterruptedException e) {
                      throw new RuntimeException(e);
                    }
                    p.allow(); // too late
                  })
              .open();
      case "ErrorFirst" -> throw new IllegalStateException("test error on purpose");
      case "ErrorButton" ->
          p.form("Oops")
              .button(
                  "Break",
                  () -> {
                    throw new IllegalStateException("test error on purpose");
                  })
              .button("Join", p::allow)
              .open();
      case "Forgets" -> p.form("Not opened").button("Join", p::allow);
      case "NoButton" -> p.show(dialogs.notice("Stuck", "No way on"));
      case "Unreadable" ->
          p.show(dialogs.notice("X").item(enchanted()).button(p.button("Y", p::allow)));
      case "Leaves" -> p.form("Leave?").button("Join", p::allow).open();
      case "Pages" ->
          p.form("Pages")
              .list(
                  java.util.stream.IntStream.range(0, 30).boxed().toList(),
                  i -> "Item " + i,
                  i -> {
                    p.remember("item", i);
                    p.allow();
                  })
              .open();
      case "Later" -> {
        p.form("Checking")
            .button(
                "Check",
                () ->
                    async(
                        () -> {
                          sleep(300);
                          p.allow();
                        }))
            .open();
      }
      default -> {
        if (p.name().startsWith("Crowd")) {
          p.form("Crowd").textField("who", "Who").button("Join", p::allow).open();
        }
      }
    }
  }

  private static ItemStack enchanted() {
    ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
    sword.addEnchantment(Enchantment.SHARPNESS, 2);
    return sword;
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      throw new RuntimeException(e);
    }
  }

  private static io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry
      dialogsOption(String id, String text, boolean initial) {
    return dev.mukulx.javaskript.api.dialog.DialogInputs.optionEntry(
        id, Component.text(text), initial);
  }

  private void team(JoiningPlayer p, String team) {
    p.remember("team", team).allow();
  }

  private void allInputs(JoiningPlayer p) {
    p.form("<gold>Welcome")
        .text("Hello " + p.name() + " " + p.locale())
        .item(Material.DIAMOND, "Shiny")
        .item(enchanted(), "Sharp")
        .textField("nick", "Nickname", "", 16)
        .textArea("about", "About you", "", 200)
        .toggle("rules", "I accept the rules", false)
        .slider("age", "Age", 10, 60, 18)
        .slider("half", "Half", 0, 1, 0.5, 0.1)
        .choice("team", "Team", "Red", "Blue")
        .link("Website", "https://example.com")
        .button(
            "Join",
            a -> {
              if (a.text("nick").equals("Taken")) {
                a.retry("<red>Name is taken");
              } else if (a.bool("rules")) {
                p.remember("extra", 7).forget("about").allow();
              }
            })
        .open();
    p.onJoin(player -> player.sendMessage("ONJOIN " + dialogs.joinAnswers(player).text("nick")));
  }

  private void steps(JoiningPlayer p) {
    JoinForm first = p.form("Step 1").textField("a", "A");
    JoinForm second = p.form("Step 2").textField("b", "B").back(first);
    first.button("Next", second::open);
    second.button(
        "Done",
        a -> {
          if (p.answers().text("a").equals("one") && a.text("b").equals("two")) {
            p.allow();
          } else {
            p.kick("wrong " + p.answers().text("a") + a.text("b"));
          }
        });
    first.open();
  }

  private void joined(PlayerJoinEvent e) {
    Answers a = dialogs.joinAnswers(e.getPlayer());
    StringBuilder text = new StringBuilder("ANSWERS");
    for (String key :
        List.of(
            "nick", "about", "rules", "age", "half", "team", "extra", "a", "b", "note", "news",
            "size", "color", "code", "word", "item")) {
      if (a.has(key)) {
        text.append(' ').append(key).append('=').append(a.text(key));
      }
    }
    e.getPlayer().sendMessage(text.toString());
  }
}
