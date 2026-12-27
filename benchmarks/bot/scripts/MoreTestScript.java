
// What the examples do not use, for MoreCheck: /more <step>. Every step answers "done <step>",
// and "BAD ..." for each thing that went wrong.

@FoliaSupport
public class MoreTestScript extends Script {

  private final Map<String, Consumer<Player>> steps = new TreeMap<>();
  private final Map<UUID, Integer> timers = new ConcurrentHashMap<>();
  private PDCHelper pdc;
  private TitleHelper titles;
  private SoundHelper sounds;
  private RecipeHelper recipes;
  private Hologram hologram;
  private CustomMannequin npc;
  private TaskHandle timer;
  private int seconds;

  @Override
  public void onEnable() {
    steps.put("effects", this::effects);
    steps.put("titles", this::titles);
    steps.put("sounds", this::sounds);
    steps.put("bars", this::bars);
    steps.put("actionbars", this::actionBars);
    steps.put("data", this::itemData);
    steps.put("items", this::items);
    steps.put(
        "pager",
        p ->
            chat.pager(p, "Numbers", numbers())
                .pageSize(5)
                .formatter((i, n) -> "entry " + n)
                .send(1));
    steps.put(
        "number",
        p -> chat.promptInteger(p, "A number?", 1, 10, (who, n) -> send(who, "number is " + n)));
    steps.put(
        "question",
        p ->
            chat.confirm(p)
                .question("Sure?")
                .accept("[YES]", w -> send(w, "accepted"))
                .deny("[NO]", w -> send(w, "denied"))
                .send());
    steps.put(
        "late",
        p ->
            chat.confirm(p)
                .question("Quick?")
                .accept(w -> {})
                .timeout(Duration.ofSeconds(1))
                .onTimeout(w -> send(w, "too late"))
                .send());
    steps.put("holo", this::holo);
    steps.put("holo2", this::holo2);
    steps.put("holo3", p -> hologram.teleport(p.getLocation().add(3, 0, 3)));
    steps.put("holo4", p -> holograms.removeAll());
    steps.put("npc", this::npc);
    steps.put("npcHide", p -> npc.hideFrom(p));
    steps.put("npcShow", p -> npc.visibleToAll());
    steps.put("npcWalk", p -> npc.walkTo(p.getLocation().add(4, 0, 0), who -> send(p, "arrived")));
    steps.put("npcTeleport", p -> npc.teleport(p.getLocation().add(2, 0, 2)));
    steps.put("npcGone", p -> npc.remove());
    steps.put("scheduler", this::scheduler);
    steps.put("events", this::eventBus);
    steps.put("dialogList", this::dialogList);
    steps.put("links", p -> dialogs.serverLinks("Links").exitAction("Back").send(p));
    steps.put(
        "input",
        p -> dialogs.input(p, "Name", "Your name?", (text, who) -> send(who, "typed " + text)));
    steps.put(
        "confirm",
        p ->
            dialogs.confirm(
                p, "Sure?", "Really", w -> send(w, "it is yes"), w -> send(w, "it is no")));
    steps.put("closeDialog", p -> dialogs.close(p));
    steps.put("menu", this::menus);
    steps.put("sidebar", p -> seconds++);
    steps.put(
        "teamPrefix",
        p -> {
          Team team = Teams.get(p).get();
          team.setPrefix("<gold>[O] ");
          team.setMaxSize(1);
          Teams.save(team);
        });
    steps.put("teamSize", p -> Teams.get(p).get().setMaxSize(2));
    steps.put("variables", this::variables);

    commands
        .create("more")
        .argument(CommandArgs.string("step"))
        .executesPlayer(
            (player, ctx) -> {
              String step = ctx.getString("step");
              try {
                steps.get(step).accept(player);
              } catch (Throwable t) {
                send(player, "BAD " + step + " " + t);
                Bukkit.getLogger().log(java.util.logging.Level.WARNING, "[More] " + step, t);
              }
              send(player, "done " + step);
            })
        .register();
    commands
        .create("morehttp")
        .argument(CommandArgs.integer("port"))
        .executesPlayer((player, ctx) -> http(player, "http://127.0.0.1:" + ctx.getInt("port")))
        .register();
    commands
        .create("moreargs")
        .argument(CommandArgs.player("who"))
        .argument(CommandArgs.integer("amount", 1, 64))
        .argument(CommandArgs.greedyString("text"))
        .executesPlayer(
            (p, ctx) ->
                send(
                    p,
                    ctx.getPlayer("who").getName()
                        + "+"
                        + ctx.getInt("amount")
                        + "+"
                        + ctx.getString("text")))
        .register();
  }

