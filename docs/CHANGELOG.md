# Changelog

All notable changes to JavaSkript are documented in GitHub Releases.

## [Unreleased]

### Added
- **Moving holograms:** `spin`, `bob`, `slide`, `turn` and `grow` move holograms smoothly, and `then` runs something afterwards. Only a few updates a second are sent, and none while nobody is near
- **Clickable holograms:** `onClick`, `onLeftClick` and `onRightClick`, with a click area that fits the hologram and follows it
- `Hologram.blockFixed(material, size)`: a block that keeps its direction, 1 is as large as a real one
- **Item abilities:** `ItemBuilder` makes items that players can eat, drink, block with, wear, fly with or mine with, that save from death, have a cooldown, stack higher and more, in one method each and the same on every version. `data(name, value)` sets every other data component of the game
- **Particles:** `particle(player, "dust red size:2 circle:2")` shows every particle of 1.21.11 to 26.4.1 with all its options, as shapes and as effects that run, follow players and can be changed or removed at any time
- **Dialogs before joining:** `dialogs.beforeJoin(visitor -> ...)` shows every kind of dialog and input to players who are still connecting. Scripts let them in, disconnect them or show the next screen, and read the answers after they joined
- **Text from players:** `send(player, "{home} is set", "home", typed)` and `safe(typed)` show what a player typed exactly as it is, in every kind of text. Typed colors, tags and buttons do nothing
- Paper's newer classes need no `import` either: item components, registries, dialogs, mob goals, `ParticleBuilder`, `BukkitRunnable`, scoreboards and about 500 more
- `ScriptScheduler`: tasks at a location or entity that repeat, for Folia
- **Resource packs are merged into one**, so scripts no longer hide each other's files. `/js pack conflicts` shows where packs disagree and `/js pack use` picks one. `.separate()` or `merge: false` sends packs on their own as before
- **Text effects:** `<fx:rainbow>`, `wave`, `shake`, `pulse`, `shimmer` and your own in a line of GLSL, for 1.21.11, 26.3 and 26.4.1
- **Resource pack builder:** `<glyph:name>` pictures in text, replaced and animated textures, shaders per game version
- **Addons:** `AddonContext` removes everything an addon added; addons can depend on each other and ask for a JavaSkript version

### Performance
- `/js reload`, `/js load` and `/js restart` for all scripts are spread over several ticks instead of freezing the server
- Changed scripts compile about 3x faster when there are many of them
- Event handlers cost about half as much; busy ones are timed once in 64 calls unless `/js profile start` is running
- `config.set` no longer waits for the disk; `config.save()` still does
- Script databases use write-ahead logging, which makes writes much faster. Copy the `-wal` file too when backing up a running server
- Repeated MiniMessage texts are parsed once, those with `&` color codes as well
- Scheduling a task no longer searches all tasks of the server. With 10,000 waiting tasks it is about 80x faster
- `config.set` with a list or map is written in the background as well
- `PDCHelper` reads and writes item data without copying the item
- Repeated database queries are about a third faster
- Unsubscribing from an event no longer looks through every event of the server
- Team placeholders and tab completions no longer read the files of offline players each time

### Fixed
- Holograms made with `Holograms.text`, `item`, `block` or `create` stayed behind when their script was unloaded, and were there twice after a reload
- **Folia:** moving a hologram again while it was still on its way to another region failed with an error, or left a second one behind
- `holo.remove()` no longer keeps the removed hologram in memory until the script unloads
- Items that can do something, such as tools for adventure mode, disconnected the player in a dialog before joining
- **Folia:** cancelling a task did nothing, so repeating tasks went on, even after their script was unloaded
- Scripts can use every library of the server's API, such as `Vector3f`, `PlainTextComponentSerializer` and Brigadier
- `database.tableExists` took a table with a similar name for the same one
- `bossBars.isShowing` is false for a player who rejoined and no longer sees the bar
- Action bars and boss bars no longer remember players who left
- A resource pack registered while players are online no longer ends up above packs with a higher priority, and optional packs no longer always cover required ones
- Injectors of an addon are removed with it, addons are removed when their plugin is disabled, and errors in injectors are logged
- An addon that fails to start is no longer listed, and two addons can no longer replace each other by using the same name
- Unloading a script without advancements no longer resends all resources to every player
- `onExpire` of an event subscription no longer runs when the script is reloaded or unloaded
- `ExtraInventory` example: items could be lost when the script was reloaded or the database failed. **Replace your copy if you use it**
- `SoundExample` no longer freezes the server and `/ruby` of `ResourcePackExample` works
- `PermissionExample`, `PlaceholderExample` and `SchedulerExample` do their setup when they are loaded later, not only at server start

