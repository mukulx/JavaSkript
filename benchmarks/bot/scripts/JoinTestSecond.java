// A second script with a question, asked after JoinTestScript.

@FoliaSupport
public class JoinTestSecond extends Script {

  @Override
  public void onEnable() {
    dialogs
        .beforeJoin(
            p -> {
              if (p.name().equals("Notice")) {
                p.form("Second").toggle("ok", "OK", true).button("Fine", p::allow).open();
              }
            })
        .order(5);
  }
}
