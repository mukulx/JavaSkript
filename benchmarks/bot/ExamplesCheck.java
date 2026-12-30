import java.util.List;
import java.util.function.Predicate;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.game.*;

/**
 * Uses the bundled examples and helpers like a player and looks at what the server sends back.
 * Needs all examples enabled, the economy module set to builtin, and Helper and Guest as names that
 * are free. Helper becomes an operator.
 *
 * <p>Arguments: the port, the pipe that the console of the server reads, and folia or paper.
 */
public class ExamplesCheck {

  private static int port;
  private static java.nio.file.Path console;
  private static final List<String> FAILED = new java.util.concurrent.CopyOnWriteArrayList<>();
  private static Bot bot;
  private static Bot guest;

  interface Check {
    void run() throws Exception;
  }

  public static void main(String[] args) throws Exception {
    port = Integer.parseInt(args[0]);
    console = java.nio.file.Path.of(args[1]);
    boolean folia = args.length > 2 && args[2].equals("folia");

    console("op Helper");
    bot = newPlayer("Helper", "Red");
    guest = newPlayer("Guest", "Red");
    check("join messages", ExamplesCheck::joinMessages);
    check("sidebar", ExamplesCheck::sidebar);
    check("boss bars", ExamplesCheck::bossBars);
    check("action bars", ExamplesCheck::actionBars);
    check("titles", ExamplesCheck::titles);
    check("sounds", ExamplesCheck::sounds);
    check("particles", ExamplesCheck::particles);
    check("menus", ExamplesCheck::menus);
    check("shop", ExamplesCheck::shop);
    check("menu with players", ExamplesCheck::playerMenu);
    check("dialogs of the builders", ExamplesCheck::dialogs);
    check("forms", ExamplesCheck::forms);
    check("holograms", ExamplesCheck::holograms);
    check("moving holograms", ExamplesCheck::movingHolograms);
    check("npcs", ExamplesCheck::npcs);
    check("items", ExamplesCheck::items);
    check("commands and suggestions", ExamplesCheck::commands);
    check("permissions", ExamplesCheck::permissions);
    check("chat", ExamplesCheck::chat);
    check("cooldowns", ExamplesCheck::cooldowns);
    check("config, database, variables", ExamplesCheck::storage);
    check("economy", ExamplesCheck::economy);
    check("teams", ExamplesCheck::teams);
    check("scheduler", ExamplesCheck::scheduler);
    if (!folia) {
      check("advancements", ExamplesCheck::advancements);
    }
    check("songs", ExamplesCheck::songs);
    check("resource pack", ExamplesCheck::resourcePack);
    check("extra inventory", ExamplesCheck::extraInventory);
    check("before joining example", ExamplesCheck::beforeJoin);
    check("rejoin", ExamplesCheck::rejoin);
    check("reload all while online", ExamplesCheck::reload);
    check("unreadable packets", () -> that(bot.unreadable.isEmpty(), bot.unreadable.toString()));
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  private static void check(String name, Check check) {
    if (!name.contains(System.getenv().getOrDefault("ONLY", ""))) {
      return;
    }
    try {
      check.run();
      Bot.log("ok     " + name);
    } catch (Throwable t) {
      FAILED.add(name);
      Bot.log("FAILED " + name + ": " + t);
    }
  }

  private static void that(boolean right, String what) {
    if (!right) {
      throw new AssertionError(what);
    }
  }

  static void console(String line) throws Exception {
    java.nio.file.Files.writeString(console, line + "\n", java.nio.file.StandardOpenOption.WRITE);
  }

  /** Run a command and wait for what it should do. */
  private static void does(String command, String what, Predicate<Bot> done) throws Exception {
    bot.command(command);
    bot.await(command + " -> " + what, 6, done);
  }

  private static void says(String command, String answer) throws Exception {
    int before = bot.chat.size();
    bot.command(command);
    try {
      bot.await(command, 6, b -> since(b, before).contains(answer));
    } catch (AssertionError e) {
      throw new AssertionError(
          "/" + command + " should say '" + answer + "' but said " + since(bot, before));
    }
  }

  private static String since(Bot of, int before) {
    // A copy, as lines arrive meanwhile
    List<String> chat = List.copyOf(of.chat);
    return String.join(" / ", chat.subList(Math.min(before, chat.size()), chat.size()));
  }

  // ==========================================

  private static void joinMessages() throws Exception {
    for (String text :
        List.of(
            "Welcome, Helper", // WelcomeScript
            "Write Java in script files", // Example, for operators
            "You joined 1 times", // DatabaseExample
            "Server joins:", // LifecycleExample
            "Double XP weekend!", // SharedVariablesAndEventsExample
            "Type /hub", // FormExample
            "works on Paper and Folia")) { // FoliaCompatibleExample
      bot.await(text, b -> b.heard(text));
    }
    bot.await("title", b -> b.titles.contains("WELCOME")); // EventAndPlayerExample
  }

  private static void sidebar() throws Exception {
    bot.await("title", b -> "My Server".equals(b.sidebarTitle));
    bot.await("lines", b -> b.sidebarLines.values().stream().anyMatch(l -> l.contains("Coins: ")));
    guest.await("title", b -> "My Server".equals(b.sidebarTitle));
    that(bot.sidebarLines.size() >= 5, bot.sidebarLines.toString());
  }

  private static void bossBars() throws Exception {
    does("bossbarexample simple", "bar", b -> b.bars.containsValue("Hello"));
    does("bossbarexample hide", "gone", b -> b.bars.isEmpty());
    does("bossbarexample builder", "bar", b -> b.bars.containsValue("Custom bar"));
    does("bossbarexample hide", "gone", b -> b.bars.isEmpty());
    does("bossbarexample timed", "bar", b -> b.bars.containsValue("Gone in 5 seconds"));
    bot.await("the timed bar to end", 8, b -> b.bars.isEmpty());
    does("bossbarexample loading", "text", b -> b.bars.containsValue("Loading 30%"));
    does("bossbarexample hide", "gone", b -> b.bars.isEmpty());
    does("bossbarexample everyone", "bar", b -> b.bars.containsValue("Hello everyone!"));
    guest.await("bar of everyone", b -> b.bars.containsValue("Hello everyone!"));
    does(
        "bossbarexample countdown",
        "bar",
        b -> b.bars.values().stream().anyMatch(t -> t.contains("Countdown")));
    does("bossbarexample hide", "gone", b -> b.bars.isEmpty());
  }

  private static void actionBars() throws Exception {
    does(
        "actionbarexample simple",
        "text",
        b -> b.actionBars.stream().anyMatch(t -> t.contains("Hello")));
    does(
        "actionbarexample progress",
        "text",
        b -> b.actionBars.stream().anyMatch(t -> t.contains("Power") && t.contains("75")));
    does("actionbarexample health", "text", b -> !b.actionBars.isEmpty());
    does(
        "actionbarexample rainbow",
        "text",
        b -> b.actionBars.stream().filter(t -> t.contains("Rainbow text!")).count() > 3);
    does(
        "actionbarexample stay",
        "text",
        b -> b.actionBars.stream().filter(t -> t.contains("Until you use")).count() > 1);
    does("actionbarexample clear", "empty", b -> b.actionBars.getLast().isEmpty());
    int now = bot.actionBars.size();
    Thread.sleep(2500);
    that(bot.actionBars.size() == now, "went on after clear: " + bot.actionBars.getLast());
  }

  private static void titles() throws Exception {
    does(
        "titleexample simple",
        "title",
        b -> b.titles.contains("Title") && b.titles.contains("and subtitle"));
    does("titleexample slow", "title", b -> b.titles.contains("Take your time"));
    does(
        "titleexample success",
        "title",
        b -> b.titles.stream().anyMatch(t -> t.contains("It worked!")));
    does(
        "titleexample error",
        "title",
        b -> b.titles.stream().anyMatch(t -> t.contains("Something went wrong!")));
    does("titleexample everyone", "title", b -> b.titles.contains("Hello"));
    guest.await("title of everyone", b -> b.titles.contains("Hello"));
    does("titleexample clear", "cleared", b -> b.last(ClientboundClearTitlesPacket.class) != null);
  }

  private static void sounds() throws Exception {
    does("soundexample simple", "sound", b -> b.sounds.contains("entity.experience_orb.pickup"));
    does("soundexample loud", "sound", b -> b.sounds.contains("block.bell.use"));
    does("soundexample place", "sound", b -> b.sounds.contains("entity.lightning_bolt.thunder"));
    does("soundexample everyone", "sound", b -> b.sounds.contains("entity.ender_dragon.growl"));
    guest.await("sound of everyone", b -> b.sounds.contains("entity.ender_dragon.growl"));
    does(
        "soundexample melody",
        "4 notes",
        b -> b.sounds.stream().filter("block.note_block.harp"::equals).count() >= 4);
    does("soundexample success", "sound", b -> b.sounds.size() > 8);
    does("soundexample error", "sound", b -> b.sounds.size() > 9);
    does("soundexample stop", "stop", b -> b.last(ClientboundStopSoundPacket.class) != null);
  }

  private static void particles() throws Exception {
    java.util.Map<String, String> demos = new java.util.LinkedHashMap<>();
    demos.put("hearts", "heart");
    demos.put("dust", "dust");
    demos.put("fade", "dust_color_transition");
    demos.put("item", "item");
    demos.put("block", "block");
    demos.put("ring", "flame");
    demos.put("burst", "end_rod");
    demos.put("helix", "dust");
    demos.put("heart", "dust");
    demos.put("portal", "dust");
    demos.put("wave", "flame");
    demos.put("beam", "electric_spark");
    for (var demo : demos.entrySet()) {
      bot.particles.clear();
      does(
          "particledemo " + demo.getKey(),
          demo.getValue(),
          b -> b.particles.contains(demo.getValue()));
    }
    bot.await("the end of the wave", b -> b.heard("Boom!"));
    does("particledemo clear", "nothing", b -> true);
    does("particledemo halo", "end_rod", b -> b.particles.contains("end_rod"));
    does("particledemo halo_off", "nothing", b -> true);
    Thread.sleep(500);
    bot.particles.clear();
    Thread.sleep(700);
    that(!bot.particles.contains("end_rod"), "the halo goes on");
    bot.particles.clear();
    does("particledemo geyser", "particles", b -> !b.particles.isEmpty());
    says("showparticle nonsense", "nonsense");
  }

  private static void click(String item) throws Exception {
    bot.await("item " + item, b -> b.slotOf(item) >= 0);
    bot.click(bot.slotOf(item), 0);
  }

  private static void menus() throws Exception {
    does("guiexample", "menu", b -> b.menuTitle.equals("Menu examples"));
    click("Kits");
    bot.await("kits", b -> b.menuTitle.equals("Kits"));
    click("Fighter");
    bot.await(
        "the sword",
        b ->
            b.heard("Have fun!")
                && b.inventory.values().stream()
                    .anyMatch(
                        i -> i.contains("Iron Sword") || i.contains("item.minecraft.iron_sword")));
    does("guiexample", "menu", b -> b.menuTitle.equals("Menu examples"));
    click("All blocks");
    bot.await("blocks", b -> b.menuTitle.equals("Blocks") && b.menu.size() > 40);
    String first = bot.menu.get(0);
    bot.await("next page button", b -> b.menu.values().stream().anyMatch(i -> i.contains("Next")));
    int next =
        bot.menu.entrySet().stream()
            .filter(e -> e.getValue().contains("Next"))
            .findFirst()
            .get()
            .getKey();
    bot.click(next, 0);
    bot.await("page 2", b -> b.menu.get(0) != null && !b.menu.get(0).equals(first));
    bot.click(0, 0);
    bot.await("click on a block", b -> b.heard("You clicked"));
    that(
        bot.inventory.values().stream().noneMatch(i -> i.equals(first)),
        "took an item out of the menu");
    bot.closeMenu();
  }

  private static void shop() throws Exception {
    does("shop", "menu", b -> b.menuTitle.equals("Shop"));
    bot.await("live item", b -> b.menu.values().stream().anyMatch(i -> i.endsWith(" coins")));
    int before = bot.chat.size();
    click("Diamond");
    bot.await(
        "an answer",
        b ->
            since(b, before).contains("You need 100 coins") || since(b, before).contains("Bought"));
    bot.closeMenu();
  }

  private static void playerMenu() throws Exception {
    does("players", "menu", b -> b.menuTitle.equals("Players") && b.slotOf("Guest") >= 0);
    click("Guest");
    bot.await("an answer", b -> b.heard("Guest has "));
    click("Back");
    bot.await("the shop", b -> b.menuTitle.equals("Shop"));
    bot.closeMenu();
  }

  private static void dialogs() throws Exception {
    does("dialogexample", "dialog", b -> b.dialogText().startsWith("Server menu"));
    that(bot.dialogText().contains("Hello Helper"), bot.dialogText());
    bot.press("Notice");
    bot.await("notice", b -> b.dialogText().contains("Just a message"));
    does("dialogexample", "dialog", b -> b.dialogText().startsWith("Server menu"));
    bot.press("Reset");
    bot.await("confirmation", b -> b.dialogText().startsWith("Reset everything?"));
    bot.press("Yes");
    bot.await("the answer", b -> b.heard("Reset!"));
    does("dialogexample", "dialog", b -> b.dialogText().startsWith("Server menu"));
    bot.press("Settings");
    bot.await("settings", b -> b.dialogText().startsWith("Settings"));
    bot.press("Save", java.util.Map.of("nickname", "Bob", "volume", 40f));
    bot.await("saved", b -> b.heard("Saved Bob, volume 40.0"));
  }

  private static void forms() throws Exception {
    does(
        "hub",
        "form",
        b -> b.dialogText().startsWith(" Server Hub") || b.dialogText().contains("Server Hub"));
    bot.press(label("Settings"));
    bot.await("settings", b -> b.dialogText().startsWith("Settings"));
    bot.press(label("Save"), java.util.Map.of("nick", "ab"));
    bot.await("error", b -> b.dialogText().contains("The nickname is too short"));
    bot.press(label("Save"), java.util.Map.of("nick", "Robert", "color", "Green"));
    bot.await("saved", b -> b.heard("Saved. Your color is Green"));
    does("hub", "form", b -> b.dialogText().contains("Server Hub"));
    bot.press(label("Players"));
    bot.await("players", b -> b.dialogText().startsWith("Players"));
    bot.press(label("Guest"));
    bot.await("answer", b -> b.chat.stream().filter(l -> l.contains("Guest has ")).count() > 1);
    does("nick", "form", b -> b.dialogText().startsWith("Your new name?"));
    bot.press("OK", java.util.Map.of("answer", "Bobby"));
    bot.await("renamed", b -> b.heard("You are now Bobby"));
  }

  /** The label of the button that ends with a text; icons come before it. */
  private static String label(String end) {
    return label(bot, end);
  }

  private static String label(Bot of, String end) {
    var window = of.dialog;
    for (var element : window.getAsJsonArray("actions")) {
      String label = Bot.plain(element.getAsJsonObject().get("label"));
      if (label.endsWith(end)) {
        return label;
      }
    }
    throw new AssertionError("No button " + end + " in " + window);
  }

  private static long count(String type) {
    return bot.entities.values().stream().filter(type::equals).count();
  }

  private static void holograms() throws Exception {
    does(
        "hologramexample text",
        "text",
        b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("MY SERVER")));
    bot.await(
        "a live line", b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("Online: 2")));
    does("hologramexample item", "item", b -> count("item_display") > 0);
    does("hologramexample block", "block", b -> count("block_display") > 0);
    does(
        "hologramexample clear",
        "gone",
        b -> count("text_display") + count("item_display") + count("block_display") == 0);
  }

  private static void movingHolograms() throws Exception {
    does("holodemo crate", "crate", b -> count("item_display") == 1 && count("interaction") == 1);
    bot.attack(entity("interaction"));
    bot.await("the reward", b -> b.heard("You found 3 diamonds!"));
    bot.await("it to go", b -> count("item_display") + count("interaction") == 0);
    does("holodemo door", "door", b -> count("block_display") == 2 && count("interaction") == 1);
    int block = entity("block_display");
    double closed = bot.positionOf(block).y;
    bot.use(entity("interaction"));
    bot.await("open", b -> Math.abs(b.positionOf(block).y - closed - 2) < 0.01);
    bot.await("closed again", b -> Math.abs(b.positionOf(block).y - closed) < 0.01);
    does("holodemo clear", "gone", b -> count("block_display") == 0);
    does("holodemo coin", "coin", b -> count("item_display") == 1);
    bot.await("the coin to go", b -> count("item_display") == 0);
    does("holodemo button", "button", b -> count("interaction") == 1);
    bot.use(entity("interaction"));
    bot.await(
        "a vote", b -> b.entityTexts.values().stream().anyMatch(t -> t.contains("Votes: 1")));
    does("holodemo clear", "gone", b -> count("text_display") + count("interaction") == 0);
  }

  private static int entity(String type) {
    return bot.entities.entrySet().stream()
        .filter(e -> e.getValue().equals(type))
        .findFirst()
        .get()
        .getKey();
  }

  private static void npcs() throws Exception {
    does("mannequinexample trader", "npc", b -> count("mannequin") == 1);
    int npc =
        bot.entities.entrySet().stream()
            .filter(e -> e.getValue().equals("mannequin"))
            .findFirst()
            .get()
            .getKey();
    Thread.sleep(300);
    bot.use(npc);
    bot.await("the npc to talk", b -> b.heard("[Trader] Hello"));
    does("mannequinexample statue", "npc", b -> count("mannequin") == 2);
    does("mannequinexample guard", "npc", b -> count("mannequin") == 3);
    bot.await("the guard to walk", b -> !b.all(ClientboundMoveEntityPacket.class).isEmpty());
    int guard =
        bot.entities.entrySet().stream()
            .filter(e -> e.getValue().equals("mannequin"))
            .mapToInt(java.util.Map.Entry::getKey)
            .max()
            .getAsInt();
    Thread.sleep(300);
    bot.use(guard);
    bot.await("the conversation", b -> b.heard("Halt!") || b.dialogText().contains("Halt!"));
    does("mannequinexample clear", "gone", b -> count("mannequin") == 0);
  }

  private static void items() throws Exception {
    for (var item :
        java.util.Map.of(
                "sword", "EXCALIBUR", "tunic", "Royal tunic", "potion", "Elixir of the wind")
            .entrySet()) {
      does(
          "customitem " + item.getKey(),
          item.getValue(),
          b -> b.inventory.values().stream().anyMatch(i -> i.endsWith(item.getValue())));
    }
    says("customitem book", "Have fun!");
    for (String item : List.of("snack", "tea", "guard", "crown", "wings", "charm", "drill")) {
      says("special " + item, "Have fun!");
    }
    does(
        "hyperion",
        "blade",
        b -> b.inventory.values().stream().anyMatch(i -> i.endsWith("Hyperion Blade")));
    does("titan", "zombie", b -> count("zombie") > 0);
    bot.command("kill @e[type=zombie]");
    bot.await("the drops", b -> b.heard("Inferno Titan was defeated!"));
    says("givexp Helper 25", "Gave 25 XP to Helper");
    bot.await("experience", b -> b.experience >= 25);
  }

  private static void commands() throws Exception {
    says("mywarp set home", "Warp saved");
    that(bot.tab("/mywarp ").contains("home"), "suggestions " + bot.suggestions);
    that(
        bot.tab("/particledemo he").containsAll(List.of("hearts", "helix", "heart")),
        "suggestions " + bot.suggestions);
    says("mywarp home", "Welcome to home");
    says("mywarp delete home", "Warp deleted");
    says("givexp Helper 5000", "1000");
    says("heal", "You have been healed");
    says("fly", "Flight DISABLED");
    says("fly", "Flight ENABLED");
    says("announce Hello all", "Announcement sent");
    guest.await("the announcement", b -> b.titles.contains("Hello all"));
    says("multiclassexample", "Guest is here for");
    says("quest", "Quest done: Dragon hunt (+$50");
  }

  private static void permissions() throws Exception {
    says("permissionexample", "example.vip");
    int before = guest.chat.size();
    guest.command("viponly");
    guest.command("givexp Guest 1");
    Thread.sleep(700);
    that(
        !since(guest, before).contains("Hello VIP") && !since(guest, before).contains("Gave 1 XP"),
        since(guest, before));
  }

  private static void chat() throws Exception {
    says("chatdemo buttons", "[Help] [Message] [Copy IP] [Website] [Surprise]");
    says("chatdemo confirm", "Buy the fly perk?");
    says("chatdemo pages", "Warp 6");
    says("chatdemo centered", "EVENT");
    says("chatdemo question", "Your title?");
    int before = guest.chat.size();
    bot.say("The Great");
    bot.await("the answer", b -> b.heard("Title: The Great"));
    says("chatdemo number", "Bet 1 to 1000");
    bot.say("5000");
    Thread.sleep(300);
    bot.say("250");
    bot.await("the bet", b -> b.heard("Bet: 250"));
    that(
        !since(guest, before).contains("The Great") && !since(guest, before).contains("250"),
        "others saw the answer");
    bot.say("hello there");
    guest.await("normal chat", b -> b.heard("hello there"));
    // The hidden command behind a button
    String action = click(bot, "Surprise");
    bot.command(action);
    bot.await("the button", b -> b.heard("Boo!"));
  }

  /** The command behind a button in the chat. */
  private static String click(Bot of, String label) {
    for (ClientboundSystemChatPacket packet :
        of.all(ClientboundSystemChatPacket.class).reversed()) {
      String found = find(packet.content(), label);
      if (found != null) {
        return found;
      }
    }
    throw new AssertionError("No button " + label);
  }

  private static String find(net.minecraft.network.chat.Component text, String label) {
    var click = text.getStyle().getClickEvent();
    if (click instanceof net.minecraft.network.chat.ClickEvent.RunCommand run
        && text.getString().contains(label)) {
      return run.command();
    }
    for (var part : text.getSiblings()) {
      String found = find(part, label);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private static void cooldowns() throws Exception {
    does("fireball", "fireball", b -> b.actionBars.stream().anyMatch(t -> t.contains("Fireball")));
    says("fireball", "Wait ");
    says("party", "starts a party!");
    says("party", "Wait ");
  }

  private static void storage() throws Exception {
    says("configexample", "Uses: 1");
    says("configexample", "Uses: 2");
    says("quest", "quest number ");
  }

  private static void economy() throws Exception {
    says("eco set Helper 100", "Helper has $100");
    says("pay Guest 30", "to Guest");
    guest.await("money", b -> b.heard("You got $30"));
    says("balance", "Helper: $70");
    says("pay Guest 5000", "");
    says("balance Guest", "$30");
    says("baltop", "#1 Helper");
    says("eco take Helper 70", "Helper has $0");
  }

  private static void teams() throws Exception {
    says("team create Wolves", "Wolves");
    that(
        bot.chat.stream().filter(l -> l.contains("Wolves") && l.contains("created")).count() == 1,
        "said it twice");
    says("team invite Guest", "Guest");
    guest.await("the invite", b -> b.heard("invited to join Wolves"));
    guest.command("team join Wolves");
    bot.await("the member", b -> b.heard("Guest has joined the team"));
    int before = guest.chat.size();
    bot.command("team chat hey wolves");
    guest.await("team chat", b -> since(b, before).contains("hey wolves"));
    says("team info", "Wolves");
    says("team sethome", "home");
    says("team home", "eleport");
    says("team ff", "");
    guest.command("team leave");
    bot.await("the member left", b -> b.heard("Guest has left the team"));
    says("team disband", "disbanded");
    says("myteam create Bears", "");
    says("myteam", "Bears");
    says("team disband", "disbanded");
  }

  private static void scheduler() throws Exception {
    does("countdown", "steps", b -> b.actionBars.contains("Countdown: 3"));
    bot.await("the end", 8, b -> b.actionBars.contains("Go!"));
    says("calculate", "Result: 5000000050000000");
  }

  private static void advancements() throws Exception {
    console("advancement revoke Helper everything");
    Thread.sleep(300);
    does("advancementexample grant", "announcement", b -> b.heard("Dragon Slayer"));
    says("advancementexample progress", "Geologist: 0%");
    says("advancementexample diamond", "");
    says("advancementexample progress", "Geologist: 50%");
    says("advancementexample netherite", "Geologist");
    int before = bot.all(ClientboundUpdateAdvancementsPacket.class).size();
    does(
        "advancementexample toast",
        "toast",
        b -> b.all(ClientboundUpdateAdvancementsPacket.class).size() > before);
    says("advancementexample revoke", "");
  }

  /** A small song of an old and of a new Note Block Studio. */
  private static void songs() throws Exception {
    var folder = console.toAbsolutePath().resolveSibling("plugins/JavaSkript/songs");
    java.nio.file.Files.createDirectories(folder);
    for (int version : new int[] {0, 4}) {
      var out = java.nio.ByteBuffer.allocate(300).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      if (version > 0) {
        out.putShort((short) 0).put((byte) version).put((byte) 16);
      }
      out.putShort((short) 10).putShort((short) 1); // length and layers
      for (String text : List.of("Title", "Me", "", "")) {
        out.putInt(text.length()).put(text.getBytes());
      }
      out.putShort((short) 1000).put(new byte[23]).putInt(0);
      if (version > 0) {
        out.putInt(0);
      }
      for (int note = 0; note < 3; note++) {
        out.putShort((short) 2).putShort((short) 1).put((byte) 7).put((byte) (45 + note));
        if (version > 0) {
          out.putInt(0);
        }
        out.putShort((short) 0);
      }
      out.putShort((short) 0);
      java.nio.file.Files.write(
          folder.resolve("v" + version + ".nbs"),
          java.util.Arrays.copyOf(out.array(), out.position()));
    }
    says("nbsplayer reload", "Songs: v0, v4");
    for (String song : List.of("v0", "v4")) {
      long before = bells();
      says("nbsplayer play " + song, "by Me");
      bot.await("three notes", b -> bells() == before + 3);
    }
  }

  private static long bells() {
    return bot.sounds.stream().filter("block.note_block.bell"::equals).count();
  }

  private static void resourcePack() throws Exception {
    bot.await("the pack", b -> b.last(ClientboundResourcePackPushPacket.class) != null);
    String url = bot.last(ClientboundResourcePackPushPacket.class).url();
    try (var in =
        java.net.URI.create(url).toURL().openConnection(java.net.Proxy.NO_PROXY).getInputStream()) {
      byte[] pack = in.readAllBytes();
      that(pack.length > 100 && pack[0] == 'P' && pack[1] == 'K', "not a pack: " + pack.length);
    }
    does("ruby", "item", b -> b.inventory.values().stream().anyMatch(i -> i.endsWith("Ruby")));
  }

  private static void extraInventory() throws Exception {
    does("extrainventory", "window", b -> b.menuTitle.equals("Extra Inventory"));
    bot.closeMenu();
    Thread.sleep(300);
    does("extrainventory", "window", b -> b.menuTitle.equals("Extra Inventory"));
    bot.closeMenu();
  }

  /** Join for the first time, which BeforeJoinExample has questions for. */
  private static Bot newPlayer(String name, String team) throws Exception {
    Bot fresh = new Bot(name, port);
    fresh.await("rules", 20, b -> b.dialogText().startsWith("Rules"));
    fresh.press("I agree");
    fresh.await("details", b -> b.dialogText().startsWith("Welcome, " + name));
    fresh.press(label(fresh, "Join"), java.util.Map.of("team", team));
    return fresh.await("joining", 20, b -> b.playing);
  }

  private static void beforeJoin() throws Exception {
    try (Bot fresh = newPlayer("Newcomer", "Blue")) {
      fresh.await("the answers", b -> b.heard("Welcome to team Blue!"));
    }
    Thread.sleep(500);
    try (Bot again = new Bot("Newcomer", port)) {
      again.await("joining without questions", b -> b.playing);
      that(again.dialogs == 0, "asked again");
    }
  }

  private static void rejoin() throws Exception {
    does("bossbarexample simple", "bar", b -> b.bars.containsValue("Hello"));
    bot.command("actionbarexample stay");
    Thread.sleep(300);
    bot.close();
    Thread.sleep(500);
    bot = new Bot("Helper", port).await("joining", b -> b.playing);
    bot.await("sidebar", b -> "My Server".equals(b.sidebarTitle));
    bot.await("second join", b -> b.heard("You joined 2 times"));
    does("bossbarexample simple", "bar after rejoining", b -> b.bars.containsValue("Hello"));
    does("bossbarexample hide", "gone", b -> b.bars.isEmpty());
    says("hub", "");
    bot.await("form after rejoining", b -> b.dialogText().contains("Server Hub"));
  }

  private static void reload() throws Exception {
    does("bossbarexample simple", "bar", b -> b.bars.containsValue("Hello"));
    does("hologramexample text", "hologram", b -> count("text_display") > 0);
    does("mannequinexample statue", "npc", b -> count("mannequin") == 1);
    does("guiexample", "menu", b -> b.menuTitle.equals("Menu examples"));
    bot.command("actionbarexample stay");
    Thread.sleep(300);
    console("js reload all");
    bot.await("the bar to go", b -> b.bars.isEmpty());
    bot.await("the hologram to go", b -> count("text_display") == 0);
    bot.await("the npc to go", b -> count("mannequin") == 0);
    bot.await("the menu to close", b -> b.menuTitle.isEmpty());
    Thread.sleep(4000);
    bot.await("the sidebar to come back", b -> "My Server".equals(b.sidebarTitle));
    int now = bot.actionBars.size();
    Thread.sleep(2500);
    that(bot.actionBars.size() == now, "the action bar went on: " + bot.actionBars.getLast());
    says("heal", "You have been healed");
    does("shop", "menu", b -> b.menuTitle.equals("Shop"));
    that(!bot.closed, "disconnected");
  }
}