- Dialog buttons nobody pressed kept an unloaded script in memory for up to 12 hours, and pressing one still ran its old code. They do nothing now
- `/team` only worked for operators, because its permission `javaskript.team` was never declared. Everyone may use it now; take the permission away to forbid it
- `/team create` said twice that the team was created
- `/team join` of a full team showed `{max}` instead of the limit, an expired invite showed `{team}`, and invites show the team's name instead of its id
- Players could put colors into the messages of a `messages.yml` with `&` codes, and into the tab list with a team name if `player-format` contains `{team}`
- **Folia:** `broadcast` of `Script`, `chat` and `Players` only reached operators and the console, because Folia forgets the permission for it
- `/team info` showed raw tags for a team with a name such as `R&B`
- A value in a message that contains the placeholder of another value is no longer filled in as well
- A script no longer fails to load because Maven Central is busy for a moment while a library downloads

### Changed
- `Vector` without an import is Bukkit's `Vector` instead of `java.util.Vector`, so `player.setVelocity(new Vector(0, 1, 0))` works. `Vector<String>` still is the list
- Libraries of scripts come from the mirror of Maven Central that Paper recommends. Maven Central itself is only asked for what the mirror does not have
- `PlayerResourcePackStatusEvent#getID()` is the id of the merged pack; use `resourcePacks.isLoaded(player, pack)` to ask about one pack
- All bundled examples extend `Script` and are about a third of their old size. Some of their commands changed; example files already on a server stay as they are

## [2.2.0] - 2026-12-26

### Added
- **Script base class:** extend `Script` for one-line commands, events, tasks and messages
- **Auto imports:** common classes no longer need an `import`
- **Menu API:** `Menu` with pages, live items and back buttons
- **Form API:** `Form` dialogs with icons, inputs, pages and input checks
- **PlayerData API:** `PlayerData.of(player).add("kills", 1)`, saved automatically, with rankings
- **Sidebar API:** per-player sidebars with `SidebarHelper`, on Folia too
- **Icons in text:** `<icon:diamond>` and `<icon:head:Name>`, no resource pack needed
- **NPCs:** conversations, walking, patrols, click commands and per-player visibility
- **Holograms:** `Hologram.onSpawn` to configure display entities
- **Script errors in chat** for players with `javaskript.admin`

### Fixed
- Pressing Esc no longer submits a dialog
- NPCs come back and stay clickable after their chunk unloads
- Scripts with advancements can be reloaded
- Holograms and NPCs are removed properly on Folia

## [2.1.1] - 2026-12-25

### Performance
- Compiled scripts are cached on disk, so a restart no longer compiles scripts that have not changed.
- Scripts that do need compiling are compiled several at a time when loading a folder or all scripts.
- Profiling a busy event or task no longer allocates or looks anything up per call.
- Persistent variables are written once per burst of changes instead of once per change.

### Bug Fixes
- Enabling or disabling scripts and folders never overwrites a file with the same name.
- `disable`, `unload`, `load` and `info` accept the short name of a script in a subfolder, and disabling by short name also unloads it.
- A script that fails with an error such as a missing class no longer stops the other scripts from loading, and a failed reload always brings the previous version back.
- A script whose first class contains a public nested class compiles.
- Moving or deleting a folder unloads its scripts; deleting a disabled copy no longer unloads the active script.
- Maven dependencies of dependencies are resolved at every level, with parent POMs, BOMs and exclusions, and stay available offline.
- Unloading a script always releases its resources and no longer hangs on a busy `ExecutorService`.
- Whole numbers in persistent variables keep their type after a restart, and one value that cannot be saved no longer blocks the others.
- A config with invalid YAML is backed up before it can be overwritten.
- Async database statements run in the order they were issued and finish before the script unloads.
- Holograms come back after their chunk was unloaded.
- Searching for nearby holograms or mannequins no longer fails when one of them is in an unloaded world.
- Chat prompts no longer cancel a newer prompt when they time out, and answering a confirmation retires both buttons.
- One-time and limited event listeners cannot run more often than allowed.
- A cancelled team create or join event no longer removes the player from their current team.
- Values containing `&` no longer break MiniMessage formatting in `messages.yml`.
- Action bars and boss bars accept a delay of 0 on Folia.
- Commands and names work on servers with a Turkish locale.
- The update check compares version numbers and stays quiet without internet access.

