// Marked with @PaperOnly, because the Bukkit scheduler does not exist on Folia. The script is
// skipped there. Better: use later(...), which works on both.

@PaperOnly
public class PaperOnlyExample extends Script {

  @Override
  public void onEnable() {
    on(
        PlayerJoinEvent.class,
        e ->
            Bukkit.getScheduler()
                .runTaskLater(
                    JavaSkriptPlugin.getInstance(),
                    () -> send(e.getPlayer(), "<red>This only works on Paper!"),
                    100));
  }
}
