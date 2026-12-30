# JavaSkript API Documentation

Complete reference for all JavaSkript APIs available to scripts.

## Table of Contents

- [Short Scripts & Automatic Imports](#short-scripts-script--automatic-imports)
- [PlayerData (Saved Values & Rankings)](#playerdata)
- [Sidebar](#sidebar)
- [Icons in Text](#icons)
- [Form (Dialogs)](#form)
- [Dialogs Before Joining](#dialogs-before-joining)
- [Particles](#particles)

1. [ScriptScheduler & Tasks](#scriptscheduler)
2. [ScriptConfig & Storage](#scriptconfig)
3. [DatabaseHelper (SQLite)](#databasehelper)
4. [GUI Builder & Menus](#gui-builder)
5. [ItemBuilder & Items Utility](#itembuilder--itemhelper)
6. [CommandHelper (Fluent Commands)](#commandhelper-fluent-commands)
7. [RecipeHelper (Custom Recipes)](#recipehelper-custom-recipes)
8. [PlayerHelper & Players Utility](#playerhelper--players-universal-player-utility)
9. [Sounds & Audio Chords](#audio--visuals)
10. [ChatHelper (Interactive Chat API)](#chathelper-interactive-chat-api)
11. [EventHelper (Lambda Events & Custom Event Bus)](#eventhelper-lambda-events)
12. [CooldownHelper & Cooldowns](#cooldownhelper-rate-limiting--tickers)
13. [HologramHelper & Holograms](#hologramhelper-display-entities)
14. [ActionBarHelper, TitleHelper, & BossBarHelper](#actionbarhelper)
15. [EconomyHelper & Economy Engine](#economyhelper--economy-universal-economy-engine)
16. [PDCHelper (PersistentData / NBT)](#pdchelper-persistentdata--nbt)
17. [DialogHelper](#dialoghelper)
18. [PlaceholderHelper](#placeholderhelper)
19. [Permissions Management](#permissions)
20. [Script Annotations & Lifecycle](#annotations)
21. [External Maven Dependencies](#external-dependencies)
22. [External Plugin & Addon Integration](#external-plugin--addon-integration)
23. [VariableHelper, ScriptVariables, & Variables (State Storage)](#variablehelper--variables-shared-state)
24. [HttpHelper & Http (Web & Discord Webhooks)](#httphelper--http-web-requests--discord-webhooks)
25. [TeamHelper & Teams (Team / Clan / Party Engine)](#teamhelper--teams-native-team--clan-engine)
26. [MannequinHelper & Mannequins (Paper 1.21.11+ NPCs & Statues)](#mannequinhelper--mannequins-paper-12111-npcs--statues)
27. [AdvancementHelper & Advancements (Paper 1.21.11+ Toasts & Custom Advancements)](#advancementhelper--advancements-paper-12111-toasts--custom-advancements)
28. [ResourcePackHelper & ResourcePacks (Custom Textures, Models & Sounds)](#resourcepackhelper--resourcepacks-custom-textures-models--sounds)

---

## Short Scripts: `Script` & Automatic Imports

Scripts do not need `import` lines for Bukkit, Paper events, Adventure text, common Java classes (`List`, `Map`, `UUID`, `Duration`, ...) and everything from JavaSkript. Paper's newer classes work without one too, such as `DataComponentTypes`, `RegistryKey`, `Dialog` and `ParticleBuilder`. Write the imports you want; they always win over the automatic ones. `Vector` is Bukkit's, except where a script writes it as a list, like `Vector<String>`. Classes from other plugins and from dependencies still need an import.

Extending `Script` gives you everything else in one line each. It is optional, and all of it is cleaned up when the script unloads:

```java
@FoliaSupport
public class Hello extends Script {

  public void onEnable() {
    command("hello", player -> send(player, "<gold>Hi " + player.getName()));
    command("pay", (player, args) -> send(player, "You typed " + args.length + " words"));

    on(PlayerJoinEvent.class, e -> data(e.getPlayer()).add("joins", 1));

    every(20 * 60, () -> broadcast("<gray>Another minute has passed"));
  }
}
```

| Method | What it does |
|--------|--------------|
| `command(name, player -> ...)` | A command for players; `(player, args) -> ...` to read arguments |
| `on(Event.class, e -> ...)` | Listen to an event |
| `every(ticks, ...)`, `later(ticks, ...)` | Repeat or delay; 20 ticks are one second |
| `later(entity, ticks, ...)` | Delay something that changes a player or entity (needed on Folia) |
| `async(...)` | Slow work in the background |
| `send(player, text)`, `broadcast(text)` | Messages with MiniMessage or `&` colors |
| `send(player, "{home} is set", "home", typed)`, `safe(typed)` | [Text from players](#text-from-players), shown exactly as typed |
| `ask(player, question, text -> ...)` | Ask for text in a window |
| `confirm(player, question, () -> ...)` | Ask yes or no in a window |
| `menu(title)`, `item(material, text)` | [Menus](#menu) |
| `form(title)` | [Dialog](#form) with icons, inputs and buttons |
| `sidebar(title, player -> lines)` | [Sidebar](#sidebar) for everyone |
| `particle(player, "heart")` | [Particles](#particles) of every kind, shapes and running effects |
| `data(player)`, `top(key, amount)` | [Saved player data](#playerdata) |

The helpers `scheduler`, `config`, `commands`, `events`, `cooldowns`, `chat`, `dialogs`, `sidebars`, `holograms`, `particles`, `mannequins`, `bossBars`, `actionBars` and `economy` are ready to use as well. They work from `onEnable` on, not in constructors or field initializers.

See `ShopExample.java` for a shop, a sidebar with a ranking and a player list in one short script.

### Text from Players

`send(player, "<gold>Title: " + typed)` reads what the player typed as formatting too. Someone could hide a button in it that runs a command as whoever clicks it. Give such text a name instead, and it is shown exactly as typed:

```java
send(player, "<gold>{home} is set", "home", typed);
broadcast("<gray>{who}: <white>{text}", "who", player, "text", typed);
```

`safe(...)` does the same in any place that takes MiniMessage or `&` colors:

```java
item(Material.PAPER, "<gold>" + safe(typed) + "\n<gray>by " + player.getName());
menu("Shop of " + safe(name));
form("<gold>Settings").text("<gray>Your motto: " + safe(motto));
titles.send(player, "<red>" + safe(typed));
sidebar("<gold>Clans", who -> List.of("<gray>Clan: <white>" + safe(clan(who))));
```

- Works in messages, titles, action bars, boss bars, items, menus, sidebars, holograms, dialogs, toasts, NPCs, team messages, `ctx.reply(...)` and chat buttons, also inside `<hover:...>` and `<click:...>`.
- Any value can be used, such as a number, a player (the name) or a `Component` (its text without colors).
- Values are never colors: write `<red>` in the text, not in a value.
- Without `Script`: `SafeText.of(typed)` and `SafeText.fill("{home} is set", "home", typed)`.
- Only use it for text that is formatted. Save, compare and send to websites what the player typed itself; `Component.text(typed)` and `MiniMessage.miniMessage()` do not know safe values either. `SafeText.plain(text)` turns one back.

---

## PlayerData

Values for each player, shared by all scripts and saved automatically:

```java
PlayerData data = PlayerData.of(player);   // or data(player) in a Script; also works offline

data.add("kills", 1);                      // Numbers start at 0
data.set("rank", "Knight");                // Text, numbers and booleans
data.getInt("kills");
data.getString("rank", "None");

if (data.take("coins", 100)) {             // Only if the player has that much
  // paid
}

for (PlayerData.Top best : PlayerData.top("kills", 10)) {
  // best.place(), best.name(), best.text()
}
```

- All scripts see the same values. Use a prefix such as `arena.kills` for keys that should not mix.
- Safe from any thread. Changes are written within about a second and when the server stops.
- `top` is up to a few seconds old, so a sidebar can read it all the time.
- Stored in `plugins/JavaSkript/data/players.db`.

---

## Sidebar

Text on the right side of the screen, different for each player and updated once a second. Works on Folia, and leaves scoreboards of other plugins alone:

```java
private SidebarHelper sidebars; // Automatically injected

sidebars.create("<gold>My Server", player -> List.of(
    "",
    "<gray>Kills: <red>" + PlayerData.of(player).getInt("kills"),
    "<gray>Online: <green>" + Bukkit.getOnlinePlayers().size()
)).showAll();
```

- `showAll()` - Show it to everyone, including players who join later
- `show(player)`, `hide(player)`, `toggle(player)`, `hideAll()`
- `every(ticks)` - Update more or less often
- `update()`, `update(player)` - Update now
- `title(text)`, `lines(...)` - Change the text; both also accept a function of the player
- `remove()` - Remove it for good

A player sees the sidebar that was shown last. When it is hidden, the one before returns, so an arena can show its own for a while. The client shows up to 15 lines.

---

## Icons

Small pictures inside text, without a resource pack. They work wherever text is written: chat, dialogs, menus, sidebars, holograms, titles, boss bars and item names.

```java
send(player, "<icon:diamond> <aqua>You found a diamond");
send(player, "<icon:head:" + player.getName() + "> joined");
```

| Tag | Shows |
|-----|-------|
| `<icon:diamond_sword>` | An item or block, by its Minecraft name |
| `<icon:zombie>` | A mob, as its spawn egg |
| `<icon:speed>` | A potion effect |
| `<icon:head:Steve>` | The face of a player |
| `<icon:heart>` | A symbol: `heart`, `half_heart`, `golden_heart`, `hardcore_heart`, `food`, `armor`, `bubble`, `check`, `cross`, `info`, `warning`, `search`, `link`, `music`, `news`, `language`, `invite`, `locked`, `unlocked`, `up`, `down`, `ping`, `ping_1` to `ping_5` |

- In Java: `Icon.of(Material.DIAMOND)`, `Icon.of(player)`, `Icon.of("heart")`, `Icon.head("Steve")` return a `Component`.
- A tag with an unknown name stays visible as written, so a typo is easy to see.
- Chests, shields, beds, banners and mob heads have no flat picture in the game and show a similar one. `Form.item` and menus show the real item.
- `<sprite:atlas:path>` from MiniMessage shows any other texture, also from your own resource pack. The game paints it in the color of the text around it, so write `<white><sprite:...></white>`.

---

## Form

A dialog in a few lines. `Form.of(title)`, or `form(title)` in a `Script`:

```java
form("<icon:comparator> <gold>Settings")
    .text("<gray>Changes are saved at once")
    .textField("nick", "Nickname", player.getName(), 16)
    .toggle("pvp", "PvP", true)
    .slider("volume", "Volume", 0, 100, 50, 5)
    .choice("team", "Team", "Red", "Blue")
    .button(Material.LIME_DYE, "<green>Save\nShown when the mouse is over it", (p, answers) -> {
      if (answers.text("nick").length() < 3) {
        answers.retry("<red>The nickname is too short");   // Keeps what was typed
        return;
      }
      data(p).set("volume", answers.whole("volume"));
    })
    .back(p -> openHub(p))
    .open(player);
```

**Content**
- `text(text)`, `text(player -> text)` - Lines of text
- `item(material or item, text)` - The real item with text beside it

**Inputs** - Read them with `answers.text(key)`, `bool(key)`, `number(key)` or `whole(key)`
- `textField(key, label, start, maxLength)`, `textArea(...)` for several lines
- `toggle(key, label, start)`, `slider(key, label, min, max, start, step)`
- `choice(key, label, options...)`, or a map of names and the text shown for them

Values are checked on the server: a slider is within its range, a choice is one of the options and text is not too long.

**Buttons**
- `button(text, player -> ...)` or `(player, answers) -> ...`
- `button(icon, text, ...)` - With a picture: a material, item, player or icon name
- `list(elements, element -> text, (player, element) -> ...)` - One button each, twelve to a page. Add `element -> icon` after the elements for pictures
- `command(text, command)`, `link(text, url)`, `copy(text, value)`

**Behavior**
- A button closes the form unless it opens another window. `keepOpen()` shows it again instead.
- `back(form)` or `back(player -> ...)` - The last button and Esc go back. `onClose(player -> ...)` runs when the player leaves.
- `closeText(text)`, `columns(n)`, `buttonWidth(n)`, `noEscape()`
- Forms close when their script unloads.
- To open a dialog of another plugin from a button, call `dialogs.close(player)` first; otherwise the form would close it.

See `FormExample.java` for a hub with several forms.

---

## Dialogs Before Joining

Show dialogs to players who are still connecting, before they are in the world. All dialog types and inputs work.

```java
dialogs
    .beforeJoin(visitor ->
        visitor.form("<gold>Welcome")
            .textField("nick", "Nickname", visitor.name(), 16)
            .toggle("rules", "I accept the rules", false)
            .button("Join", answers -> {
              if (answers.bool("rules")) {
                visitor.allow();
              } else {
                answers.retry("<red>Please accept the rules");   // Keeps what was typed
              }
            })
            .open())
    .skipIf(visitor -> data(visitor).getBoolean("welcomed"))
    .timeout(60, "<red>You took too long");
```

There is no `Player` yet, so the script gets a `JoiningPlayer`. A player for whom the script shows nothing joins right away.

**Settings** of `dialogs.beforeJoin(...)`
- `skipIf(visitor -> ...)` - Let some players in without asking
- `timeout(seconds)`, `timeout(seconds, message)` - Time for all screens of this script, 120 seconds if not set. Then the player is disconnected.
- `order(number)` - Lower numbers are asked first. Screens of several scripts are shown one after another.
- `remove()` - Stop asking

**JoiningPlayer**
- `id()`, `name()`, `locale()`, `address()`, `offline()` and Paper's own `connection()`
- `allow()` - This script is done and the player may join
- `kick(message)` - Disconnect the player
- `form(title)` - A form with the methods of [Form](#form). Its buttons get no player: `button(text, () -> ...)` or `button(text, answers -> ...)`. Show it with `open()`.
- `show(dialog)` - Any dialog of the [builders](#dialoghelper), see below
- `answers()` - What was filled in on all screens so far. `remember(key, value)` adds something and `forget(key)` drops it, for example a password.
- `onJoin(player -> ...)` - Runs with the real player as soon as they have joined

**Steps:** a button can open another form, and `back(form)` lets the last button go back. What was typed stays. A button that decides nothing and opens nothing shows the same screen again, so nobody is stuck. The last button and Esc disconnect the player unless `back(...)` or `onClose(...)` is set.

**Builders:** make the buttons with `visitor.button(text, ...)`, or use `visitor.action(...)` where a builder takes an action. Buttons with a `Player` do not work before joining.

```java
visitor.show(dialogs.confirmation("Rules", "No cheating, no griefing.")
    .onYes(visitor.button("I agree", visitor::allow))
    .onNo(visitor.button("Leave", () -> visitor.kick("See you!"))));
```

**After joining:** `dialogs.joinAnswers(player)` has the answers for this script until the player leaves. `has(key)` is false for a player who was not asked.

```java
on(PlayerJoinEvent.class, e -> {
  Answers answers = dialogs.joinAnswers(e.getPlayer());
  if (answers.has("nick")) {
    e.getPlayer().displayName(Component.text(answers.text("nick")));
  }
});
```

**Good to know**
- Handlers run in the background, one at a time for each player. They may wait for a database or website, but must not touch the world.
- After an error in a button the player can try again. After an error before the first screen they are disconnected, so an error never lets anyone past a check.
- When the script reloads or unloads, players it is asking are disconnected and asked to join again.
- The game does not know enchantments, armor trims and other things of the server yet. `item(...)` of a form shows enchanted items with a glow only. On 1.21.11 a dialog list needs at least two dialogs.
- Text that a player types is visible on their screen, also for a password.
- The texts for a timeout, reload or error are in `messages.yml` under `before-join`.

See `BeforeJoinExample.java`.

---

## Particles

Every particle of Minecraft 1.21.11 and newer, in one line. Needs `extends Script`, or a field of type `ParticleHelper` and its `create(...)`.

```java
particle(player, "heart", 5);
particle(location, "dust red size:2 count:20 spread:0.5");
particle(player, "flame circle:2");

// Repeats until the time is over, the player leaves or the script unloads
particle(player, "dust rainbow helix:1,2 spin:10 duration:100");
```

The text is the name and then any options, so it can also come from a config. Everything is available as a method too:

```java
ParticleEffect aura = particle("dust").color("#00ffff").size(1.5).every(2).circle(player, 1);

aura.color("gold").moveTo(location); // change it while it runs
aura.pause();
aura.remove();
```

`particle(...)` is seen by everyone near. `Players.particle(player, "heart")` is only seen by that player. Outside of scripts use `Particles.spawn(location, "flame")`.

### Options

| Text | Method | What it does |
|------|--------|--------------|
| `20` or `count:20` | `count(20)` | How many, at every point |
| `spread:0.5` or `spread:1,2,1` | `spread(...)` | How far around the place |
| `speed:0.1` | `speed(...)` | How fast they fly apart. Three numbers for x, y and z need 26.3; older versions use the largest |
| `direction:0,1,0`, `rise:0.2` | `direction(x, y, z)`, `rise(speed)` | Fly this way, in blocks per tick. `portal`, `enchant` and similar start there and fly to the place |
| `outward:0.2` | `outward(speed)` | Fly away from the middle of the shape, or to it if negative |
| `up:2`, `shift:0,2,0` | `up(2)`, `shift(x, y, z)` | Move it away from the place |
| `viewers:100` | `viewers(100)` | Only players this near; more than 32 works too. In code also `viewers(players)` and `visibleTo(player -> ...)` |
| `force` | `force(true)` | Seen from far, and by players who turned particles down |
| `every:2`, `duration:100` | `every(2)`, `duration(100)` | Repeat, in ticks. Without a duration it runs until it is removed |
| `name:aura` | `name("aura")` | Find or remove it later; a new one with this name replaces it |
| `orelse:flame` | `orElse("flame")` | Another particle for Minecraft versions without this one |
| `random:alternative` | `randomization(...)` | `default`, `alternative` or `alternative_with_speed`; needs 26.3 |

### Options of some particles

An option a particle does not have is an error that lists the particles with it.

| Text | Particles |
|------|-----------|
| `red`, `#ff8800`, `color:red`, `rainbow` | `dust`, `entity_effect`, `effect`, `instant_effect`, `flash`, `tinted_leaves`, `trail` |
| a second color, or `fade:blue` | `dust` |
| `alpha:0.5` or `#80ff0000` | Only `entity_effect` shows it |
| `size:2` | `dust` (0.01 to 4), `explosion`, `sweep_attack` |
| `stone` or `block:stone` | `block`, `block_marker`, `block_crumble`, `falling_dust`, `dust_pillar` |
| `diamond` or `item:diamond` | `item`; `item(itemStack)` for custom items |
| `power:2` | `effect`, `instant_effect`, `dragon_breath` |
| `time:40` and `to(location)` or `to(entity)` | `trail`, `vibration` |
| `angle:45` | `sculk_charge` |
| `delay:20` | `shriek` |
| `note:12` | `note`, 0 to 24 like a note block |
| `water:3`, `burst:2` | `geyser`, `geyser_plume`, `geyser_base`, `geyser_poof`; `burst` only for the last two |
| `radius:2` | `current_down`, from 26.4 |
| `chance:0.5` | `bubble_column_up`, from 26.4 |

Without them there is a default, like white dust or stone. `data(...)` takes the data objects of the Paper API.

### Shapes

| Text | Method | |
|------|--------|-|
| `circle:2`, `disc:2`, `sphere:2` | `circle(place, 2)`, `sphere(place, 2)` | Radius |
| `cube:3`, `box:3,2,1` | `cube(place, 3)` | The edges |
| `helix:1,3`, `spiral:2` | `helix(place, 1, 3)`, `spiral(place, 2)` | Radius and height; a third number is the turns |
| `polygon:3,2`, `star:5,2`, `heart:2` | `shape(Shape.star(5, 2))` | |
| `line:0,5,0` | `line(from, to)` | |

`gap:0.1` sets the distance between the particles (0.25). `tilt:90,0,0` turns the shape and `spin:10` turns it a bit more each time. `facing` turns it to where the player looks. `trace:3` draws three points at a time instead of all.

Shapes can be combined, and made from your own points:

```java
Shape portal = Shape.circle(1.5).and(Shape.star(5, 1.5)).rotate(90, 0, 0).move(0, 1.5, 0);
particle("dust purple").shape(portal).duration(100).spawn(location);

Shape wave = Shape.of(50, t -> new Vector(t * 5, Math.sin(t * 10), 0));
```

### Running effects

```java
particle("flame")
    .duration(20)
    .each(fx -> fx.shape(Shape.circle(1 + fx.runs() * 0.3))) // before every drawing
    .onEnd(() -> send(player, "<gold>Boom!"))
    .spawn(location);

particles.remove("aura");
particles.removeAll(player);
particles.removeAll();
particles.list();
```

- An effect at a player or entity follows it, also into other worlds, and ends when it is gone. It waits while a player is dead.
- `moveTo(location)` and `follow(entity)` change the place of a running effect, `copy()` makes a second one.
- `onEnd` also runs after `remove()`, but not when the script unloads.
- Particles a player already sees cannot be taken back; they fade by themselves.

### Versions and limits

A particle that this Minecraft version does not have is skipped with one warning. `Particles.exists("geyser")` checks it and `Particles.names()` lists all. Names from before 1.20.5 like `redstone` still work, and `item_snowball` is a snowball `item` from 26.4 on.

```yaml
scripts:
  particle-limit: 20000 # most particles of all scripts in one tick; 0 = no limit
```

---

## Safer API Additions

Existing field injection remains supported. New scripts can mark injected fields explicitly:

```java
@Inject private ScriptScheduler scheduler;
@Inject private ScriptVariables scriptVariables;
```

`ScriptVariables` scopes keys to the current script, while `Variables` remains the intentional
cross-script shared store.

```java
scriptVariables.set("enabled", true);
Variables.set("network.maintenance", true);
```

Use typed task handles when a script needs to cancel a specific task:

```java
TaskHandle task = scheduler.everySecondHandle(this::updateScoreboard);
task.cancel();
```

HTTP and database callbacks can return safely to the global server scheduler:

```java
http.request("https://example.com/status").GET().sendGlobal(
    response -> Bukkit.broadcast(Component.text(response.body())),
    error -> plugin.getLogger().warning(error.getMessage())
);

database.executeQueryAsync("SELECT * FROM players", rows -> {
  // Safe server-thread callback
});
```

External plugins can access scripts with type checking and scheduler-safe execution:

```java
api.script("quests/DailyQuest.java", DailyQuest.class)
    .callGlobal(quest -> quest.refresh());
```

## ScriptScheduler

Easy task scheduling without boilerplate code.

### Auto-Injection
```java
private ScriptScheduler scheduler; // Automatically injected!
```

### Methods

#### `runLater(Runnable task, long delayTicks)` & `runLater(long delayTicks, Runnable task)`
Run a task after a delay. Both parameter orders are supported for maximum developer convenience.
```java
scheduler.runLater(() -> {
    player.sendMessage("5 seconds later!");
}, 100L); // 100 ticks = 5 seconds

// Alternative parameter order:
scheduler.runLater(100L, () -> player.sendMessage("Done!"));
```

#### `runTimer(Runnable task, long delayTicks, long periodTicks)`
Run a task repeatedly.
```java
scheduler.runTimer(() -> {
    Bukkit.broadcast(Component.text("Every 10 seconds!"));
}, 0L, 200L);
```

#### `runAsync(Runnable task)`
Run a task asynchronously (off main thread).
```java
scheduler.runAsync(() -> {
    // Heavy computation here
    // Don't call non-thread-safe Bukkit APIs directly!
});
```

#### `everySecond(Runnable task)`
Convenience method - runs every second (every 20 ticks).
```java
scheduler.everySecond(() -> {
    // Runs every second
});
```

#### `everyMinute(Runnable task)`
Runs every minute (every 1200 ticks).

#### `everyHour(Runnable task)`
Runs every hour (every 72000 ticks).

#### `TaskHandle` for Portable Task Control
Instead of dealing with platform-specific `BukkitTask` (Paper) vs `ScheduledTask` (Folia), use `*Handle` methods that return a unified `TaskHandle`:

```java
// Schedule with a portable handle
TaskHandle task = scheduler.runTimerHandle(() -> {
    updateScoreboard();
}, 0L, 20L);

// Inspect or cancel anywhere without platform casting:
if (!task.isCancelled()) {
    task.cancel();
}

// Also available:
TaskHandle handle1 = scheduler.runHandle(runnable);
TaskHandle handle2 = scheduler.runLaterHandle(runnable, 40L);
TaskHandle handle3 = scheduler.everySecondHandle(runnable);
```

#### `cancelAll()`
Cancel all tasks scheduled by this script (also called automatically on script unload).

---

## ScriptConfig

Crash-safe, comment-preserving configuration management with schema migrations and O(1) in-memory reads.

### Auto-Injection
```java
private ScriptConfig config; // Automatically injected!
```

### File Location
Config files are stored in: `plugins/JavaSkript/script-data/YourScriptName/`

### Features & Methods

#### 1. Non-Destructive Defaults with Comments (`addDefault`)
Adds missing keys with comments. If the user already customized the value, their existing setting is strictly preserved:
```java
// Header comments at top of file
config.setHeader("MyScript Configuration", "User settings are preserved across updates.");

// Key-level defaults with comments
config.addDefault("enabled", true, "Enable or disable this module");
config.addDefault("cooldown", 30, "Cooldown in seconds between uses");
config.addDefault("rewards.coins", 100, "Coins awarded on completion");
```

#### 2. Automatic Version Migration (`migrate`)
Upgrade configuration schemas across script versions with zero data loss:
```java
config.migrate(2, c -> {
    // Automatically runs when config-version is below 2:
    if (c.contains("old-spawn-point")) {
        c.set("spawn.location", c.get("old-spawn-point"));
        c.remove("old-spawn-point");
    }
    c.addDefault("spawn.sound", "ENTITY_PLAYER_LEVELUP", "Sound played on spawn");
});
```

#### 3. Comments & Headers
Read and write comments dynamically without parsing YAML manually:
```java
config.setComments("rewards.coins", "Coins given to the player", "Set to 0 to disable");
config.setInlineComments("enabled", "Master toggle");
List<String> comments = config.getComments("rewards.coins");
```

#### 4. Batch Updates (`batch`)
Modify multiple values in memory and flush to disk in a single atomic save:
```java
config.batch(cfg -> {
    cfg.set("stats.kills", 10);
    cfg.set("stats.deaths", 2);
    cfg.set("stats.ratio", 5.0);
});
```

#### 5. Section & Key Queries
```java
ConfigurationSection section = config.getSection("rewards");
Set<String> keys = config.getKeys("rewards", false);
boolean exists = config.contains("enabled");
config.remove("deprecated-key");
```

#### 6. Typed Getters & Setters
```java
String title = config.getString("title", "Default Title");
int amount = config.getInt("amount", 1);
double multiplier = config.getDouble("multiplier", 1.0);
boolean debug = config.getBoolean("debug", false);
List<String> list = config.getStringList("allowed-worlds");

config.set("title", "New Title"); // Saved in the background; config.save() writes right away
```

#### 7. Multi-File YAML
```java
FileConfiguration messages = config.getConfig("messages.yml");
config.addDefault("messages.yml", "prefix", "<gold>[Server]</gold> ");
config.saveConfig("messages.yml");
```

---

## DatabaseHelper

Built-in SQLite database support with connection pooling.

### Auto-Injection
```java
private DatabaseHelper database; // Automatically injected!
// Alternative: private DatabaseHelper db;
```

### Database Location
Database file: `plugins/JavaSkript/script-data/YourScriptName/database.db`

### Methods

#### `connect()`
Connect to the database (auto-called when needed).
```java
database.connect();
```

#### `disconnect()`
Disconnect from the database (auto-called on script unload).

#### `createTable(String tableName, String... columns)`
Create a table if it doesn't exist.
```java
database.createTable("players",
    "uuid TEXT PRIMARY KEY",
    "name TEXT NOT NULL",
    "coins INTEGER DEFAULT 0",
    "last_seen INTEGER"
);
```

#### `insert(String tableName, Map<String, Object> data)`
Insert a row.
```java
Map<String, Object> data = new HashMap<>();
data.put("uuid", player.getUniqueId().toString());
data.put("name", player.getName());
data.put("coins", 100);
database.insert("players", data);
```

#### `update(String tableName, Map<String, Object> data, String where, Object... params)`
Update rows.
```java
Map<String, Object> data = new HashMap<>();
data.put("coins", 500);
database.update("players", data, "uuid = ?", player.getUniqueId().toString());
```

#### `delete(String tableName, String where, Object... params)`
Delete rows.
```java
database.delete("players", "coins < ?", 0);
```

#### `executeQuery(String sql, Object... params)`
Execute a SELECT query.
```java
List<Map<String, Object>> results = database.executeQuery(
    "SELECT * FROM players WHERE name = ?",
    "Steve"
);

for (Map<String, Object> row : results) {
    String name = (String) row.get("name");
    int coins = ((Number) row.get("coins")).intValue();
}
```

#### `executeQueryAsync(String sql, Consumer<List<Map<String, Object>>> callback, Object... params)`
Execute a SELECT query off-thread and safely receive the results on the global server scheduler:
```java
database.executeQueryAsync("SELECT * FROM players WHERE coins > ?", rows -> {
    // This callback runs safely on the server thread (or Folia global region)!
    for (Map<String, Object> row : rows) {
        player.sendMessage("Rich player: " + row.get("name"));
    }
}, 1000);
```

#### `executeUpdate(String sql, Object... params)`
Execute INSERT, UPDATE, DELETE, or DDL synchronously.
```java
int affected = database.executeUpdate(
    "UPDATE players SET coins = coins + ? WHERE uuid = ?",
    10, uuid
);
```

#### `executeUpdateAsync(String sql, Consumer<Integer> callback, Object... params)`
Execute an update off-thread without freezing ticks, and receive the affected rows count on the server scheduler:
```java
database.executeUpdateAsync("UPDATE players SET coins = coins + ? WHERE uuid = ?", affected -> {
    player.sendMessage("Updated " + affected + " rows!");
}, 50, uuid);
```

#### `querySingle(String sql, Object... params)`
Get a single value.
```java
Object count = database.querySingle("SELECT COUNT(*) FROM players");
int playerCount = ((Number) count).intValue();
```

#### `tableExists(String tableName)`
Check if a table exists.
```java
if (!database.tableExists("players")) {
    database.createTable("players", ...);
}
```

---

## GUI Builder

### `Menu`

The short way to make a menu. It finds its own size, adds pages when a list is too long, protects its items, and every player gets their own view:

```java
Menu shop = Menu.of("<gold>Shop")
    .border(Material.GRAY_STAINED_GLASS_PANE)
    .add(Material.DIAMOND, "<aqua>Diamond\n<gray>100 coins", player -> buy(player))
    .live(4, player -> Menu.icon(Material.SUNFLOWER, "Coins: " + PlayerData.of(player).getInt("coins")));

shop.open(player);

Menu.of("<gold>Players", 6)
    .list(Bukkit.getOnlinePlayers(),
        target -> ItemBuilder.skull(target).name(target.getName()),
        (viewer, target) -> viewer.teleportAsync(target.getLocation()))
    .refresh(20)
    .back(shop)
    .open(player);
```

In item text, the lines after the first are the lore. An icon can be an `ItemStack`, an `ItemBuilder` or a `Material`.

- `Menu.of(title)` - As large as needed; `Menu.of(title, rows)` for at least that many rows
- `add(...)` - An item in the next free slot
- `item(slot, ...)` - An item in a fixed slot
- `live(slot, player -> icon, click)` - An item made for each player, updated after every click and refresh
- `list(elements, icon, click)` - One item for each element, with pages if needed
- `border(material)`, `fill(material)` - Decoration
- `refresh(ticks)` - Update live items and lists while the menu is open
- `back(menu)` - An arrow to another menu
- `onClose(player -> ...)` - When the player closes it
- `open(player)` - From any thread

To tell left and right clicks apart, use `item(slot, icon, (player, click) -> ...)`.

### `GUI`

The classic way, with full control over every slot and the click event.

### GUI Sizes

JavaSkript supports chest GUIs with 1-6 rows:

| Rows | Slots | Use Case |
|------|-------|----------|
| 1 | 9 | Small menus, quick selections |
| 2 | 18 | Compact menus |
| 3 | 27 | Standard menus (most common) |
| 4 | 36 | Medium menus |
| 5 | 45 | Large menus |
| 6 | 54 | Full chest (maximum size) |

**Note:** Bukkit only supports chest-type inventories for custom GUIs. Other inventory types (furnace, brewing stand, etc.) cannot be used for custom menus.

### Classes

#### `GUI`
Main GUI class for creating chest inventories.

```java
import dev.mukulx.javaskript.api.gui.GUI;

// Create a 3-row chest GUI (27 slots)
GUI gui = new GUI("My Menu", 3);

// Or with Component for colored titles
GUI gui = new GUI(Component.text("My Menu").color(NamedTextColor.GOLD), 3);

// Create a 6-row GUI (54 slots - full chest)
GUI largeGui = new GUI("Large Menu", 6);
```

**Constructor:**
- `GUI(String title, int rows)` - Create GUI with string title
- `GUI(Component title, int rows)` - Create GUI with Component title
- `rows` must be between 1 and 6

**Setting Items:**
- `setItem(int slot, ItemStack item)` - Set an item in a slot
- `setItem(int slot, ItemStack item, Consumer<InventoryClickEvent> onClick)` - Set item with click handler

**Filling Methods:**
- `fill(ItemStack item)` - Fill all empty slots
- `fillBorder(ItemStack item)` - Fill border (edges only)
- `fillRow(int row, ItemStack item)` - Fill a specific row (0-5)
- `fillColumn(int column, ItemStack item)` - Fill a specific column (0-8)

**Configuration:**
- `setCancelAllClicks(boolean cancel)` - Cancel all clicks by default (default: true)
- `onClose(Consumer<InventoryCloseEvent> handler)` - Set close handler

**Actions:**
- `open(Player player)` - Open the GUI for a player
- `clear()` - Clear all items and handlers
- `update()` - Update GUI for all viewers
- `getInventory()` - Get the underlying Bukkit inventory

**Slot Numbering:**
```
Row 1:  0  1  2  3  4  5  6  7  8
Row 2:  9 10 11 12 13 14 15 16 17
Row 3: 18 19 20 21 22 23 24 25 26
Row 4: 27 28 29 30 31 32 33 34 35
Row 5: 36 37 38 39 40 41 42 43 44
Row 6: 45 46 47 48 49 50 51 52 53
```

#### `ItemBuilder` & `ItemHelper`
Easy, fluent item creation with MiniMessage formatting, specialized meta, and full Bukkit extensibility.

**Script Auto-Injection:**
```java
private ItemHelper items; // Automatically injected!
```

**Static & Instance Factories:**
- `ItemBuilder.of(Material material)`
- `ItemBuilder.of(Material material, int amount)`
- `ItemBuilder.from(ItemStack item)` - clone & edit existing item
- `ItemBuilder.skull(String playerNameOrBase64)` - custom heads & textures
- `items.create(Material.NETHERITE_SWORD)`

```java
ItemStack sword = items.create(Material.NETHERITE_SWORD)
    .name("<gradient:#ff5555:#ffaa00><bold>EXCALIBUR</bold></gradient>")
    .lore(
        "&7An ancient blade pulled from stone.",
        "",
        "&c+25 Attack Damage",
        "&4&lLEGENDARY ARTIFACT"
    )
    .enchant(Enchantment.SHARPNESS, 6)
    .unbreakable()
    .pdc("ability", "lightning_strike")
    .customModelData(1042)
    .glow()
    .build();
```

**Display & Formatting:**
- `name(String name)` - Auto-parses MiniMessage (`<gradient:...>`, `<bold>`, `<rainbow>`) and legacy (`&a`, `&l`)
- `name(Component name)` - Kyori Adventure Component
- `lore(String... lines)` / `lore(List<String> lines)` - Auto-parses MiniMessage & legacy
- `appendLore(String... lines)` - Append extra lines
- `clearLore()` - Clear lore

**Properties & Flags:**
- `amount(int amount)` - Set stack count
- `glow()` / `glow(boolean glow)` - Add/remove shimmer glow
- `enchant(Enchantment ench)` / `enchant(Enchantment ench, int level)` - Add enchantment
- `removeEnchant(Enchantment ench)` / `clearEnchants()`
- `unbreakable()` / `unbreakable(boolean unbreakable)`
- `damage(int damage)` / `durability(int durability)`
- `customModelData(Integer data)`
- `flags(ItemFlag... flags)` / `hideAll()`

**Specialized Item Meta:**
- **Player Skulls:** `skullOwner(OfflinePlayer player)`, `skullOwner(String name)`, `skullTexture(String base64OrUrl)`
- **Leather Armor:** `color(Color color)`, `color(int r, int g, int b)`, `color(int rgbHex)`
- **Potions:** `potionType(PotionType type)`, `potionColor(Color color)`, `addPotionEffect(PotionEffect effect)`

**Item Abilities:**

What an item can do, in one method each. They work the same on every version from 1.21.11 to 26.4.1, although the game and Paper call some of them differently. Each one is part of the item, so it stays after a restart and needs no event.

```java
item(Material.STICK, "<gold>Snack").food(5, 6).cooldown(10, "myscript:snack");
item(Material.DIAMOND_SWORD, "Guard").blocks(0.5).attackDamage(9);
item(Material.GOLD_BLOCK, "Crown").wearable(EquipmentSlot.HEAD);
```

| Method | What the item does |
|--------|--------------------|
| `food(points, saturation)`, `alwaysEdible()` | Can be eaten, also without hunger |
| `drink()` | Can be drunk |
| `consumeSeconds(seconds)` | Takes this long to eat or drink |
| `consumeEffect(effects...)`, `consumeEffect(chance, effects...)` | Gives potion effects, or a `ConsumeEffect` such as `clearAllStatusEffects()` |
| `remainder(item)` | Leaves this behind after it was used |
| `cooldown(seconds)`, `cooldown(seconds, group)` | Has to wait after it was eaten, thrown or used. Without a group, every item of the material waits |
| `blocks()`, `blocks(part)` | Blocks like a shield, or a part of the damage from 0 to 1 |
| `totem()`, `totem(effects...)` | Saves from death while held |
| `attackDamage(damage)`, `attackSpeed(speed)` | Hits this hard and this often, as the item shows it |
| `weapon(damagePerHit, disableShieldSeconds)` | Wears off when hitting, and stops shields |
| `swing(animation, ticks)` | Moves the arm differently |
| `wearable(slot)`, `wearable(slot, armor)` | Can be worn, with the look of an armor such as `"diamond"` |
| `glider()` | Flies like an elytra |
| `attribute(attribute, amount, slotGroup)` | Changes an attribute of who holds or wears it, and keeps those it has |
| `maxStack(size)` | Stacks up to 99. More than 1 takes the durability away, as the game has no items with both |
| `maxDamage(damage)`, `repairableWith(materials...)`, `enchantable(value)` | Breaks, can be repaired and enchanted |
| `fireproof()` | Does not burn when dropped |
| `mines(speed, blocks)` | Breaks blocks, or a group like `Tag.MINEABLE_PICKAXE`, at this speed and gets their drops |
| `canBreak(blocks)`, `canPlaceOn(blocks)` | Works on these blocks in adventure mode |
| `itemModel(model)` | Looks like another item or `pack.itemModel("ruby")` |
| `glint(true)`, `glint(false)` | Shimmers without an enchantment, or never |
| `rarity(rarity)`, `tooltipStyle(style)` | Changes the color of the name and the frame of the tooltip |
| `hideTooltip()`, `hideInTooltip("lore", ...)` | Shows no tooltip, or leaves parts out |

`item(material, text)` hides all details in the tooltip. To show the attack damage, call `removeFlags(ItemFlag.HIDE_ATTRIBUTES)` or use `ItemBuilder.of(material)`.

To change an item that exists already: `ItemBuilder.from(item).glider().build()`.

**Every other data component of the game**, by its name and value [as in `/give`](https://minecraft.wiki/w/Data_component_format):

- `data("jukebox_playable", "'minecraft:pigstep'")`, `data("intangible_projectile")` - Works without imports. If the version of the server does not have it, the console says so once and the item goes without it
- `data(DataComponentTypes.REPAIR_COST, 5)` - The same with Paper's classes
- `removeData("food", "consumable")` - Take away what the item or its material has, e.g. bread nobody can eat

**PersistentDataContainer (PDC):**
- `pdc(String key, String value)`
- `pdc(String key, int value)`
- `pdc(String key, double value)`
- `pdc(String key, boolean value)`
- `pdc(NamespacedKey key, PersistentDataType type, Object value)`
- `hasPdc(String key)`

**Open Meta Mutator (100% Extensible):**
- `meta(Consumer<ItemMeta> consumer)` - Directly mutate raw `ItemMeta`
- `<M extends ItemMeta> meta(Class<M> metaClass, Consumer<M> consumer)` - Mutate specialized meta (`BookMeta`, `BannerMeta`, `FireworkMeta`, `EnchantmentStorageMeta`)

**Give & Clone:**
- `give(Player player)` - Directly give item to player (drops on ground if inventory full)
- `clone()` - Duplicate builder state
- `build()` - Build final `ItemStack`

### Example

```java
GUI gui = new GUI("Shop", 3);

var diamondItem = new ItemBuilder(Material.DIAMOND)
    .name(Component.text("Buy Diamonds", NamedTextColor.AQUA))
    .lore("Click to buy 5 diamonds", "Cost: 100 coins")
    .glow()
    .build();

gui.setItem(13, diamondItem, e -> {
    Player player = (Player) e.getWhoClicked();
    player.getInventory().addItem(new ItemStack(Material.DIAMOND, 5));
    player.sendMessage("Purchased 5 diamonds");
    player.closeInventory();
});

gui.fillBorder(new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE)
    .name(" ")
    .build());

gui.open(player);
```

### Multiple GUIs

You can create multiple GUIs and switch between them:

```java
private void openMainMenu(Player player) {
    GUI gui = new GUI("Main Menu", 3);
    
    var shopButton = new ItemBuilder(Material.EMERALD)
        .name("Shop")
        .build();
    
    gui.setItem(13, shopButton, e -> openShop(player));
    gui.open(player);
}

private void openShop(Player player) {
    GUI gui = new GUI("Shop", 3);
    
    // Add shop items...
    
    var backButton = new ItemBuilder(Material.ARROW)
        .name("Back")
        .build();
    
    gui.setItem(22, backButton, e -> openMainMenu(player));
    gui.open(player);
}
```

---

## PlaceholderHelper

Register custom PlaceholderAPI placeholders.

### Auto-Injection
```java
private PlaceholderHelper placeholders; // Automatically injected!
// Alternative: private PlaceholderHelper papi;
```

### Requirements
PlaceholderAPI plugin must be installed.

### Methods

#### `registerPlaceholder(String identifier, BiFunction<OfflinePlayer, String, String> handler)`
Register a dynamic placeholder.
```java
// Usage: %yourscript_health%
placeholders.registerPlaceholder("health", (player, params) -> {
    if (player == null || !player.isOnline()) return "N/A";
    return String.valueOf(player.getPlayer().getHealth());
});
```

#### `registerPlaceholder(String identifier, String value)`
Register a static placeholder.
```java
// Usage: %yourscript_server%
placeholders.registerPlaceholder("server", "My Server");
```

#### `unregisterPlaceholder(String identifier)`
Unregister a placeholder.

#### `unregisterAll()`
Unregister all placeholders (auto-called on script unload).

#### `parsePlaceholders(OfflinePlayer player, String text)`
Parse placeholders in text.
```java
String parsed = placeholders.parsePlaceholders(player, 
    "Health: %yourscript_health%");
```

#### `isPlaceholderAPIAvailable()`
Check if PlaceholderAPI is installed.
```java
if (placeholders.isPlaceholderAPIAvailable()) {
    // Register placeholders
}
```

---

## Permissions

JavaSkript provides dynamic permission registration, allowing scripts to register permissions at runtime without needing `plugin.yml` entries.

### Basic Permission Checking

The simplest way to check permissions is using Bukkit's built-in permission system:

```java
@Override
public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
    // Check if sender has permission
    if (!sender.hasPermission("myscript.use")) {
        sender.sendMessage(Component.text("No permission!").color(NamedTextColor.RED));
        return true;
    }
    
    // Command logic here
    return true;
}
```

**Important:** If you check a permission that was never registered (not in any plugin), Bukkit's default behavior is:
- **Non-ops**: `hasPermission()` returns `false` (no permission)
- **Ops**: `hasPermission()` returns `true` (ops have all permissions by default)

This means if you don't register a permission at all, only ops can use the feature. This is usually the desired behavior for admin commands.

### When to Register Permissions

**You DON'T need to register permissions if:**
- You want only ops to have access (default behavior)
- You're okay with permission plugins not seeing the permission in their lists

**You SHOULD register permissions if:**
- You want non-ops to have access by default (`PermissionDefault.TRUE`)
- You want the permission to show up in permission plugin lists (LuckPerms, etc.)
- You want to create permission hierarchies with wildcards
- You want to document what permissions your script uses

### Setting Up Permissions with LuckPerms

To give players permissions, use a permission plugin like LuckPerms:

**In-game commands:**
```
/lp user <player> permission set myscript.use true
/lp group <group> permission set myscript.admin true
```

**Common permission plugins:**
- **LuckPerms** (recommended) - Modern, feature-rich
- **PermissionsEx** - Legacy but still used
- **GroupManager** - Simple and lightweight

**Note:** If you check a permission that was never registered anywhere, permission plugins can still grant it to players. The permission doesn't need to be registered for permission plugins to work with it.

### What Happens with Undefined Permissions?

If you use `hasPermission("some.permission")` but never register that permission:

| Player Type | Has Permission? | Why? |
|-------------|----------------|------|
| **Non-op player** | No | Undefined permissions default to `false` |
| **Op player** | Yes | Ops have all permissions by default |
| **Player with permission granted via LuckPerms** | Yes | Permission plugins can grant any permission, even unregistered ones |

**Example:**
```java
// This permission is NEVER registered anywhere
if (!sender.hasPermission("mycommand.use")) {
    sender.sendMessage("No permission!");
    return true;
}

// Result:
// - Non-ops: Blocked (no permission)
// - Ops: Allowed (ops have everything)
// - Players with "mycommand.use" in LuckPerms: Allowed
```

**This is usually what you want!** Most commands should be op-only by default.

### Dynamic Permission Registration

JavaSkript allows you to register permissions dynamically using the `DynamicPermissionRegistry`:

```java
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.permission.DynamicPermissionRegistry;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

@FoliaSupport
public class MyScript implements Listener {
    
    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (!event.getPlugin().getName().equals("JavaSkript")) return;
        
        // Get the permission registry
        DynamicPermissionRegistry registry = 
            JavaSkriptPlugin.getInstance().getPermissionRegistry();
        
        // Register a permission
        Permission perm = new Permission(
            "myscript.use",
            "Allows using MyScript commands",
            PermissionDefault.TRUE  // Default: everyone has it
        );
        registry.registerPermission(perm);
        
        // Register admin permission
        Permission adminPerm = new Permission(
            "myscript.admin",
            "Allows admin commands",
            PermissionDefault.OP  // Default: only ops have it
        );
        registry.registerPermission(adminPerm);
    }
}
```

### Permission Defaults

| PermissionDefault | Who Gets It |
|-------------------|-------------|
| `TRUE` | Everyone (including non-ops) |
| `FALSE` | Nobody by default (must be granted) |
| `OP` | Only server operators |
| `NOT_OP` | Everyone except operators |

### Permission Hierarchy

You can create permission hierarchies using wildcards:

```java
// Parent permission that grants all child permissions
Permission parent = new Permission(
    "myscript.*",
    "Grants all MyScript permissions",
    PermissionDefault.OP
);

// Child permissions
Permission use = new Permission("myscript.use");
Permission admin = new Permission("myscript.admin");

// Add children to parent
parent.getChildren().put("myscript.use", true);
parent.getChildren().put("myscript.admin", true);

// Register all
registry.registerPermission(parent);
registry.registerPermission(use);
registry.registerPermission(admin);
```

### Checking Multiple Permissions

```java
@Override
public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
    // Check for any of multiple permissions
    if (!sender.hasPermission("myscript.use") && 
        !sender.hasPermission("myscript.admin")) {
        sender.sendMessage(Component.text("No permission!").color(NamedTextColor.RED));
        return true;
    }
    
    // Check for specific admin permission
    if (args.length > 0 && args[0].equals("reload")) {
        if (!sender.hasPermission("myscript.admin")) {
            sender.sendMessage(Component.text("Admin only!").color(NamedTextColor.RED));
            return true;
        }
    }
    
    return true;
}
```

### Permission Nodes Best Practices

**Good permission naming:**
```
myscript.use          # Basic usage
myscript.command.fly  # Specific command
myscript.admin        # Admin features
myscript.*            # All permissions
```

**Bad permission naming:**
```
fly                   # Too generic, conflicts possible
MyScript.Use          # Don't use capitals
my-script-use         # Use dots, not dashes
```

### Complete Example

```java
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.permission.DynamicPermissionRegistry;
import dev.mukulx.javaskript.script.FoliaSupport;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import java.util.List;

@FoliaSupport
public class FlyCommand implements Listener, CommandExecutor, TabCompleter {
    
    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (!event.getPlugin().getName().equals("JavaSkript")) return;
        
        // Register permissions
        DynamicPermissionRegistry registry = 
            JavaSkriptPlugin.getInstance().getPermissionRegistry();
        
        // Basic fly permission
        registry.registerPermission(new Permission(
            "fly.use",
            "Allows toggling flight",
            PermissionDefault.OP
        ));
        
        // Fly for others permission
        registry.registerPermission(new Permission(
            "fly.others",
            "Allows toggling flight for other players",
            PermissionDefault.OP
        ));
    }
    
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players!").color(NamedTextColor.RED));
            return true;
        }
        
        // Check basic permission
        if (!player.hasPermission("fly.use")) {
            player.sendMessage(Component.text("No permission!").color(NamedTextColor.RED));
            return true;
        }
        
        // Toggle for another player
        if (args.length > 0) {
            if (!player.hasPermission("fly.others")) {
                player.sendMessage(Component.text("No permission to toggle flight for others!")
                    .color(NamedTextColor.RED));
                return true;
            }
            
            Player target = org.bukkit.Bukkit.getPlayer(args[0]);
            if (target == null) {
                player.sendMessage(Component.text("Player not found!").color(NamedTextColor.RED));
                return true;
            }
            
            boolean fly = !target.getAllowFlight();
            target.setAllowFlight(fly);
            player.sendMessage(Component.text("Toggled flight for " + target.getName() + ": " + 
                (fly ? "ON" : "OFF")).color(NamedTextColor.GREEN));
            return true;
        }
        
        // Toggle for self
        boolean fly = !player.getAllowFlight();
        player.setAllowFlight(fly);
        player.sendMessage(Component.text("Flight: " + (fly ? "ON" : "OFF"))
            .color(NamedTextColor.GREEN));
        return true;
    }
    
    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 1 && sender.hasPermission("fly.others")) {
            return org.bukkit.Bukkit.getOnlinePlayers().stream()
                .map(Player::getName)
                .toList();
        }
        return List.of();
    }
}
```

### Unregistering Permissions

Permissions are automatically unregistered when scripts are unloaded. You can also manually unregister:

```java
DynamicPermissionRegistry registry = 
    JavaSkriptPlugin.getInstance().getPermissionRegistry();

// Unregister specific permission
registry.unregisterPermission("myscript.use");

// Unregister all permissions registered by this script
registry.unregisterAll();
```

### Checking Permissions in Events

```java
@EventHandler
public void onBlockBreak(BlockBreakEvent event) {
    Player player = event.getPlayer();
    
    // Check permission before allowing action
    if (!player.hasPermission("myscript.break.special")) {
        if (event.getBlock().getType() == Material.DIAMOND_ORE) {
            event.setCancelled(true);
            player.sendMessage(Component.text("No permission to break diamond ore!")
                .color(NamedTextColor.RED));
        }
    }
}
```

### Default Permissions for All Players

If you want everyone to have a permission by default:

```java
Permission perm = new Permission(
    "myscript.use",
    "Basic usage permission",
    PermissionDefault.TRUE  // Everyone gets this
);
registry.registerPermission(perm);
```

### Op-Only Permissions

For admin/op-only features:

```java
Permission adminPerm = new Permission(
    "myscript.admin",
    "Admin commands",
    PermissionDefault.OP  // Only ops get this
);
registry.registerPermission(adminPerm);
```

### Permission Plugin Setup

**LuckPerms (Recommended):**

1. Install LuckPerms plugin
2. Grant permissions to players:
   ```
   /lp user Steve permission set myscript.use true
   ```
3. Grant permissions to groups:
   ```
   /lp group admin permission set myscript.admin true
   ```
4. View permissions:
   ```
   /lp user Steve permission info
   ```

**Without a Permission Plugin:**

If you don't have a permission plugin, only `PermissionDefault.TRUE` and `PermissionDefault.OP` will work. Players won't be able to get custom permissions unless they're ops.

### Troubleshooting Permissions

**Permission not working:**
1. Check the permission name is correct (case-sensitive)
2. Verify permission is registered (check console on script load)
3. Check player has the permission: `/lp user <player> permission check <permission>`
4. Ensure permission plugin is installed and working

**Permission not registered:**
1. Make sure you register in `PluginEnableEvent` for JavaSkript
2. Check console for errors during script load
3. Verify `DynamicPermissionRegistry` is accessible

**Everyone has permission when they shouldn't:**
1. Check `PermissionDefault` - should be `FALSE` or `OP`, not `TRUE`
2. Check permission plugin configuration
3. Verify no wildcard permissions are granted (`*` or `myscript.*`)

### Quick Reference

**Do I need to register permissions?**

| Scenario | Register? | Why? |
|----------|-----------|------|
| Op-only command | No | Undefined permissions are op-only by default |
| Everyone should have access | Yes | Use `PermissionDefault.TRUE` |
| Want it in LuckPerms list | Yes | Makes it visible in `/lp` commands |
| Want permission hierarchy | Yes | Need to define parent/child relationships |
| Just checking permission | No | `hasPermission()` works with unregistered permissions |

**Permission behavior summary:**

```java
// Unregistered permission
if (!sender.hasPermission("undefined.permission")) {
    // Non-ops: BLOCKED
    // Ops: ALLOWED
    // LuckPerms users with permission: ALLOWED
}

// Registered with PermissionDefault.FALSE
if (!sender.hasPermission("registered.false")) {
    // Non-ops: BLOCKED
    // Ops: BLOCKED (unless granted via LuckPerms)
    // LuckPerms users with permission: ALLOWED
}

// Registered with PermissionDefault.TRUE
if (!sender.hasPermission("registered.true")) {
    // Non-ops: ALLOWED
    // Ops: ALLOWED
    // Everyone: ALLOWED (unless explicitly denied)
}

// Registered with PermissionDefault.OP
if (!sender.hasPermission("registered.op")) {
    // Non-ops: BLOCKED
    // Ops: ALLOWED
    // LuckPerms users with permission: ALLOWED
}
```

**Best practices:**
- Don't register permissions for op-only commands (simpler)
- Register permissions if you want them visible in permission plugins
- Use `PermissionDefault.TRUE` for features everyone should access
- Use `PermissionDefault.OP` for admin features (or don't register at all)
- Always check permissions in commands, even if not registered

---

## Getting Plugin Instance

Scripts can access the JavaSkript plugin instance to use Bukkit's scheduler and other APIs.

### Method

```java
import dev.mukulx.javaskript.JavaSkriptPlugin;

JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
```

### Common Use Cases

#### Using Bukkit Scheduler
```java
import org.bukkit.Bukkit;
import dev.mukulx.javaskript.JavaSkriptPlugin;

// Run task later
Bukkit.getScheduler().runTaskLater(
    JavaSkriptPlugin.getInstance(),
    () -> {
        player.sendMessage("Hello!");
    },
    20L
);

// Run async task
Bukkit.getScheduler().runTaskAsynchronously(
    JavaSkriptPlugin.getInstance(),
    () -> {
        // Heavy computation here
    }
);
```

#### Getting Data Folder
```java
import java.io.File;
import dev.mukulx.javaskript.JavaSkriptPlugin;

File dataFolder = JavaSkriptPlugin.getInstance().getDataFolder();
File myFolder = new File(dataFolder, "mydata");
if (!myFolder.exists()) {
    myFolder.mkdirs();
}
```

#### Logging
```java
import org.bukkit.Bukkit;

// Simple logging
Bukkit.getLogger().info("[MyScript] Script loaded!");
Bukkit.getLogger().warning("[MyScript] Warning message");
Bukkit.getLogger().severe("[MyScript] Error message");
```

### Important Notes

- **Don't use in constructors**: The plugin instance is available, but avoid heavy operations in constructors
- **Use ScriptScheduler when possible**: It's easier and auto-cleans up tasks
- **Folia compatibility**: If using Bukkit scheduler directly, your script won't work on Folia. Use `@PaperOnly` annotation or ScriptScheduler instead

---

## Plugin Configuration

JavaSkript has a `config.yml` file in `plugins/JavaSkript/` with the following options:

### Hot Reload

```yaml
scripts:
  hot-reload:
    enabled: true # reload a script when its file changes
    delay-ms: 500 # wait after the last save
```

Compiled scripts are kept in `plugins/JavaSkript/cache/scripts/`. A script is compiled again only when its source, its dependencies, the server or an installed plugin changed. The folder can be deleted at any time.

### Script Settings

```yaml
scripts:
  # Automatically load all scripts on server startup
  auto-load: true
```

### Errors in Chat

```yaml
scripts:
  error-alerts: true
```

Players with `javaskript.admin` see script errors in chat with the file and line: compile errors when a script is saved or when they join, and errors of running scripts at most once a minute each. Hover for the code, click to copy.

### Dependency Settings

```yaml
dependencies:
  # Cache directory for downloaded Maven dependencies
  # Relative to the plugin folder
  cache-folder: "libs"
```

---

## ActionBarHelper

Comprehensive ActionBar API with gradients, animations, and MiniMessage support.

### Auto-Injection
```java
private ActionBarHelper actionBar; // Automatically injected!
```

### Simple Messages

#### `send(Player player, String text)`
Send a plain text action bar.
```java
actionBar.send(player, "Hello!");
```

#### `sendMini(Player player, String miniMessageText)`
Send with MiniMessage formatting.
```java
actionBar.sendMini(player, "<gradient:gold:yellow><bold>Fancy Text!</bold></gradient>");
actionBar.sendMini(player, "<red>HP</red> <aqua>Health</aqua>");
```

#### `send(Player player, String text, Duration duration)`
Send with auto-clear after duration.
```java
actionBar.send(player, "This disappears in 5 seconds", Duration.ofSeconds(5));
```

### Gradients

#### `gradient(String text)`
Create gradient text builder.
```java
actionBar.gradient("Beautiful Text")
    .colors(NamedTextColor.AQUA, NamedTextColor.LIGHT_PURPLE)
    .bold()
    .send(player);

actionBar.gradient("Rainbow!")
    .colors(NamedTextColor.RED, NamedTextColor.BLUE)
    .italic()
    .underlined()
    .send(player, Duration.ofSeconds(10));
```

### Progress Bars

#### `progressBar()`
Create a customizable progress bar.
```java
actionBar.progressBar()
    .current(75)
    .max(100)
    .length(20)
    .prefix("<gold> Power: </gold>")
    .showPercentage(true)
    .filledColor(NamedTextColor.YELLOW)
    .emptyColor(NamedTextColor.DARK_GRAY)
    .send(player);
```

### Persistent Messages

#### `sendPersistent(Player player, String text)`
Send a message that stays until manually cleared (refreshes every second).
```java
actionBar.sendPersistentMini(player, "<gradient:green:aqua>Persistent Message</gradient>");
// Stays until cleared
actionBar.clear(player);
```

### Animations

#### `sendAnimated(Player player, List<String> frames, long interval)`
Animate through multiple frames.
```java
List<String> frames = Arrays.asList(
    "<gray>Loading<white>.",
    "<gray>Loading<white>..",
    "<gray>Loading<white>..."
);
actionBar.sendAnimated(player, frames, 10L);

// With auto-stop
actionBar.sendAnimated(player, frames, 10L, Duration.ofSeconds(5));
```

### Quick Utilities

Pre-made components for common patterns.

#### Health Bar
```java
Component health = ActionBarHelper.Quick.healthBar(player.getHealth(), player.getMaxHealth());
actionBar.send(player, health);

// Custom length
Component health = ActionBarHelper.Quick.healthBar(20.0, 20.0, 15);
```

#### XP Bar
```java
Component xp = ActionBarHelper.Quick.xpBar(450, 1000);
actionBar.send(player, xp);
```

#### Cooldown Bar
```java
Component cooldown = ActionBarHelper.Quick.cooldownBar(5000, 10000); // 5s remaining of 10s
actionBar.send(player, cooldown);
```

#### Loading Animation
```java
List<String> loading = ActionBarHelper.Quick.loadingAnimation();
actionBar.sendAnimated(player, loading, 10L, Duration.ofSeconds(5));
```

#### Spinner Animation
```java
List<String> spinner = ActionBarHelper.Quick.spinnerAnimation();
actionBar.sendAnimated(player, spinner, 2L, Duration.ofSeconds(5));
```

#### Rainbow Animation
```java
List<String> rainbow = ActionBarHelper.Quick.rainbowAnimation("Rainbow Text!");
actionBar.sendAnimated(player, rainbow, 5L, Duration.ofSeconds(10));
```

### Broadcasting

#### `broadcast(String text)`
Send to all online players.
```java
actionBar.broadcast("Server message!");
actionBar.broadcastMini("<gradient:red:yellow>Important!</gradient>");
```

### Clearing

#### `clear(Player player)`
Clear the player's action bar and cancel any active tasks.
```java
actionBar.clear(player);
```

---

## TitleHelper & `Titles`

Send full-screen title and subtitle messages with fade timings, MiniMessage formatting, and automatic cleanup.

### Auto-Injection
```java
private TitleHelper titles; // Automatically injected!
// Alias: private TitleHelper title;
```

### Methods
```java
// Basic Title & Subtitle (supports MiniMessage and legacy color formatting)
titles.send(player, "<gold><bold>VICTORY!</bold></gold>", "<yellow>You completed the trial</yellow>");

// Title with Custom Fade Timings (in ticks: fadeIn, stay, fadeOut)
titles.send(player, "<gradient:#ff5555:#ffaa00>LEVEL UP</gradient>", "<gray>Reached Level 50</gray>", 10, 60, 20);

// Broadcast Title to All Online Players
titles.broadcast("<red><bold>BOSS SPAWNED</bold></red>", "<gray>Prepare for battle!</gray>");

// Clear Active Title
titles.clear(player);
```

---

## BossBarHelper & `BossBars`

Display custom progress boss bars at the top of player screens with colors, segment overlays, and animated countdowns.

### Auto-Injection
```java
private BossBarHelper bossbars; // Automatically injected!
// Alias: private BossBarHelper bossbar;
```

### Methods
```java
// Show BossBar to a player (text, progress from 0.0f to 1.0f, color, overlay style)
bossbars.show(player, "<gradient:#ff5555:#ffaa00>Dragon Health</gradient>", 0.75f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);

// Update progress and title dynamically
bossbars.setProgress(player, 0.50f);
bossbars.setText(player, "<gradient:#ff5555:#ffaa00>Dragon Health (50%)</gradient>");

// Hide and clean up
bossbars.hide(player);

// Broadcast to all players with timed animation (duration in ticks)
bossbars.broadcastAnimated("<gold>Double Experience Weekend</gold>", 1200L, BossBar.Color.YELLOW);
```

---

## Annotations

### `@FoliaSupport`

Mark your script as Folia-compatible.

```java
import dev.mukulx.javaskript.script.FoliaSupport;

@FoliaSupport
public class MyScript implements Listener {
    // This script works on both Paper and Folia
}
```

**When to use:**
- Your script uses ScriptScheduler (not Bukkit.getScheduler())
- Your script doesn't use location-dependent operations
- Your script is designed for Folia's regional threading

### `@PaperOnly`

Mark your script as Paper-only (won't load on Folia).

```java
import dev.mukulx.javaskript.script.PaperOnly;

@PaperOnly
public class MyScript implements Listener {
    // This script only works on Paper
}
```

**When to use:**
- Your script uses `Bukkit.getScheduler()` directly
- Your script uses Paper-specific APIs
- Your script can't be adapted for Folia

**Parameters:**
- `reason` - Explanation of why the script is Paper-only

### `@ScriptDependency`

Specify script dependencies (load order).

```java
import dev.mukulx.javaskript.script.ScriptDependency;

@ScriptDependency({"DatabaseHelper.java", "ConfigManager.java"})
public class MyScript implements Listener {
    // This script loads after its dependencies
}
```

**Parameters:**
- `value` - Array of script file names this script depends on

---

## Manual API Access

If auto-injection doesn't work, you can create APIs manually:

```java
import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.*;

public class MyScript {
    private ScriptScheduler scheduler;
    private ScriptConfig config;
    private DatabaseHelper database;
    
    public MyScript() {
        var plugin = JavaSkriptPlugin.getInstance();
        this.scheduler = new ScriptScheduler(plugin);
        this.config = new ScriptConfig(plugin, "MyScript.java");
        this.database = new DatabaseHelper(plugin, "MyScript.java");
    }
}
```

**Note:** Auto-injection is preferred. Only use manual creation if you need custom initialization.

---

## Script Lifecycle

Understanding how scripts are loaded and unloaded:

### Loading Process

1. **Compilation** - Script is compiled to bytecode
2. **Class Loading** - Class is loaded with dependencies
3. **Instance Creation** - Constructor is called (keep it lightweight!)
4. **API Injection** - APIs are injected into fields
5. **Registration** - Events and commands are registered

### What Happens Automatically

- **Listener Registration**: If your class implements `Listener`, events are auto-registered
- **Command Registration**: If your class implements `CommandExecutor`, command is auto-registered
  - Command name is derived from class name (e.g., `FlyCommand` → `/fly`)
- **API Injection**: Fields named `scheduler`, `config`, `database`, `db`, `placeholders`, or `papi` are auto-injected
- **Cleanup**: On unload, all tasks, events, commands, and database connections are cleaned up

### Constructor Guidelines

```java
public class MyScript implements Listener {
    
    // Good: Declare fields
    private ScriptScheduler scheduler;
    private Map<UUID, Integer> playerData = new HashMap<>();
    
    public MyScript() {
        // Good: Initialize simple data structures
        // Good: Set up variables
        
        // Avoid: Don't use APIs here (not injected yet!)
        // scheduler.runLater(...); // Will be null!
        
        // Avoid: Don't register events/commands (done automatically)
        // Avoid: Don't do heavy operations
    }
    
    // Good: Use APIs in event handlers
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        scheduler.runLater(() -> {
            // This works!
        }, 20L);
    }
}
```

---

## External Dependencies

Scripts can use external Maven dependencies using the `@dependency` comment.

### Syntax

```java
// @dependency groupId:artifactId:version

// Example: Using Gson
// @dependency com.google.code.gson:gson:2.10.1

import com.google.code.gson.Gson;

public class MyScript {
    private Gson gson = new Gson();
    
    // Use gson...
}
```

### Multiple Dependencies

```java
// @dependency com.google.code.gson:gson:2.10.1
// @dependency com.zaxxer:HikariCP:5.1.0
// @dependency org.xerial:sqlite-jdbc:3.53.1.0

import com.google.code.gson.Gson;
import com.zaxxer.hikari.HikariDataSource;
```

### How It Works

1. JavaSkript parses `@dependency` comments
2. Downloads JARs from a mirror of Maven Central, and from Maven Central itself what the mirror does not have
3. Caches them in `plugins/JavaSkript/libs/`
4. Adds them to the script's classpath
5. Resolves what those libraries need themselves, at every level, following parent POMs, BOMs and exclusions. When two libraries want different versions, the one declared closest to your script wins

### Notes

- Dependencies are downloaded on first load (may take a few seconds)
- Cached dependencies are reused across reloads and restarts, also without internet access
- Add the version you want as your own `@dependency` line if a library picks one you do not want
- Use exact versions for reproducibility
- Check Maven Central for available versions

---

## DialogHelper

The full Paper Dialog API with builders. [Form](#form) is shorter for most dialogs.

### Auto-Injection
```java
private DialogHelper dialog; // Automatically injected!
```

### Methods

#### Quick Dialogs
```java
// Alert notice
dialog.alert(player, "<gold>Alert</gold>", "This is an alert message!");

// Confirmation with callbacks
dialog.confirm(player, "<red>Reset?</red>", "Are you sure?", 
    p -> p.sendMessage("Reset!"), 
    p -> p.sendMessage("Cancelled.")
);

// Form prompt input
dialog.input(player, "Enter Nickname", "Type your new name:", (val, p) -> {
    p.sendMessage("New nickname: " + val);
});
```

`dialog.beforeJoin(...)` shows dialogs [before a player joins](#dialogs-before-joining).

#### Fluent Custom Dialogs
```java
dialog.multiAction("<gold>Custom Menu</gold>")
    .body("<gray>Choose an option below:</gray>")
    .columns(2)
    .button("Heal Me", p -> p.setHealth(p.getMaxHealth()))
    .button("Website", DialogActions.openUrl("https://papermc.io"))
    .button("Run Command", DialogActions.runCommand("/spawn"))
    .exitAction("Close")
    .send(player);
```

---

## PDCHelper (PersistentData / NBT)

Minimal PersistentDataContainer manipulation on `ItemStack`, `Entity`, `LivingEntity`, `Player`, `BlockState`, `Chunk`, and `World`.

### Auto-Injection
```java
private PDCHelper pdc; // Automatically injected!
```

### Methods

#### Storing Data on Items
```java
pdc.set(item, "custom_id", "hyperion_blade");
pdc.set(item, "bonus_damage", 25.0);
pdc.set(item, "level_required", 10);
pdc.set(item, "soulbound", player.getUniqueId());
pdc.set(item, "untradeable", true);
```

#### Storing Data via ItemBuilder
```java
ItemStack sword = new ItemBuilder(Material.NETHERITE_SWORD)
    .name("<gold>Hyperion Blade</gold>")
    .pdc("custom_id", "hyperion_blade")
    .pdc("bonus_damage", 25.0)
    .pdc("soulbound", true)
    .build();
```

#### Reading Data from Items
```java
if (pdc.has(item, "custom_id")) {
    String id = pdc.getString(item, "custom_id");
    double bonus = pdc.getDouble(item, "bonus_damage", 0.0);
    int level = pdc.getInt(item, "level_required", 1);
    boolean isSoulbound = pdc.getBoolean(item, "soulbound", false);
    UUID owner = pdc.getUUID(item, "soulbound_uuid");
}
```

#### Storing & Reading Data on Entities / Mobs
```java
// Tagging a mob
pdc.set(zombie, "boss_type", "inferno_titan");
pdc.set(zombie, "drop_multiplier", 3);

// Reading in an event
@EventHandler
public void onBossDeath(EntityDeathEvent event) {
    LivingEntity entity = event.getEntity();
    if (pdc.has(entity, "boss_type")) {
        String type = pdc.getString(entity, "boss_type");
        int multiplier = pdc.getInt(entity, "drop_multiplier", 1);
        // Custom loot logic
    }
}
```

---

## HologramHelper (Display Entities)

Modern Paper Display Entity system for creating zero-lag floating text, 3D items, and 3D blocks without armor stands or external plugins.

### Usage: Injection or Static Facade
```java
// Option A: Auto-injected field
private HologramHelper holograms;

// Option B: 1-line static facade anywhere (no injection needed!)
Holograms.text(loc, "<gold><bold>SPAWN POINT</bold></gold>");
Holograms.item(loc, new ItemStack(Material.NETHER_STAR));
Holograms.create(loc, "<yellow>Line 1", "<gold>Line 2").spawn();
```

### Methods

#### 1. Dynamic Auto-Refreshing Leaderboard
```java
Hologram holo = holograms.create(location)
    .line("<gradient:#ff5555:#ffaa00><bold> LEADERBOARD </bold></gradient>")
    .line("<yellow>#1 Mukul - 1,450 Kills</yellow>")
    .line("")
    .line(() -> "<gray>Online: <green>" + Bukkit.getOnlinePlayers().size() + "</green></gray>")
    .billboard(Display.Billboard.CENTER)
    .shadow(true)
    .lineSpacing(0.28)
    .updateInterval(20) // Updates dynamic lines every second
    .spawn();
```

#### 2. Floating 3D Item Showcase
```java
ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);

holograms.create(location)
    .line("<gradient:#aa00aa:#ff55ff><bold>Excalibur</bold></gradient>")
    .item(sword, 1.2)
    .glowing(true)
    .glowColor(Color.PURPLE)
    .spawn();
```

#### 3. Floating 3D Block Showcase
```java
holograms.create(location)
    .line("<aqua><bold>Enchantment Altar</bold></aqua>")
    .block(Material.ENCHANTING_TABLE)
    .scale(0.8)
    .spawn();
```

#### 4. Hologram Management
```java
holo.teleport(newLocation); // There at once; slideTo moves it smoothly
holo.setLine(0, "<green>New Title</green>");
holo.remove(); // Despawn specific hologram
holograms.removeAll(); // Clear all holograms
```

#### 5. Movement
```java
holograms.create(location)
    .line("<gold>Daily reward")
    .item(new ItemStack(Material.CHEST), 2.5)
    .spin() // one turn in 4 seconds
    .bob()  // gently up and down
    .spawn();
```

| Method | What it does |
|--------|--------------|
| `spin()`, `spin(secondsPerTurn)` | Turns items and blocks all the time. A negative number turns the other way. Text stays readable |
| `bob()`, `bob(height, seconds)` | Floats up and down all the time |
| `slide(x, y, z, seconds)` | Moves by some blocks, once |
| `slideTo(location, seconds)` | Moves to a place, once |
| `turn(degrees, seconds)` | Turns once, clockwise seen from above |
| `grow(size, seconds)` | Changes the size once. 1 is normal, 0 can't be seen |
| `then(action)` | Runs something once, when every slide, turn and grow so far is over |
| `stopSpin()`, `stopBob()`, `stopMoving()` | Stops it where it is |

Movements can run at the same time, and a new one takes over smoothly from where the last one is. Slides add up, so `slide(0, 3, 0, 1)` and later `slide(0, -3, 0, 1)` always lead back to the start. With 0 seconds, a change is there at once:

```java
// Pops up out of nothing
holograms.create(location).item(coin, 2).grow(0, 0).grow(1, 0.5).spawn();
```

Items and blocks turn to the player's camera by default and stop doing that once they spin or turn. For something that only slides, such as a door, use `blockFixed(material, size)` or `itemFixed(item, size)`. A size of 1 is as large as a real block. Players can walk through displays.

The game of each player draws the movement, so the server sends only a few small updates a second, and none while nobody is near. Everything goes on when a chunk loads again. A slide, turn or grow is over at once when its chunk unloads.

#### 6. Clicks
```java
Hologram crate = holograms.create(location).item(new ItemStack(Material.CHEST), 2.5).spin();
crate.onClick(player -> {
    crate.clearClicks(); // only once
    crate.grow(1.5, 1).then(crate::remove);
    send(player, "<gold>You opened it!");
});
crate.spawn();
```

- `onClick(player -> ...)` runs for both mouse buttons, `onLeftClick` and `onRightClick` for one of them. Holding the right button down counts as one click.
- The area that can be clicked fits the lines and moves with them. `clickArea(width, height)` sets it yourself.
- Players can't break or place blocks through that area, so keep it small. `clearClicks()` takes it away.
- Spectators and players who can't see the hologram can't click it.

---

## CooldownHelper (Rate Limiting & Tickers)

Thread-safe, memory-leak-free cooldown engine for player abilities, combat tags, commands, and global server rate limits.

### Usage: Injection or Static Facade
```java
// Option A: Auto-injected field
private CooldownHelper cooldowns;

// Option B: 1-line static facade anywhere (no injection needed!)
if (Cooldowns.has(player, "fireball")) {
    double sec = Cooldowns.remainingSeconds(player, "fireball");
    Players.msg(player, "<red>Wait " + sec + "s!");
    return;
}
Cooldowns.set(player, "fireball", Duration.ofSeconds(15));
Cooldowns.showTicker(player, "fireball", "Fireball");
```

### Methods & Features

#### 1. Checking & Starting Cooldowns
```java
// Check if player is on cooldown
if (cooldowns.isOnCooldown(player, "fireball")) {
    long remainingSec = cooldowns.getRemainingSeconds(player, "fireball");
    player.sendMessage("§cFireball on cooldown: " + remainingSec + "s");
    return;
}

// Start 15-second cooldown
cooldowns.set(player, "fireball", Duration.ofSeconds(15));
```

#### 2. Animated Action Bar Progress Tickers
Automatically displays a smooth ticking progress bar on the player's action bar until the cooldown finishes, then confirms readiness!
```java
// Displays: "Fireball [■■■■■■□□□□] 4.2s" -> " Fireball Ready to use!"
cooldowns.startActionBarTicker(player, "fireball", "Fireball");
```

#### 3. Global Server-Wide Rate Limits
```java
// Limit a server command to once every 30 seconds across all players
if (cooldowns.isGlobalOnCooldown("server_poll")) {
    long remaining = cooldowns.getGlobalRemainingSeconds("server_poll");
    sender.sendMessage("§cPoll already active! Wait " + remaining + "s.");
    return;
}
cooldowns.setGlobal("server_poll", Duration.ofSeconds(30));
```

#### 4. Reset & Cleanup
```java
cooldowns.reset(player, "fireball"); // Clear specific ability
cooldowns.resetAll(player);          // Clear all cooldowns for player
cooldowns.resetGlobal("server_poll");// Clear specific global cooldown
cooldowns.purgeExpired();            // Automatically done: purges expired memory
```

---

## EventHelper (Lambda Events)

Register event listeners in **1 line** using lambdas without creating `Listener` classes or writing `@EventHandler`.

### Auto-Injection
```java
private EventHelper events;
```

### 1. Basic 1-Line Listener
```java
events.on(PlayerJoinEvent.class, e -> {
    e.getPlayer().sendMessage("§aWelcome to the server!");
});
```

### 2. Filtered Events
Execute only when a condition passes (saves CPU and indentation):
```java
events.on(BlockBreakEvent.class, e -> e.getBlock().getType() == Material.DIAMOND_ORE, e -> {
    e.getPlayer().sendMessage("§bYou found Diamonds!");
});
```

### 3. Run-Once Listeners (`once`)
Automatically unregisters itself after 1 execution (great for tutorials, quests, or first clicks):
```java
events.once(PlayerInteractEvent.class, e -> {
    e.getPlayer().sendMessage("§eFirst interaction complete!");
});
```

### 4. Advanced Subscriptions (`EventSubscription`)
```java
EventSubscription<EntityDamageByEntityEvent> sub = events.on(EntityDamageByEntityEvent.class, e -> {
    // Combat handler
})
.maxExecutions(20)                 // Auto-unsubscribes after 20 hits
.expireAfter(Duration.ofMinutes(2)) // Auto-unsubscribes after 2 minutes
.onExpire(() -> {
    Bukkit.broadcast(Component.text("Combat period ended."));
});

// Or cancel manually at any time:
sub.unsubscribe();
```

### 6. Inter-Script Custom Events (Pub/Sub Event Bus)

Broadcast custom events to any other script on the server without compile-time class dependencies:

```java
// In Script A (Broadcaster):
events.fire("quest_completed", player, "ancient_ruins", 500);

// In Script B (Listener):
events.onCustom("quest_completed", ctx -> {
    Player player = ctx.getPlayer();
    String quest = ctx.get(1, String.class);
    int coins = ctx.get(2, Integer.class, 0);

    Economy.deposit(player, coins);
    Players.msg(player, "<green>Reward received for " + quest);
});

// Or listen once:
events.onceCustom("first_blood", ctx -> {
    Player killer = ctx.getPlayer();
    Players.broadcast("<red><bold>" + killer.getName() + " got First Blood!</bold></red>");
});
```

All custom event listeners are automatically unregistered when the script unloads or reloads.

---

## PlayerHelper & `Players` (Universal Player Utility)

Streamlines player communication, audio-visual feedback, stats manipulation, and spatial queries.
Usable via auto-injection (`private PlayerHelper players;`) or statically anywhere via `Players`.

### 1. 1-Line Messaging & Broadcasts
```java
// Supports MiniMessage gradients & legacy & codes with default italics stripped:
Players.msg(player, "<gradient:#ff5555:#ffaa00><bold>Victory!</bold></gradient>");
Players.broadcast("<yellow> Mukul joined the realm!");
```

### 2. Audio & Visuals
```java
Players.sound(player, Sound.ENTITY_PLAYER_LEVELUP);
Players.sound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.5f);
Players.title(player, "<gold>LEVEL UP", "<yellow>You reached level 10!");
Players.actionBar(player, "<red> +25 Damage Dealt");

// Dedicated 1-line audio fanfares & feedback chords via Sounds facade:
Sounds.success(player);  // High-pitch chime for completed actions
Sounds.fail(player);     // Low bass note for errors / denied actions
Sounds.click(player);    // UI button click
Sounds.levelup(player);  // Grand level up fanfare
Sounds.chime(player);    // Notification bell chime
Sounds.play(loc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER);
```

### 3. Stats, Healing & Inventory
```java
Players.heal(player);     // Restores full max health, clears fire & negative potions
Players.feed(player);     // Restores 20 food level & 20 saturation
Players.clearInventory(player);
Players.give(player, sword, shield); // Safely drops leftover items if inventory full
```

### 4. Potion Effects (All Vanilla, 1.21 & Paper 26.2 Effects)
```java
// 1-line shortcuts with seconds and amplifier:
Players.speed(player, 10, 1);           // Speed II for 10s
Players.strength(player, 15, 0);        // Strength I for 15s
Players.invisibility(player, 30);       // Invisibility for 30s
Players.glowing(player, 5);             // Glowing for 5s
Players.fireResistance(player, 60);     // Fire Resistance for 60s
Players.jumpBoost(player, 10, 2);       // Jump Boost III for 10s

// 1.21 Trial Chambers Effects:
Players.windCharged(player, 10);        // Wind Charged
Players.weaving(player, 10);            // Weaving
Players.oozing(player, 10);             // Oozing
Players.infested(player, 10);           // Infested
Players.trialOmen(player, 30, 0);       // Trial Omen
Players.raidOmen(player, 30, 0);        // Raid Omen

// Paper 26.2 Nautilus Effect:
Players.breathOfTheNautilus(player, 20); // Breath of the Nautilus

// Flexible string lookup (supports names, namespaces & user aliases):
Players.addEffect(player, "speed", 10, 1);
Players.addEffect(player, "minecraft:haste", 20, 0);
Players.removeEffect(player, "poison");

// Status checks & cleanup:
if (Players.hasEffect(player, "speed")) { ... }
Players.clearNegativeEffects(player); // Clears all harmful/negative effects
Players.clearEffects(player);         // Clears all active effects
```

### 5. Spatial & Lightning
```java
Players.lightningEffect(player); // Harmless visual lightning (no damage/fire)
Players.lightning(loc);          // Real lightning strike

// Find nearby players within radius:
for (Player target : Players.nearby(player.getLocation(), 10.0)) {
    Players.msg(target, "<red>You were caught in the blast radius!");
}
```

---

## ChatHelper (Interactive Chat API)

A modern, complete chat engine for interactive buttons, confirmation workflows, private prompts, paginated lists, and pixel-perfect centered text banners.

### Auto-Injection
```java
private ChatHelper chat;
```

### 1. Interactive ChatBuilder (Buttons, Hover, & Lambda Actions)
```java
chat.builder()
    .text("<yellow>Special Offer: ")
    // Click to execute command:
    .clickRun("<green><bold>[Claim Kit]</bold></green>", "/kit starter", "<gray>Click to claim kit")
    .space()
    // Click to prefill chatbox:
    .clickSuggest("<aqua>[Message]</aqua>", "/msg mukul ", "<gray>Click to reply")
    .space()
    // Click to copy text:
    .clickCopy("<light_purple>[IP]</light_purple>", "play.myserver.net", "<gray>Copy server IP")
    .space()
    // Click to open URL:
    .clickUrl("<gold>[Discord]</gold>", "https://discord.gg/minecraft", "<gray>Open Discord")
    .space()
    // Click to execute an in-memory Java lambda callback directly!
    .clickAction("<yellow>[ Mystery Box]</yellow>", p -> {
        Players.sound(p, Sound.ENTITY_PLAYER_LEVELUP);
        Players.msg(p, "<green> You triggered a live Java lambda action!");
    }, "<gray>Click for surprise")
    .send(player);
```

### 2. 1-Line Confirmations (`chat.confirm`)
Automates clickable `[CONFIRM]` and `[CANCEL]` buttons with automatic single-use token invalidation and timeouts:
```java
chat.confirm(player)
    .question("<gold>Purchase <yellow>Fly Perk</yellow> for <green>$5,000</green>?")
    .accept("<green><bold>[CONFIRM]</bold></green>", p -> {
        Players.msg(p, "<green>Perk activated!");
    })
    .deny("<red><bold>[CANCEL]</bold></red>", p -> {
        Players.msg(p, "<red>Purchase canceled.");
    })
    .timeout(Duration.ofSeconds(30))
    .send();
```

### 3. Private Chat Input Prompts (`chat.prompt`)
Hides player's next chat message from everyone else and delivers it to a callback:
```java
// General text prompt:
chat.prompt(player, "<yellow>Type your warp name in chat (or 'cancel'):", (p, name) -> {
    Players.msg(p, "<green>Warp '" + SafeText.of(name) + "' created!");
});

// Validated number prompt (with auto-bounds checking and re-prompting):
chat.promptInteger(player, "<yellow>Enter deposit amount (1 - 1000):", 1, 1000, (p, amount) -> {
    Players.msg(p, "<green>Deposited $" + amount);
});
```

### 4. Paginated Lists with Clickable Page Controls (`chat.pager`)
```java
chat.pager(player, "Server Warps", warpList)
    .pageSize(7)
    .header("<gold> %title% <gray>(Page %page%/%max%)</gray> ")
    .formatter((index, warp) -> "<yellow>#" + index + " <white>" + warp)
    .send(1); // Clickable [< Previous] & [Next >] buttons automatically work!
```

### 5. Pixel-Perfect Centered Text
```java
chat.sendCentered(player, "<gradient:#ff5555:#ffaa00><bold> MYTHIC EVENT </bold></gradient>");
chat.sendCentered(player, "<gray>Double EXP is now live!</gray>");
```

---

## CommandHelper (Fluent Commands)

Build and register dynamic commands fluently with automatic player/console isolation, permission checks, custom arguments, and subcommands.

### Auto-Injection
```java
private CommandHelper commands; // Automatically injected!
```

### 1. Basic Player Command
```java
commands.create("fly")
    .description("Toggle creative flight")
    .permission("script.fly")
    .executesPlayer(ctx -> {
        Player player = ctx.getPlayer();
        boolean allow = !player.getAllowFlight();
        player.setAllowFlight(allow);
        Players.msg(player, "<green>Flight " + (allow ? "enabled" : "disabled"));
    })
    .register();
```

### 2. Commands with Typed Arguments
```java
commands.create("heal")
    .description("Heal yourself or another player")
    .permission("script.heal")
    .optionalArgument(CommandArgument.player("target"))
    .executesPlayer(ctx -> {
        Player target = ctx.hasArgument("target") 
            ? ctx.getArgument("target", Player.class) 
            : ctx.getPlayer();
        
        Players.heal(target);
        Players.msg(target, "<green>You have been healed!");
        if (target != ctx.getPlayer()) {
            Players.msg(ctx.getPlayer(), "<green>Healed " + target.getName());
        }
    })
    .register();
```

### 3. Subcommands & Tab Completion
```java
commands.create("warp")
    .description("Server warp system")
    .subcommand("set", sub -> sub
        .permission("script.warp.admin")
        .argument(CommandArgument.string("name"))
        .executesPlayer(ctx -> {
            String name = ctx.getArgument("name", String.class);
            Players.msg(ctx.getPlayer(), "<green>Warp '" + name + "' created.");
        })
    )
    .subcommand("tp", sub -> sub
        .argument(CommandArgument.string("name"))
        .executesPlayer(ctx -> {
            String name = ctx.getArgument("name", String.class);
            // Teleport logic
        })
    )
    .register();
```

---

## RecipeHelper (Custom Recipes)

Create custom crafting table recipes, furnace recipes, and smithing upgrades that automatically unregister when the script reloads or unloads.

### Auto-Injection
```java
private RecipeHelper recipes; // Automatically injected!
```

### 1. Shaped Recipe
```java
ItemStack excalibur = Items.create(Material.NETHERITE_SWORD, "<gradient:#ffaa00:#ff5555><bold>EXCALIBUR</bold></gradient>");

recipes.shaped("excalibur", excalibur)
    .shape(
        " N ",
        " N ",
        " S "
    )
    .set('N', Material.NETHERITE_INGOT)
    .set('S', Material.STICK)
    .register();
```

### 2. Shapeless Recipe
```java
ItemStack superApple = Items.create(Material.ENCHANTED_GOLDEN_APPLE);

recipes.shapeless("super_apple", superApple)
    .add(Material.GOLD_BLOCK, 8)
    .add(Material.APPLE, 1)
    .register();
```

### 3. Smelting, Campfire & Stonecutting Recipes
```java
// Furnace recipe: 100 ticks (5 seconds), 1.0 XP
recipes.furnace("quick_iron", new ItemStack(Material.IRON_INGOT), Material.RAW_IRON)
    .cookingTime(100)
    .experience(1.0f)
    .register();

// Blast furnace: 50 ticks (2.5 seconds)
recipes.blasting("quick_blast", new ItemStack(Material.IRON_INGOT), Material.RAW_IRON)
    .cookingTime(50)
    .register();

// Smoker: fast food cooking
recipes.smoking("crispy_steak", new ItemStack(Material.COOKED_BEEF), Material.BEEF)
    .cookingTime(50)
    .register();

// Campfire recipe
recipes.campfire("roasted_marshmallow", new ItemStack(Material.SUGAR), Material.SLIME_BALL)
    .cookingTime(200)
    .register();

// Stonecutter recipe
recipes.stonecutting("carved_andesite", new ItemStack(Material.POLISHED_ANDESITE), Material.ANDESITE)
    .register();
```

---

## EconomyHelper & `Economy` (Universal Economy Engine)

A complete, zero-compromise Economy engine that bridges **Vault** (EssentialsX, CMI, UltraEconomy, etc.), JavaSkript's **Built-in SQLite Persistent Storage**, and **Custom Multi-Currencies** (Gems, Tokens, Credits).

### Configuration (`config.yml`)
The economy subsystem is disabled by default so it does not load or touch any databases until enabled. When enabled, it hooks into your server's existing economy plugins via Vault:

```yaml
modules:
  economy:
    enabled: false
    mode: vault # vault | builtin | auto (Vault if present, else builtin)
    register-vault-service: false # builtin/auto only
    currency:
      symbol: "$"
      name-singular: Coin
      name-plural: Coins
      starting-balance: 0.0
```

A script can also supply the whole economy itself; see [Custom Economies](#6-custom-economies-replace-the-main-economy).

### Auto-Injection & Static Facade
```java
// Option A: Auto-injected in any script
private EconomyHelper economy;

// Option B: Static 1-line facade anywhere
Economy.getBalance(player);
```

### 1. Balance Checks & Formatted Strings
```java
double bal = Economy.getBalance(player);

// Full formatted currency with commas:
String formatted = Economy.format(1500.50);      // "$1,500.50"

// Compact suffix format:
String compact = Economy.formatShort(1500000);   // "$1.5M"
```

### 2. Transactions (Withdraw, Deposit, Set)
```java
// Check balance:
if (Economy.has(player, 250.0)) {
    EconomyResult result = Economy.withdraw(player, 250.0);
    if (result.isSuccess()) {
        Players.msg(player, "<green>Paid " + Economy.format(250.0));
    }
}

// Deposit:
Economy.deposit(player, 500.0);

// Set absolute balance:
Economy.set(player, 1000.0);
```

### 3. Safe Atomic Player Payments (`Economy.transfer`)
Transfers money between two players with transactional rollback protection:
```java
EconomyResult result = Economy.transfer(sender, receiver, 100.0);
if (result.isSuccess()) {
    Players.msg(sender, "<green>Sent $100 to " + receiver.getName());
    Players.msg(receiver, "<green>Received $100 from " + sender.getName());
} else {
    Players.msg(sender, "<red>Payment failed: " + result.getErrorMessage());
}
```

### 4. Leaderboard (`Economy.getTopBalances`)
Works with the built-in engine and with any custom provider that implements `getTopBalances`. Vault cannot list accounts, so it returns an empty list there.
```java
// Get top 10 richest players on the server:
List<Map.Entry<UUID, Double>> top = Economy.getTopBalances(10);
for (Map.Entry<UUID, Double> entry : top) {
    OfflinePlayer p = Bukkit.getOfflinePlayer(entry.getKey());
    String line = p.getName() + ": " + Economy.format(entry.getValue());
}
```

### 5. Multi-Currency Support (Gems, Tokens, Credits)

You can create and register secondary currencies alongside the main server economy.

#### A. Creating a Custom Currency Provider
Implement `EconomyProvider` (storing data in memory, SQLite, or player PDC):
```java
public class GemsCurrencyProvider implements EconomyProvider {
    private final Map<UUID, Double> gems = new ConcurrentHashMap<>();

    @Override public String getName() { return "Gems"; }
    @Override public String getCurrencySymbol() { return "GEMS"; }
    @Override public String getCurrencySingular() { return "Gem"; }
    @Override public String getCurrencyPlural() { return "Gems"; }

    @Override public double getBalance(UUID uuid) { return gems.getOrDefault(uuid, 0.0); }

    @Override
    public EconomyResult withdraw(UUID uuid, double amount) {
        double current = getBalance(uuid);
        if (current < amount) return EconomyResult.fail("Insufficient gems", current);
        double next = current - amount;
        gems.put(uuid, next);
        return EconomyResult.success(amount, next);
    }

    @Override
    public EconomyResult deposit(UUID uuid, double amount) {
        double next = getBalance(uuid) + amount;
        gems.put(uuid, next);
        return EconomyResult.success(amount, next);
    }

    @Override
    public EconomyResult set(UUID uuid, double amount) {
        gems.put(uuid, amount);
        return EconomyResult.success(amount, amount);
    }

    @Override public String format(double amount) { return "GEMS" + (int) amount; }
    @Override public String formatShort(double amount) { return format(amount); }
}
```

#### B. Registering the Custom Currency
```java
// Register in your script's onEnable():
economy.registerCurrency("gems", new GemsCurrencyProvider());

// Look it up anywhere, or remove it again
Economy.currency("gems").ifPresent(gems -> gems.deposit(player, 5));
Economy.unregisterCurrency("gems");
```

A currency a script registers is removed automatically when that script unloads or reloads, so register it again in `onEnable()`. A config reload (`/js reload`) keeps it.

Set `modules.teams.bank.currency: gems` to make team banks use it.

#### C. Multi-Balance Hybrid Transaction (Coins + Gems)
Purchase an item requiring **both** $5,000 Coins AND 25 Gems with full rollback safety:
```java
double costCoins = 5000.0;
double costGems = 25.0;

EconomyProvider gems = Economy.currency("gems").orElseThrow();

// 1. Verify player can afford both
if (!Economy.has(player, costCoins) || !gems.has(player, costGems)) {
    Players.msg(player, "<red>You need " + Economy.format(costCoins) + " and " + gems.format(costGems) + "!");
    return;
}

// 2. Perform atomic multi-balance withdrawal
EconomyResult resCoins = Economy.withdraw(player, costCoins);
EconomyResult resGems = gems.withdraw(player, costGems);

if (resCoins.isSuccess() && resGems.isSuccess()) {
    Players.msg(player, "<green> Purchased Mythic Relic with Coins & Gems!");
    Players.sound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE);
    // Give item...
} else {
    // Transaction failed - rollback whichever was charged
    if (resCoins.isSuccess()) Economy.deposit(player, costCoins);
    if (resGems.isSuccess()) gems.deposit(player, costGems);
    Players.msg(player, "<red> Transaction failed. Funds refunded.");
}
```

#### D. Currency Exchange (Convert Coins to Gems)
Convert $10,000 Coins into 10 Gems:
```java
if (Economy.has(player, 10000.0)) {
    Economy.withdraw(player, 10000.0);
    gems.deposit(player, 10.0);
    Players.msg(player, "<green>Converted $10,000 Coins into 10 Gems!");
}
```

### 6. Custom Economies (Replace the Main Economy)

A script can provide the server's main economy. Implement `EconomyProvider` as in [section 5](#a-creating-a-custom-currency-provider), then:
```java
public void onEnable() {
    economy.setProvider(new MyEconomy());
}
```

From then on every economy call goes to it: `Economy.*`, the injected `EconomyHelper`, team banks and, if `register-vault-service` is on, every Vault plugin on the server. It works even with `modules.economy.enabled: false`.

- `Economy.getProvider()` returns the provider in use, and `economy.hasCustomProvider()` reports whether one is set.
- `economy.resetProvider()` returns to the economy in `config.yml`.
- The provider is removed automatically when the script that defined it unloads, so a reload never leaves calls going to unloaded code. Set it again in `onEnable()`.
- Override `getTopBalances(int limit)` to support leaderboards.
- Store balances somewhere persistent (the [DatabaseHelper](#databasehelper), a file, ...); JavaSkript does not save a custom provider's data.

---

## External Plugin & Addon Integration

JavaSkript provides a fully open API and addon architecture allowing other Bukkit/Paper plugins to interact with scripts, register custom field injectors, listen to script lifecycle events, and call script methods dynamically.

### 1. Static Access

External plugins can access JavaSkript's API directly through the static `JavaSkript` facade without needing plugin casting:

```java
import dev.mukulx.javaskript.JavaSkript;
import dev.mukulx.javaskript.api.JavaSkriptAPI;

if (JavaSkript.isAvailable()) {
    JavaSkriptAPI api = JavaSkript.getAPI();
    // Access all JavaSkript systems
}
```

### 2. Addon Registration

External plugins can register themselves as formal JavaSkript addons with metadata and lifecycle hooks:

```java
import dev.mukulx.javaskript.JavaSkript;
import dev.mukulx.javaskript.api.addon.AddonContext;
import dev.mukulx.javaskript.api.addon.JavaSkriptAddon;

public class MyDiscordBridgeAddon implements JavaSkriptAddon {

    @Override
    public String getName() {
        return "JavaSkript-Discord";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public String getAuthor() {
        return "Developer";
    }

    @Override
    public String getDescription() {
        return "Bridges Discord bot features directly into JavaSkript scripts";
    }

    @Override
    public void onEnable(AddonContext context) {
        // Everything added through the context is removed when the addon goes
        context.inject(DiscordService.class, (script, type, name) -> new DiscordService());
        context.resourcePack("main").texture("gui/badge", png).register();
        context.onDisable(() -> bot.shutdown());
    }
}

// Register during plugin onEnable:
JavaSkript.registerAddon(new MyDiscordBridgeAddon());
```

Registered addons are visible in-game via `/js addons`.

- An addon is unregistered when its plugin is disabled, together with its injectors and resource packs. Injectors registered with `JavaSkript.registerInjector` go when the plugin they come from is disabled.
- `getDependencies()` returns the names of addons that must be enabled first; the addon waits for them. `getMinimumVersion()` returns the oldest JavaSkript version it works with.
- An addon that throws in `onEnable` is not registered, and a second addon cannot use a name that is taken. Both are logged.
- The older `onEnable(JavaSkriptAPI)` and `onDisable(JavaSkriptAPI)` still work.

### 3. Custom Field Injectors

Addons and external plugins can register custom field injectors. Any `.java` script that declares a field matching the registered class type or field name will automatically receive the injected instance:

```java
// Option A: Register by Class Type
JavaSkript.registerInjector(DiscordService.class, (scriptInstance, fieldType, fieldName) -> {
    return new DiscordService(scriptInstance.getScriptKey());
});

// Option B: Register by Field Name
JavaSkript.registerInjector("discord", (scriptInstance, fieldType, fieldName) -> {
    return new DiscordService(scriptInstance.getScriptKey());
});
```

Scripts can then use the custom addon API with zero boilerplate:

```java
// Inside any script: MyScript.java
public class MyScript implements Listener {

    private DiscordService discord; // Automatically injected by your addon!

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        discord.sendMessage("Player " + event.getPlayer().getName() + " joined!");
    }
}
```

If the injected object implements `java.lang.AutoCloseable`, JavaSkript will automatically call `close()` when the script unloads or reloads!

### 4. Bukkit Lifecycle Events

Other plugins can listen to standard Bukkit events fired across the script lifecycle:

| Event | Description |
|-------|-------------|
| `ScriptPreCompileEvent` | Cancellable event fired before compilation. Addons can inspect or modify source code (`setSourceCode(...)`) or cancel compilation (`setCancelled(true)`). |
| `ScriptLoadEvent` | Fired when a script has successfully compiled, initialized, and registered events/commands. |
| `ScriptUnloadEvent` | Fired immediately before a script is disabled and unloaded. |
| `ScriptReloadEvent` | Fired when an existing script is replaced and reloaded. |

Example listener in your plugin:

```java
import dev.mukulx.javaskript.event.ScriptLoadEvent;
import dev.mukulx.javaskript.event.ScriptUnloadEvent;
import dev.mukulx.javaskript.event.ScriptPreCompileEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

public class JavaSkriptEventListener implements Listener {

    @EventHandler
    public void onPreCompile(ScriptPreCompileEvent event) {
        String scriptKey = event.getScriptKey();
        // Addons can preprocess source code before ECJ compiles it
        String code = event.getSourceCode();
        if (code.contains("// @custom-tag")) {
            event.setSourceCode(code.replace("// @custom-tag", "// processed"));
        }
    }

    @EventHandler
    public void onScriptLoad(ScriptLoadEvent event) {
        getLogger().info("Script loaded: " + event.getScriptKey());
    }

    @EventHandler
    public void onScriptUnload(ScriptUnloadEvent event) {
        getLogger().info("Script unloading: " + event.getScriptKey());
    }
}
```

### 5. Inter-Plugin Script Invocation (`call`)

External plugins can execute public methods on active scripts without needing class references at compile time:

```java
JavaSkriptAPI api = JavaSkript.getAPI();

// Call public method 'grantReward(Player, int)' in script 'rewards/DailyRewards.java'
try {
    Object result = api.call("rewards/DailyRewards", "grantReward", player, 500);
} catch (Exception e) {
    getLogger().warning("Failed to invoke script method: " + e.getMessage());
}
```

### 6. Typed Script Access with `ScriptHandle` (`api.script`)

For compile-time type safety and Folia/Paper scheduler-safe execution across ClassLoaders:

```java
JavaSkriptAPI api = JavaSkript.getAPI();

// Asynchronously dispatch on the global server scheduler without thread safety issues:
api.script("quests/DailyQuest.java", DailyQuest.class)
    .callGlobal(quest -> quest.refresh());

// Supply a computed value back to a CompletableFuture:
api.script("stats/SkillTree.java", SkillTree.class)
    .supplyGlobal(tree -> tree.getLevel(player))
    .thenAccept(level -> player.sendMessage("Level: " + level));
```

---

## VariableHelper & `Variables` (Shared State)

Thread-safe shared variable storage engine for JavaSkript scripts.

Because each script is isolated in its own ClassLoader, `Variables` provides a global, thread-safe memory store accessible by every script on the server. It also supports disk persistence so data can survive server restarts.

### Scoped Script-Local State (`ScriptVariables`)

When you want variables scoped strictly to the current script without risk of key collisions across scripts, use `ScriptVariables`:

```java
@Inject private ScriptVariables scriptVariables;
// Aliases: private ScriptVariables localvariables;

// Automatically namespaced behind the scenes as "scriptKey:key":
scriptVariables.set("cache_enabled", true);
boolean enabled = scriptVariables.get("cache_enabled", true);

// Disk persistence scoped to this script:
scriptVariables.setPersistent("times_loaded", 5);
int runs = (int) scriptVariables.getPersistent("times_loaded");

// Returns keys automatically un-prefixed:
Set<String> keys = scriptVariables.keys();
```

> **Best Practice:** Use `ScriptVariables` for script-internal state. Use `VariableHelper` / `Variables` when you intentionally want multiple scripts to share state.

### Auto-Injection & Static Facade for Global Variables
```java
// Option A: Injected helper
@Inject private VariableHelper variables;
// Aliases: private VariableHelper vars; / state; / shared;

// Option B: Static facade (usable anywhere, even in utility classes)
Variables.set("jackpot", 5000);
int jackpot = Variables.getInt("jackpot");
```

### 1. In-Memory Variables
Fast, sub-microsecond in-memory key-value cache:
```java
// Set any Java or Bukkit object
variables.set("event_active", true);
variables.set("spawn_point", player.getLocation());

// Get with type safety and fallback default values
boolean active = variables.getBoolean("event_active", false);
Location spawn = variables.get("spawn_point", Location.class);
String motd = variables.getString("server_motd", "Welcome!");
```

### 2. Atomic Counters & Math
Thread-safe atomic updates without locks:
```java
// Atomic increment & decrement
long joins = variables.increment("total_joins", 1);
double prizePool = variables.increment("lottery_pool", 25.50);
long remaining = variables.decrement("lives", 1);
```

### 3. Persistent Variables (Survives Server Restarts)
Saved atomically to `plugins/JavaSkript/script-data/variables.json`:
```java
// Saved to disk asynchronously, survives restarts
variables.setPersistent("global_jackpot", 150000);

// Read persisted value
int jackpot = variables.getPersistentInt("global_jackpot", 10000);

// Remove persisted key
variables.removePersistent("global_jackpot");
```

---

## HttpHelper & `Http` (Web Requests & Discord Webhooks)

Built-in non-blocking HTTP engine for JavaSkript scripts.

Eliminates the need for external OkHttp or Apache HttpClient dependencies. Allows sending REST API requests (GET, POST, PUT, DELETE), JSON payloads, and rich Discord webhooks with embeds in a few clean lines.

### Auto-Injection & Static Facade
```java
// Option A: Injected helper
private HttpHelper http;
// Aliases: private HttpHelper web; / httphelper;

// Option B: Static facade (usable anywhere)
Http.discord(webhookUrl).title("Alert").send();
```

### 1. Discord Webhooks with Rich Embeds
Send formatted Discord embed messages asynchronously:
```java
http.discord(webhookUrl)
    .username("Staff Bot")
    .avatarUrl("https://example.com/bot.png")
    .title("Player Report")
    .description("Player **" + target.getName() + "** was reported for cheating.")
    .color(0xFF5555) // Hex color or java.awt.Color
    .thumbnail("https://minotar.net/avatar/" + target.getName() + "/100.png")
    .field("Reporter", sender.getName(), true)
    .field("Reason", reason, true)
    .field("Location", target.getLocation().getBlockX() + ", " + target.getLocation().getBlockZ(), false)
    .timestamp()
    .footer("Server Security", null)
    .send();
```

Multiple embeds in one webhook:
```java
http.discord(webhookUrl)
    .content("@here Staff attention required")
    .embed(e -> e.title("Log 1").description("Action recorded"))
    .embed(e -> e.title("Log 2").description("Follow up"))
    .send();
```

### 2. REST API Requests (GET, POST, PUT, DELETE)
Execute async HTTP requests with fluent configuration:
```java
// GET request with callback
http.get("https://api.github.com/zen", (statusCode, body) -> {
    if (statusCode == 200) {
        player.sendMessage("Zen: " + body);
    }
});

// JSON GET with parsed JsonElement
http.getJson("https://api.example.com/player/" + uuid, json -> {
    String rank = json.getAsJsonObject().get("rank").getAsString();
    player.sendMessage("Rank: " + rank);
});

// POST JSON with custom headers and authorization
http.request("https://api.example.com/v1/punish")
    .POST()
    .bearerAuth("my-secret-token")
    .bodyJson(Map.of("target", target.getName(), "reason", "Kicked"))
    .timeout(Duration.ofSeconds(5))
    .onError(ex -> Bukkit.getLogger().warning("HTTP request failed: " + ex.getMessage()))
    .send((code, response) -> {
        Bukkit.getLogger().info("Response code: " + code);
    });
```

### 3. Server-Scheduler Safe Callbacks (`sendGlobal` & `getGlobal`)
Every callback runs on the server's global scheduler (Paper main thread / Folia global region): `send(...)`, `sendJson(...)`, `sendGlobal(...)`, `onError(...)` and webhook results.

When a request fails:
- The future from `sendAsync()`, `http.get/post/put/delete(...)` completes exceptionally instead of with `null`, so use `.exceptionally(...)` or `.whenComplete(...)` on it.
- `onError(...)` or the failure callback of `sendGlobal(...)` is called. A failed JSON parse in `sendJson(...)` also goes there.
- With neither, the failure is logged with only the host name, since URLs such as webhooks can contain tokens.

When the script unloads, callbacks of requests still in flight are dropped, so a late response never runs old code.

You can also use explicit global callbacks:
```java
// Safe GET callback directly on server thread
http.getGlobal("https://api.example.com/status", response -> {
    player.sendMessage("Server status: " + response.body());
});

// Full request with separate success and error global callbacks
http.request("https://api.example.com/players/stats")
    .GET()
    .sendGlobal(
        response -> player.sendMessage("Stats: " + response.body()),
        error -> Bukkit.getLogger().warning("Failed to fetch stats: " + error.getMessage())
    );
```

---

## TeamHelper & Teams (Native Team / Clan Engine)

A built-in team, clan and party system. Teams are kept in memory and saved to `data/teams.db` (SQLite) in the background.

### Features
- O(1) teammate checks (`areTeammates(p1, p2)`), cheap enough for every PvP hit.
- Roles: `LEADER`, `CAPTAIN`, `MEMBER`.
- Built-in friendly fire protection, team chat, a shared bank and a team home.
- Tab list names and PlaceholderAPI placeholders (`%javaskript_team%`, `%javaskript_team_prefix%`, `%javaskript_team_tag%`, ...) for TAB and scoreboard plugins.
- Every player-facing message is configurable in `messages.yml` under `teams:`.
- Bukkit events for every change, most of them cancellable.

### Configuration (`config.yml`)
```yaml
modules:
  teams:
    enabled: true
    register-command: true # /team, /clan, /party, /t
    defaults:
      max-size: 0 # 0 = unlimited
      friendly-fire: false
      open: false # true = join without invite
    bank:
      currency: "" # empty = main economy; or a currency a script registered, e.g. "gems"
    tab:
      enabled: true
      vanilla-scoreboard: auto # auto (only without TAB plugin) | always | never
      player-format: "{prefix}{player}{suffix}" # also {tag} {team} {role}
```

Everyone may use `/team`. To forbid it, take away the permission `javaskript.team`.

### Accessing Teams
```java
// Option A: injected into any script field of this type
private TeamHelper teams;

// Option B: static facade, usable anywhere
Teams.areTeammates(player1, player2);
```

### Roles

| Action | Member | Captain | Leader |
|---|---|---|---|
| Deposit into the bank | ✔ | ✔ | ✔ |
| Invite, set home, change settings, withdraw | | ✔ | ✔ |
| Kick | | lower roles only | lower roles only |
| Disband, transfer leadership | | | ✔ |

`TeamRole` exposes these checks (`canInvite()`, `canKick(target)`, `canWithdraw()`, ...). The `/team` command enforces them; the API methods do not, so scripts decide who may do what.

### Creating and Managing Teams
```java
Team team = Teams.create("dragons", "The Dragons", leaderPlayer);

Teams.addMember(team, targetPlayer, TeamRole.MEMBER);
Teams.kick(team, targetPlayer, kickerPlayer, "Inactivity");
Teams.setRole(team, member.getUniqueId(), TeamRole.CAPTAIN, actor.getUniqueId());
Teams.transferLeadership(team, newLeader.getUniqueId(), oldLeader.getUniqueId());
Teams.rename(team, "Sky Dragons", actor.getUniqueId());
Teams.disband(team);
```

Setting a member's role to `LEADER` with `setRole` transfers leadership; the old leader becomes a captain. The current leader's role can only change through a transfer, so a team never has two leaders or none.

### Changing a Team Directly
Change any field on the `Team` object, then call `save`. It writes the team to disk and refreshes its members' tab names:
```java
team.setTag("[DRG]");
team.setPrefix("<gold>[DRG] </gold>");
team.setColor(NamedTextColor.GOLD);
team.setMaxSize(10);
team.setOpen(true);
team.setFriendlyFire(false);
Teams.save(team);
```

### Custom Team Data (Metadata)
Attach your own data to a team. It is saved with the team as text, so after a restart every value comes back as a `String`:
```java
team.setMetadata("kills", 42);
Teams.save(team);

// After a restart
int kills = Integer.parseInt(String.valueOf(team.getMetadata("kills")));
```

### Team Chat
```java
Teams.sendTeamChat(player, "Meet at the base");
```
The format is `teams.chat-format` in `messages.yml`. It supports `<role>`, `<player>`, `<team>`, `<tag>` and `<message>`; player text cannot inject formatting.

### Team Bank
```java
Teams.deposit(team, player, 250.0);  // takes the money from the player
Teams.withdraw(team, player, 100.0); // pays the player out of the bank
```
- The bank uses the main economy, or the currency named in `modules.teams.bank.currency`. That can be a currency a script registers, so a team bank can hold gems, tokens or anything else (see [Custom Economies](#6-custom-economies-replace-the-main-economy)).
- If the configured currency is not registered, deposits and withdrawals are refused instead of creating money.
- With no economy at all, the bank keeps its own balance like a points pool.
- Amounts in messages are formatted by that currency (`Teams.getBankEconomy()`, `TeamHelper.formatBank(amount)`).
- `TeamBankTransactionEvent` can change the amount or cancel the transaction.

### Team Home
```java
Teams.setHome(team, player.getLocation());
Teams.teleportHome(team, player); // async teleport, works on Folia
```

### Bukkit Events
Listen to these from scripts or plugins (`dev.mukulx.javaskript.event.team`):
- `TeamCreateEvent` (cancellable)
- `TeamDisbandEvent` (cancellable)
- `TeamJoinEvent` (cancellable)
- `TeamLeaveEvent`
- `TeamKickEvent` (cancellable)
- `TeamRenameEvent` (cancellable, can change the new name)
- `TeamRoleChangeEvent` (cancellable, can change the new role). A leadership transfer fires one for each member.
- `TeamDamageTeammateEvent` (cancellable; cancel it to allow the hit despite friendly fire being off)
- `TeamChatEvent` (cancellable, can change message and recipients)
- `TeamBankTransactionEvent` (cancellable, can change the amount)

```java
@EventHandler
public void onRename(TeamRenameEvent event) {
    if (event.getNewName().length() > 16) {
        event.setCancelled(true);
    }
}
```

---

## MannequinHelper & Mannequins (Paper 1.21.11+ NPCs & Statues)

JavaSkript provides first-class support for native Minecraft **Mannequins** introduced in Paper 1.21.11+. Mannequins are native player-model entities capable of wearing equipment, displaying player skins, custom descriptions below the name tag, locking into poses, and handling interactive click events without requiring Citizens or armor stands.

### 1. Auto-Injection & Shorthand Facade

```java
// Automatic per-script injection (tracks and auto-despawns on script reload/unload)
@Inject private MannequinHelper mannequins;

// Shorthand static facade available anywhere
Mannequins.create(location)...
```

### 2. Creating & Spawning Mannequins

```java
// Create and customize with fluent builder:
CustomMannequin npc = mannequins.create(location)
    .name("<gold><bold>Merchant</bold></gold>")
    .description("<gray>Click to open marketplace</gray>")
    .skin("Steve")
    .helmet(Material.GOLDEN_HELMET)
    .chestplate(Material.DIAMOND_CHESTPLATE)
    .mainHandItem(Material.EMERALD)
    .standing()
    .immovable()
    .invulnerable()
    .onClick((player, mannequin) -> {
        player.sendMessage("Welcome to the market!");
        mannequin.swingMainHand();
    })
    .spawn();

// Quick 1-line spawner:
mannequins.spawn(location, "<yellow>Notch</yellow>", "Notch");
```

### 3. Skin & Profile Resolution

Mannequins can display any player's skin:
```java
// By player username (resolves dynamically)
mannequin.skin("Mukulx");

// By player UUID
mannequin.skin(playerUUID);

// From an online player's current profile
mannequin.skin(player);

// From custom base64 skin texture & signature
mannequin.skin(base64Texture, signature);

// Reset to default mannequin skin
mannequin.defaultSkin();
```

### 4. Poses & Handedness

Paper mannequins support locked poses:
```java
mannequin.standing();
mannequin.sneaking();   // Crouching pose
mannequin.swimming();   // Horizontal swimming pose
mannequin.sleeping();   // Lying down sleeping pose
mannequin.fallFlying(); // Elytra gliding pose

// Handedness:
mannequin.rightHanded(); // Default
mannequin.leftHanded();
```

### 5. Description Text (Paper 1.21.11+)

Mannequins feature a dedicated description field displayed right beneath the custom name:
```java
mannequin.description("<gray>Level 50 Boss Guard</gray>");
mannequin.description(Component.text("Interactive NPC", NamedTextColor.AQUA));
```

### 6. Equipment & Skin Layer Controls

```java
// Armor & Weapons:
mannequin.helmet(Material.NETHERITE_HELMET);
mannequin.chestplate(Material.NETHERITE_CHESTPLATE);
mannequin.leggings(Material.NETHERITE_LEGGINGS);
mannequin.boots(Material.NETHERITE_BOOTS);
mannequin.mainHandItem(Material.DIAMOND_SWORD);
mannequin.offHandItem(Material.SHIELD);

// Prevents survival players from stealing/swapping equipment
mannequin.lockEquipment(true); // Default true

// Skin layer visibility:
mannequin.cape(false);
mannequin.jacket(true);
mannequin.hat(true);
mannequin.sleeves(true);
mannequin.pants(true);
mannequin.allSkinParts();
mannequin.noSkinParts();
```

### 7. Interactive Callbacks

Attach click, attack, and interaction handlers directly in scripts:
```java
mannequin.onClick((player, target) -> {
    player.sendMessage("You right-clicked " + target.name());
    target.swingMainHand();
});

mannequin.onAttack((player, target) -> {
    player.sendMessage("Hey! Don't hit me!");
    target.swingOffHand();
});

mannequin.onInteract((player, target, hand) -> {
    // Hand-specific interaction (HAND or OFF_HAND)
});
```

### 8. Conversations

`talk` says one line after another when the NPC is clicked. Clicking again skips to the next line. `Conversation` adds answers the player clicks in chat:
```java
npc.talk("Hello!", "Nice weather today.");

npc.talk(
    Conversation.say("Hello!", "Do you need a quest?")
        .answer("Yes", (player, m) -> startQuest(player))
        .answer("What kind?", Conversation.say("Ten zombies. Come back when you are ready."))
        .answer("No"));
```
Every player has their own conversation. It ends when they walk more than 10 blocks away or do not answer for a minute.

### 9. Commands & Click Cooldown

```java
npc.command("shop open");                       // Run by the player who clicks
npc.consoleCommand("give {player} diamond 1");  // Run by the console
npc.clickCooldown(2);                           // Seconds between right-clicks, per player
```

### 10. Looking & Walking

```java
npc.lookAtPlayers(8);          // Face the nearest player within 8 blocks
npc.walkSpeed(2.5);            // Blocks per second
npc.walk(point1, point2);      // Patrol between points; stops while players are near or talking
npc.walkTo(point, m -> m.talk("Here we are!")); // Walk once, then run an action
npc.stopWalking();
```
Mannequins walk in straight lines and step up or down blocks, but do not find a way around walls. Add a point at every corner. A patrol only waits for nearby players if `lookAtPlayers` is on.

### 11. Text Above the Name

```java
npc.hologram("<gold>SHOP", "<gray>Open 24/7");
npc.getHologram().backgroundColor(Color.BLACK); // Further styling
npc.hologram();                                 // Remove it
```

### 12. Per-Player Visibility

```java
npc.visibleTo(player);   // Only visible to this player; call again to add more
npc.hideFrom(player);
npc.visibleToAll();
```
Players keep what they can see when they rejoin.

### 13. Querying & Lifecycle Management

NPCs come back when their chunk loads again. On Folia, create and change an NPC on the thread that owns its location, for example from an event at that place or with `Bukkit.getRegionScheduler()`; `remove()` works from anywhere.

All mannequins spawned by a script are tracked and automatically removed when the script unloads or reloads:
```java
// Query tracked mannequins:
Collection<CustomMannequin> all = mannequins.getAll();
List<CustomMannequin> nearby = mannequins.getNearby(player.getLocation(), 10.0);
List<CustomMannequin> tagged = mannequins.findByTag("quest_giver");

// Manual despawn:
mannequin.remove();
mannequins.removeAll();

// Wrap existing Bukkit entity:
CustomMannequin wrapped = mannequins.wrap(bukkitMannequin);
```

---

## AdvancementHelper & Advancements (Paper 1.21.11+ Toasts & Custom Advancements)

The Advancement subsystem gives scripts full control over PaperMC 1.21.11+ native Minecraft Advancements without writing datapacks or running `/minecraft:reload`. It includes instant custom toast notifications (the top-right popup), custom root tabs with backgrounds, multi-criteria requirements, completion reward callbacks, and automatic cleanup on script reload/unload.

### Auto-Injection & Static Facade
```java
// Option 1: Automatic field injection
@Inject private AdvancementHelper advancements;

// Option 2: 1-Line static facade anywhere
Advancements.toast(player, Material.NETHER_STAR, "<gold>Level 100!", Frame.CHALLENGE);
```

### 1. Instant Custom Toasts (Top-Right Popups)
Paper has no native `player.sendToast()` API. JavaSkript provides zero-boilerplate toast notifications that display custom icons, rich Adventure MiniMessage titles, and frames without creating permanent player advancements:
```java
// Simple toast (Task frame):
advancements.toast(player, Material.DIAMOND, "<green>Quest Step Complete!");

// Stylized frames (TASK, GOAL, CHALLENGE):
advancements.toast(player, Material.NETHER_STAR, "<gradient:#ffaa00:#ff5555><bold>Boss Slain!</bold></gradient>", Frame.CHALLENGE);

// Broadcast toast to all online players:
advancements.toastAll(Material.GOLDEN_APPLE, "<yellow>Server Event Started!", Frame.GOAL);
```

### 2. Custom Advancement Tabs & Root Backgrounds
Create custom root advancement tabs with vanilla background textures:
```java
advancements.createRoot("rpg_root", CustomAdvancement.Backgrounds.ADVENTURE)
    .title("<gold><bold>Server Achievements</bold></gold>")
    .description("<yellow>Track your epic journey</yellow>")
    .icon(Material.NETHERITE_SWORD)
    .task()
    .toast(false)
    .announce(false)
    .register();
```

### 3. Child Advancements & Tree Hierarchy
Link child advancements to custom or vanilla root trees:
```java
advancements.create("kill_dragon")
    .title("<dark_purple><bold>Dragon Slayer</bold></dark_purple>")
    .description("<gray>Slay the Ender Dragon</gray>")
    .icon(Material.DRAGON_HEAD)
    .challenge()
    .parent(advancements.createKey("rpg_root")) // or "minecraft:story/root"
    .register();
```

### 4. Multi-Criteria & Requirements Logic (AND / OR)
Define multi-step advancements requiring all or any criteria:
```java
// Requires both diamond AND netherite:
advancements.create("master_miner")
    .title("<aqua>Master Miner</aqua>")
    .description("<gray>Mine diamond and netherite</gray>")
    .icon(Material.DIAMOND_PICKAXE)
    .goal()
    .criteria("mine_diamond", "mine_netherite")
    .requireAll()
    .register();

// Requires finding either ruby OR sapphire:
advancements.create("gem_finder")
    .title("<light_purple>Gem Seeker</light_purple>")
    .icon(Material.EMERALD)
    .criteria("find_ruby", "find_sapphire")
    .requireAny()
    .register();
```

### 5. Completion Reward Callbacks
Trigger callbacks when a player completes an advancement:
```java
advancements.create("champion")
    .title("<gold>Server Champion</gold>")
    .icon(Material.BEACON)
    .challenge()
    .onComplete((player, adv) -> {
        player.sendMessage("§6[Quest] §aYou earned 1,000 Coins and the Champion tag!");
        economy.deposit(player, 1000);
    })
    .register();
```

### 6. Progression Management (Grant, Revoke, Percent)
Manage criteria and progress with 1-liners:
```java
// Grant full advancement:
advancements.grant(player, "kill_dragon");

// Grant individual criterion:
advancements.grant(player, "master_miner", "mine_diamond");

// Check completion & percentage:
boolean done = advancements.has(player, "master_miner");
double percent = advancements.getProgressPercent(player, advancements.createKey("master_miner"));

// Revoke:
advancements.revoke(player, "kill_dragon");
```

### 7. Automatic Script Lifecycle Cleanup
When a script unloads or reloads:
- All custom advancements created by the script are removed from the server registry (`removeAdvancement`).
- Online players have active criteria revoked to prevent phantom records.
- Client tabs are refreshed immediately via `updateResources()`.
- Zero memory leaks or dangling advancement entries.

---

## ResourcePackHelper & ResourcePacks (Custom Textures, Models & Sounds)

Scripts ship resource packs without any external hosting. JavaSkript builds each pack in memory, serves it from a small built-in HTTP server and sends it to every player who joins. Every script can have its own packs: players receive all of them in a single prompt, and each pack is downloaded only once until its content changes.

### Configuration (`config.yml`)
```yaml
modules:
  resource-packs:
    enabled: true
    port: 8163           # HTTP port packs are downloaded from; open it in your firewall
    bind-address: ""     # empty = all interfaces
    public-address: ""   # empty = the address players joined with
    merge: true          # one pack out of all; false = send each pack on its own
    conflicts: last      # packs of the same priority differ in a file: last (by name) | none
    required: false      # default for packs that do not say
    prompt: "<gray>This server uses a resource pack for its custom content.</gray>"
```

- The HTTP server only starts once a script registers a pack that needs hosting, so servers that never use packs open no port.
- Players download from the address they typed to join (e.g. `play.example.com:8163`). Behind a proxy such as Velocity, or when the HTTP port is forwarded differently, set `public-address` to a host (`play.example.com`, the port is added) or a full URL (`https://packs.example.com`, e.g. through a reverse proxy).
- `/js configreload` applies changes; online players get the packs again from the new address.
- The kick message for a required pack is `resource-packs.required-failed` in `messages.yml`.

### Accessing Resource Packs
```java
// In scripts: injected, and every pack is removed when the script unloads
private ResourcePackHelper resourcePacks;

// In plugins: removed when the plugin is disabled
ResourcePacks.builder(myPlugin, "main")...register();
ResourcePacks.unregister("MyPlugin:main");
```

Relative paths resolve against `plugins/JavaSkript/resourcepacks/`.

### 1. Existing Packs (Folder, Zip or URL)
```java
public void onEnable() {
    resourcePacks.fromFolder("main", "my-pack");          // resourcepacks/my-pack/assets/...
    resourcePacks.fromZip("ui", "ui-pack.zip");           // resourcepacks/ui-pack.zip
    resourcePacks.external("music", "https://cdn.example.com/music.zip",
        "4f1c...e2a9");                                    // hosted elsewhere, SHA-1 of the zip
    resourcePacks.external("lobby", "https://cdn.example.com/lobby.zip")
        .thenAccept(pack -> Bukkit.getLogger().info("Hashed " + pack.getHash())); // hashed for you
}
```

### 2. Custom Items (2D Textures)
Since Minecraft 1.21.4 any item can use any model through its `item_model` component, so custom items no longer need `CustomModelData`:
```java
ResourcePack pack = resourcePacks.create("weapons")
    .itemModel("ruby", Path.of("weapons/ruby.png"))                    // flat item
    .handheldItemModel("ruby_sword", Path.of("weapons/ruby_sword.png")) // held like a sword
    .register();

ItemStack sword = pack.applyModel(new ItemStack(Material.DIAMOND_SWORD), "ruby_sword");
// or: meta.setItemModel(pack.itemModel("ruby_sword"));
```
The builder writes the texture, the model and the item definition (`assets/<namespace>/items/<name>.json`) for you.

### 3. 3D Models (Blockbench)
Export a model from Blockbench as **Java Block/Item**, add the textures it uses, and make the model refer to them as `<namespace>:<path>`:
```java
ResourcePack pack = resourcePacks.create("props")
    .namespace("props")                                   // set before adding files
    .texture("item/hammer", Path.of("props/hammer.png"))  // props:item/hammer
    .itemModel3d("hammer", Path.of("props/hammer.json"))
    .register();

pack.applyModel(item, "hammer");
```

### 4. Textures, Sounds and Any Other File
```java
resourcePacks.create("extras")
    .texture("gui/badge", Path.of("extras/badge.png"))
    .sound("boom", Path.of("extras/boom.ogg"))            // sounds.json is generated
    .file("assets/minecraft/lang/en_us.json", "{\"item.minecraft.emerald\":\"Gem\"}")
    .file("assets/minecraft/textures/block/stone.png", Path.of("extras/stone.png"))
    .register();

pack.playSound(player, "boom", 1f, 1f);                   // or "<namespace>:boom"
```
Sources can be combined: start from `.folder(...)` or `.zip(...)` and add or replace files on top. A `pack.mcmeta` is generated unless the pack has one.

### 5. Pictures in Text, Replaced and Animated Textures
```java
ResourcePack ui = resourcePacks.create("ui")
    .glyph("coin", Path.of("ui/coin.png"), 8)               // 8 text pixels high
    .replaceTexture("item/diamond", Path.of("ui/gem.png"))  // a texture of the game
    .animatedItemModel("fire", Path.of("ui/fire.png"), 2)   // square frames below each other, 2 ticks each
    .register();

send(player, "<glyph:coin> 250 coins");                     // or ui.glyph("coin")
```
`<glyph:name>` works in all text JavaSkript parses. If two packs have a glyph with that name, use `<glyph:namespace:name>`.

### 6. Text Effects (Core Shaders)
```java
resourcePacks.create("effects")
    .textEffects()                                          // rainbow, wave, shake, pulse, shimmer
    .textEffect("fire", "color.rgb = vec3(1.0, 0.5 + 0.4 * sin(position.x - time * 8.0), 0.1);")
    .textEffect("jump", "", "offset.y -= abs(sin(time * 4.0 + letter)) * 3.0;")
    .register();

send(player, "<fx:rainbow>Hello</fx> <fx:wave:red>there</fx>");
```
An effect is a few GLSL statements: the first part changes `vec4 color`, the second `vec2 offset` (in text pixels). Both can read `vec2 position`, `float time` (seconds), `hsv(vec3)` and `random(float)`; the second also `float letter`.

- Effects of all scripts are put into one shader, so they work next to each other.
- The color after the name is rounded to one of 64 (each channel 0, 85, 170 or 255); all chat colors are exact. A color tag inside of `<fx>` turns the effect off for that part.
- Effects are made for 1.21.11, 26.3 and 26.4.1. On other versions, or without the pack, the text has its plain color. Mods that replace the game's renderer may ignore them, so use them only as decoration.
- JavaSkript catches missing brackets and semicolons, but only the game can compile GLSL. **A shader with an error can make the client drop the server's packs, so try every own effect in the game first.**

### 7. Own Shaders
```java
resourcePacks.create("shaders")
    .shader("core/entity.fsh", Path.of("shaders/entity_1.21.11.fsh"), 75, 75)  // only 1.21.11
    .shader("core/entity.fsh", Path.of("shaders/entity_26.4.fsh"), 104, 104)   // only 26.4.1
    .register();
```
Paths are below `assets/minecraft/shaders`. The numbers are the pack formats the file is for: 75 is 1.21.11, 97 is 26.3 and 104 is 26.4.1. Start from the game's own file of that version. Own text shaders (`core/text`, `core/rendertype_text`) cannot be combined with text effects; that shows up as the conflict `text-shaders`.

### 8. Builder Options

| Method | Purpose |
|---|---|
| `description(text)` | Text in the client's pack list |
| `namespace(ns)` | Namespace for textures, models and sounds; defaults to the script name. Call it first |
| `priority(n)` | Higher priority packs win when two packs change the same file |
| `separate()` | Send the pack on its own instead of merging it; good for a big pack that rarely changes |
| `required(bool)` | Players must accept it or are disconnected; defaults to `required` in config.yml |
| `packFormat(min, max)` | Pack format range; defaults to 75 (1.21.11). Raise `max` for newer clients |
| `onLoaded(player -> ...)` | Runs when a player has applied the pack |
| `onFailed((player, status) -> ...)` | Runs when a player declines it or it fails to download |

`register()` validates everything and throws `IllegalArgumentException` with a clear message for a bad name, a path outside the pack, a file that is not a PNG or OGG, invalid JSON, or a pack over the client's 250 MiB limit.

### 9. Player State
```java
resourcePacks.isLoaded(player, pack);   // true once applied
resourcePacks.getStatus(player, pack);  // last PlayerResourcePackStatusEvent.Status
resourcePacks.resend(player);           // send every pack again, e.g. after declining
```
### 10. Several Scripts, One Pack
JavaSkript merges the packs of all scripts, plugins and addons into one. Players download it again when any of them changes; mark big packs with `.separate()` to keep them out of it. Packs from a URL are always sent on their own.

- Language files, `sounds.json`, fonts and atlases are combined. Identical files are fine.
- When packs differ in any other file, your choice wins, then the higher priority. With the same priority the last pack by name is used and the console warns about it, or none with `conflicts: none`.

| Command | Purpose |
|---|---|
| `/js pack` | List the packs |
| `/js pack conflicts` | Files that packs disagree on, and which pack is used. Click a pack to pick it |
| `/js pack use <file> <pack>` | Always use this pack's file. Saved in `pack-choices.yml` |
| `/js pack reset <file>` | Forget the choice |

`ResourcePacks.getConflicts()` gives plugins the same list. With `merge: false` every pack is sent on its own, and the one on top hides the files of the others without a warning.

- Pack ids are `<owner>:<name>`, e.g. `Weapons.java:main`, so two scripts may both name a pack `main`.
- The merged pack is required if one of its packs is.
- `onLoaded` and `onFailed` run for a pack when it is new to the player or changed, not when another script's pack changes.
- When a script reloads and registers its packs again unchanged within two seconds, nobody downloads anything. When it unloads for good, its files are taken out of the pack.

## Best Practices

1. **Always check for null** - Especially in event handlers
2. **Use auto-injection** - Declare fields and let JavaSkript inject them
3. **Clean up resources** - APIs auto-cleanup on script unload
4. **Use async for heavy tasks** - Keep the main thread responsive
5. **Test your scripts** - Use `/js reload` to test changes
6. **Check examples** - Look at example scripts in `plugins/JavaSkript/scripts/`

---

## Getting Help

- Check example scripts in `plugins/JavaSkript/scripts/`
- Read `EXAMPLES.md` for more examples
- Check `TUTORIAL.md` for step-by-step guides
- Report issues on GitHub

---

**Last Updated:** 2026-10-17