## [2.1.0] - 2026-10-19

### Features
- **Resource Pack API:** Scripts register resource packs from folders, zips, URLs or code (`ResourcePackHelper`, `ResourcePacks`). JavaSkript hosts them on a built-in HTTP server (`modules.resource-packs`) and sends every pack to joining players. Includes 2D and 3D custom item models (1.21.4+ `item_model`), textures, sounds, priorities, required packs and load callbacks. Unchanged packs are not downloaded again after a reload.
- **Custom Economies:** `Economy.setProvider` lets a script provide the main economy for `Economy`, team banks and Vault. Script-registered providers and currencies are released when the script unloads.
- **Teams:** `rename` and `transferLeadership` on `TeamHelper`, `save` refreshes tab names, team metadata is persisted, and team banks can use a registered currency (`modules.teams.bank.currency`).

### Bug Fixes
- Economy no longer overwrites a balance with the starting balance when the database is briefly unavailable, and failed saves are reported instead of succeeding.
- Team messages now use the `teams.*` keys from `messages.yml`; none of them could be changed before.
- Queued team saves are written on shutdown instead of being dropped after a 3 second stall.
- A corrupt `variables.json` is kept as a backup instead of being overwritten.
- A reload whose `onEnable` fails restores the previous version of the script.
- Holograms and mannequins teleport and update safely on Folia.
- HTTP failures fail the returned future and are logged; callbacks no longer run after their script unloads.
- Open menus of an unloading script are closed so their handlers never run old code.
- Command names only lose a trailing `Command`/`Cmd`, and command errors no longer show exception details to players.

## [2.0.1] - 2026-09-03

### Bug Fixes & Improvements
- **Asynchronous Lifecycle Events:** Made `ScriptEvent` async state dynamic to prevent Bukkit `IllegalStateException` when triggered from background file watcher threads.
- **Config Overload Ambiguity:** Added `setFileHeader` and `addFileDefault` in `ScriptConfig` to eliminate compiler ambiguity with vararg overloads.
- **Command Builder & Context:** Added fluent `.playerOnly()` and `.consoleOnly()` methods to `CommandBuilder` / `SubcommandBuilder`, and added `.args()` and `.arg(int index)` helpers to `CommandContext`.
- **Compiler Classpath Enhancements:** Added Google Gson and Guava directly to `ScriptCompiler` base classpath and added `Players.online()` alias.

## [2.0.0] - 2026-08-31

### Features
- **Addon Architecture & Public API:** Added `JavaSkript` static entry point, `AddonRegistry`, custom `FieldInjector` support, and Bukkit lifecycle events (`ScriptLoadEvent`, `ScriptUnloadEvent`, `ScriptReloadEvent`, `ScriptPreCompileEvent`).
- **Inter-Script Shared State & Events:** Thread-safe global `Variables` cache with atomic math and persistent disk storage; custom `ScriptEventBus` for inter-script pub/sub events.
- **Built-in Async HTTP & Discord Webhooks:** Built-in `HttpHelper` with zero external dependencies, supporting async REST requests and Discord embed webhooks.
- **Clean Script Diagnostics:** Smart stack trace formatter pinpointing the exact script file and line number while filtering internal reflection noise, with a config toggle (`errors.clean-stack-traces`).
- **Display Holograms:** Added `HologramHelper` using modern 1.21 `TextDisplay`, `ItemDisplay`, and `BlockDisplay` entities.
- **Commands & Menus:** Fluent command builder with subcommands and typed arguments; component-based inventory GUI builder.
- **Performance Profiler & Benchmarks:** Real-time nanosecond CPU execution tracking (`/js profile`) and synthetic throughput benchmarks (`/js benchmark`).
- **PDC & ItemBuilder:** Fluent persistent data container helpers and Adventure-native item construction.

## [1.1.0]

- Initial release with in-memory ECJ compilation, dynamic Maven dependencies, SQLite database helper, and Folia scheduler support.