  private void expect(Player player, String what, Object expected, Object actual) {
    if (!Objects.deepEquals(expected, actual)) {
      send(player, "BAD " + what + ": " + actual + " instead of " + expected);
    }
  }

  private static List<Integer> numbers() {
    return java.util.stream.IntStream.rangeClosed(1, 12).boxed().toList();
  }

  private void effects(Player p) {
    Players.speed(p, 30, 1);
    Players.poison(p, 30);
    Players.nightVision(p, 30);
    Players.addEffect(p, "jump_boost", 30, 2);
    expect(p, "speed", true, Players.hasEffect(p, PotionEffectType.SPEED));
    expect(p, "speed level", 1, Players.getEffect(p, PotionEffectType.SPEED).get().getAmplifier());
    expect(p, "by name", true, Players.hasEffect(p, "jump_boost"));
    Players.clearNegativeEffects(p);
    expect(p, "poison cleared", false, Players.hasEffect(p, "poison"));
    expect(p, "others stay", 3, Players.getActiveEffects(p).size());
    Players.removeEffect(p, "speed");
    expect(p, "removed", false, Players.hasEffect(p, "speed"));
    Players.clearEffects(p);
    expect(p, "all cleared", 0, Players.getActiveEffects(p).size());
    p.setHealth(5);
    p.setFoodLevel(3);
    Players.heal(p);
    Players.feed(p);
    expect(p, "health", 20.0, p.getHealth());
    expect(p, "food", 20, p.getFoodLevel());
    Players.msg(p, "<gold>first", "&bsecond");
  }

  private void titles(Player p) {
    titles.send(p, "plain title", "plain sub");
    titles.sendMini(p, "<red>mini title", "<gray>mini sub", 5, 20, 5);
    titles.builder().titleMini("<gold>built").subtitle("below").times(1, 20, 1).send(p);
    titles.sendTo(List.of(p), "to some");
    p.showTitle(TitleHelper.Quick.success("it worked"));
    titles.broadcast("to all");
    titles.reset(p);
  }

  private void sounds(Player p) {
    sounds.play(p, Sound.ENTITY_CAT_AMBIENT);
    sounds.play(p, "block.anvil.land", 1, 1);
    sounds.playAt(p.getLocation(), Sound.BLOCK_BELL_USE);
    sounds.playInRadius(p.getLocation(), 10, Sound.ENTITY_COW_AMBIENT);
    sounds.builder().sound("entity.pig.ambient").loud().high().play(p);
    SoundHelper.Quick.success(p);
    sounds.stop(p, Sound.ENTITY_CAT_AMBIENT);
    sounds.stopAll(p);
  }

