import java.lang.ref.WeakReference;
import net.kyori.adventure.audience.Audience;

// For LeakCheck: /leak <way> opens a dialog whose buttons nobody presses, and /leak alive tells how
// many versions of this script are still in memory.

@FoliaSupport
public class LeakTestScript extends Script {

  private final Map<String, Consumer<Player>> ways = new TreeMap<>();

  @Override
  public void onEnable() {
    versions().add(new WeakReference<>(getClass().getClassLoader()));

    ways.put("nothing", p -> send(p, "nothing"));
    ways.put("notice", p -> dialogs.notice("notice").button("OK", who -> pressed(who)).send(p));
    ways.put(
        "confirmation",
        p ->
            dialogs
                .confirmation("confirmation")
                .onYes("Yes", (answers, who) -> pressed(who))
                .onNo("No", who -> pressed(who))
                .send(p));
    ways.put(
        "multi",
        p ->
            dialogs
                .multiAction("multi")
                .button("One", who -> pressed(who))
                .button("Two", (answers, who) -> pressed(who))
                .exitAction("Exit", who -> pressed(who))
                .send(p));
    ways.put(
        "list",
        p ->
            dialogs
                .dialogList("list")
                .dialog(dialogs.notice("a").button("A", who -> pressed(who)).build())
                .dialog(dialogs.notice("b").button("B", who -> pressed(who)).build())
                .send(p));
    ways.put(
        "custom",
        p ->
            dialogs
                .multiAction("custom")
                .button(DialogButtons.custom(text("1"), (view, who) -> pressed(who)))
                .button(
                    DialogButtons.of(text("2"), DialogActions.custom((view, w) -> pressed(w), 5)))
                .button(
                    DialogButtons.of(
                        text("3"),
                        DialogActions.custom((view, w) -> pressed(w), 5, Duration.ofHours(1))))
                .button(DialogButtons.playerClickable(text("4"), (view, who) -> pressed(who)))
                .button(DialogButtons.playerAction(text("5"), this::pressed))
                .send(p));
    // The outer function belongs to Java, only what it calls is from this script
    Consumer<Player> one = this::pressed;
    ways.put("chained", p -> dialogs.notice("chained").button("OK", one.andThen(one)).send(p));
    ways.put("confirm", p -> dialogs.confirm(p, "confirm", "?", this::pressed, this::pressed));
    ways.put("input", p -> dialogs.input(p, "input", "?", (typed, who) -> pressed(who)));
    ways.put("form", p -> form("form").button("OK", who -> pressed(who)).open(p));

    dialogs
        .beforeJoin(
            visitor -> {
              if (visitor.name().equals("LeakShow")) {
                visitor.show(
                    dialogs.notice("before").button(visitor.button("OK", () -> visitor.allow())));
              } else if (visitor.name().equals("LeakForm")) {
                visitor.form("before").button("OK", visitor::allow).open();
              }
            })
        .timeout(60);

    command(
        "leak",
        (player, args) -> {
          if (args[0].equals("alive")) {
            async(() -> send(player, "alive " + alive()));
          } else {
            ways.get(args[0]).accept(player);
          }
        });
  }

  private static Component text(String text) {
    return Component.text(text);
  }

  private void pressed(Audience who) {
    who.sendMessage(Component.text("pressed"));
  }

  private static int alive() {
    for (int i = 0; i < 3; i++) {
      System.gc();
      try {
        Thread.sleep(100);
      } catch (InterruptedException e) {
        break;
      }
    }
    versions().removeIf(version -> version.get() == null);
    return versions().size();
  }

  @SuppressWarnings("unchecked")
  private static List<WeakReference<ClassLoader>> versions() {
    return (List<WeakReference<ClassLoader>>)
        System.getProperties()
            .computeIfAbsent(
                "LeakTestScript",
                key -> new java.util.concurrent.CopyOnWriteArrayList<WeakReference<ClassLoader>>());
  }
}