  private void bars(Player p) {
    bossBars.showMini(p, "<red>One", 0.5f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
    expect(p, "bar showing", true, bossBars.isShowing(p));
    bossBars.updateTextMini(p, "<red>Two");
    bossBars.updateProgress(p, 0.25f);
    bossBars.updateColor(p, BossBar.Color.BLUE);
    later(p, 20, () -> bossBars.showTimed(p, "Short", 20));
  }

  private void actionBars(Player p) {
    actionBars
        .progressBar()
        .current(5)
        .max(10)
        .length(10)
        .prefix("P ")
        .showPercentage(true)
        .send(p);
    actionBars.gradient("rainbow").colors(NamedTextColor.RED, NamedTextColor.BLUE).bold().send(p);
    actionBars.sendAnimated(p, List.of("frame 1", "frame 2"), 5, Duration.ofSeconds(1));
  }

  private void itemData(Player p) {
    ItemStack item = new ItemStack(Material.STICK);
    UUID id = UUID.randomUUID();
    pdc.set(item, "text", "hello");
    pdc.set(item, "int", 7);
    pdc.set(item, "double", 1.5);
    pdc.set(item, "long", 1L << 40);
    pdc.set(item, "yes", true);
    pdc.set(item, "id", id);
    pdc.set(item, "list", List.of("a", "b"));
    pdc.set(item, "ints", new int[] {1, 2});
    expect(p, "text", "hello", pdc.getString(item, "text"));
    expect(p, "int", 7, pdc.getInt(item, "int"));
    expect(p, "double", 1.5, pdc.getDouble(item, "double"));
    expect(p, "long", 1L << 40, pdc.getLong(item, "long"));
    expect(p, "boolean", true, pdc.getBoolean(item, "yes"));
    expect(p, "uuid", id, pdc.getUUID(item, "id"));
    expect(p, "list", List.of("a", "b"), pdc.getStringList(item, "list"));
    expect(p, "int array", new int[] {1, 2}, pdc.getIntArray(item, "ints"));
    expect(p, "keys", 8, pdc.getKeys(item).size());
    pdc.remove(item, "int");
    expect(p, "removed", false, pdc.has(item, "int"));
    pdc.set(p, "coins", 12);
    expect(p, "player", 12, pdc.getInt(p, "coins"));
    pdc.remove(p, "coins");
    data(p).set("level", 3);
    data(p).add("level", 2);
    expect(p, "player data", 5, data(p).getInt("level"));
  }

  private void items(Player p) {
    p.getInventory().clear();
    Items.give(p, Items.of(Material.DIAMOND, 70).name("<aqua>Gem").glow());
    Items.give(p, Items.skull(p).name("Head"));
    expect(p, "count", 70, Items.count(p, Material.DIAMOND));
    expect(p, "take", true, Items.take(p, Material.DIAMOND, 66));
    expect(p, "left", 4, Items.count(p, Material.DIAMOND));
    expect(p, "take too many", false, Items.take(p, Material.DIAMOND, 5));
    expect(p, "still left", 4, Items.count(p, Material.DIAMOND));
  }

  private void holo(Player p) {
    hologram =
        holograms
            .create(p.getLocation().add(2, 1, 0))
            .line("<gold>Line one")
            .line(() -> "Uptime " + System.nanoTime())
            .item(new ItemStack(Material.DIAMOND))
            .block(Material.GOLD_BLOCK)
            .billboard(org.bukkit.entity.Display.Billboard.VERTICAL)
            .shadow(true)
            .updateInterval(5)
            .spawn();
    expect(p, "lines", 4, hologram.getLinesCount());
    expect(p, "near", 1, holograms.findNearby(p.getLocation(), 10).size());
  }

  private void holo2(Player p) {
    hologram.setLine(0, "<red>Changed");
    hologram.removeLine(3);
    expect(p, "lines after removing", 3, hologram.getLinesCount());
  }

  private void npc(Player p) {
    npc =
        mannequins
            .create(p.getLocation().add(1, 0, 1))
            .name("<gold>Bob")
            .armor(
                Material.IRON_HELMET,
                Material.IRON_CHESTPLATE,
                Material.IRON_LEGGINGS,
                Material.IRON_BOOTS)
            .item(Material.DIAMOND_SWORD)
            .invulnerable()
            .onAttack((who, it) -> send(who, "ouch"))
            .onClick((who, it) -> send(who, "clicked bob"))
            .command("more sidebar")
            .spawn();
    npc.lookAt(p).swingMainHand().sneaking().glowing(true);
    expect(p, "npcs", 1, mannequins.getAll().size());
    expect(p, "npc helmet", Material.IRON_HELMET, npc.getHelmet().getType());
  }

  private void scheduler(Player p) {
    timers.put(p.getUniqueId(), 0);
    timer =
        every(
            2,
            () -> {
              if (timers.merge(p.getUniqueId(), 1, Integer::sum) == 5) {
                timer.cancel();
                later(10, () -> send(p, "timer ran " + timers.get(p.getUniqueId())));
              }
            });
    async(() -> send(p, "async on " + (Bukkit.isPrimaryThread() ? "main" : "another thread")));
    scheduler.runAtEntity(p, () -> send(p, "entity owned " + Bukkit.isOwnedByCurrentRegion(p)));
    scheduler.runAtEntityLater(
        p, () -> send(p, "entity later " + Bukkit.isOwnedByCurrentRegion(p)), 3);
    Location far = p.getLocation().add(1000, 0, 0);
    scheduler.runAtLocation(far, () -> send(p, "far owned " + Bukkit.isOwnedByCurrentRegion(far)));
    scheduler.runAsyncFuture(() -> {}).thenRun(() -> send(p, "future done"));
    scheduler.runLaterHandle(() -> send(p, "BAD cancelled task ran"), 3).cancel();
  }

  private void eventBus(Player p) {
    events.onCustom(
        "more:hello", e -> send(p, "bus " + e.get(0, String.class) + e.get(1, Integer.class)));
    events.onceCustom("more:hello", e -> e.setCancelled(true));
    expect(p, "cancelled", true, events.fire("more:hello", "x", 1).isCancelled());
    expect(p, "not cancelled", false, events.fire("more:hello", "y", 2).isCancelled());
    events.once(PlayerInteractEvent.class, e -> {});
    events
        .on(org.bukkit.event.player.AsyncPlayerChatEvent.class, e -> {})
        .expireAfter(5L)
        .onExpire(() -> send(p, "expired"));
    on(
            PlayerDropItemEvent.class,
            e -> {
              e.setCancelled(true);
              send(e.getPlayer(), "no dropping");
            })
        .filter(e -> e.getPlayer().equals(p))
        .maxExecutions(1);
  }

  private void dialogList(Player p) {
    dialogs
        .dialogList("Pick")
        .dialog(dialogs.notice("First", "one").build())
        .dialog(dialogs.notice("Second", "two").build())
        .columns(1)
        .exitAction("Leave")
        .send(p);
  }

  private void menus(Player p) {
    Menu second = menu("Second").item(0, Material.STONE, "stone").back(this::menus);
    menu("First", 3)
        .item(
            4,
            item(Material.APPLE, "Apple"),
            (Player who, ClickType type) -> send(who, "click " + type))
        .item(5, Material.ARROW, "Next", second::open)
        .live(6, who -> item(Material.CLOCK, "tick " + System.nanoTime()))
        .refresh(5)
        .onClose(who -> send(who, "closed first"))
        .open(p);
  }

  private void variables(Player p) {
    Variables.set("more.a", 1);
    expect(p, "increment", 3L, Variables.increment("more.a", 2L));
    Variables.setPersistent("more.b", "kept");
    expect(p, "persistent", "kept", Variables.getPersistentString("more.b", ""));
    Variables.remove("more.a");
    expect(p, "removed variable", false, Variables.has("more.a"));
  }

  private void http(Player p, String url) {
    Http.get(url + "/hello", (status, body) -> send(p, "got " + status + " " + body));
    Http.getJson(
        url + "/json", json -> send(p, "json " + json.getAsJsonObject().get("a").getAsInt()));
    Http.postJson(url + "/echo", Map.of("k", "v"))
        .thenAccept(answer -> send(p, "echo " + answer.body()));
    Http.discord(url + "/hook").content("hi").username("Bot").send();
  }
}
