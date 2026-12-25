# Changelog

All notable changes to JavaSkript are documented in GitHub Releases.

## [Unreleased]

### Features
- **Shorter scripts:** Common classes no longer need an `import`, and extending `Script` turns commands, events, tasks, messages and questions into one line each.
- **Menus:** `Menu` finds its own size, adds pages to long lists, updates live items and has a back button.
- **Icons in text:** `<icon:diamond>` shows an item, block, mob, potion effect or symbol, and `<icon:head:Name>` a player's face, in chat, dialogs, menus, sidebars and holograms. No resource pack needed.
- **Dialog forms:** `Form` builds a dialog with icons, items, inputs and buttons in a few lines, with pages, back buttons and input checks that keep what the player typed.
- **Player data:** `PlayerData.of(player).add("kills", 1)` is saved automatically and shared by all scripts, with rankings (`top`).
- **Sidebar:** Text on the right side of the screen for each player (`SidebarHelper`), on Folia too.
- **Errors in chat:** Players with `javaskript.admin` see script errors with file and line (`scripts.error-alerts`).
- **NPC behavior:** Mannequins can hold conversations with clickable answers (`talk`), look at nearby players (`lookAtPlayers`), patrol or walk to a point (`walk`, `walkTo`), show text above their name (`hologram`), run commands on click (`command`, `consoleCommand`), limit clicks (`clickCooldown`) and be shown to certain players only (`visibleTo`, `hideFrom`).
- `Hologram.onSpawn` configures the display entities of a hologram each time they spawn.

### Performance
- Scripts are compiled in the background while the server starts. On Folia, compiling no longer stalls the global region.
- `/js load`, `reload` and `restart` compile in the background before they stop the running scripts, for folders and `all` too.

### Bug Fixes
- Pressing Esc in a dialog with inputs no longer submits it (`dialog.input` and `notice` with inputs).
- Dialog buttons run on the player's thread on Folia, and an error in one shows the script line.
- Dialog text accepts `&` colors like all other text.
- Mannequins come back and stay clickable after their chunk was unloaded, and one removed while its chunk is unloaded no longer returns.
- `lookAt` aims from eye to eye instead of tilting the head too far up.
- `pdc` values set before `spawn()` are kept.
- Click handlers work on mannequins from `wrap`, and an error in a handler shows the script line.
- Mannequins and holograms are removed on Folia when their script unloads.
- Scripts that register advancements can be reloaded; the old advancement stayed in memory and blocked its key.
- Holograms no longer disappear or stay behind on Folia when they are removed or restored during a teleport.
- No more warning about the Adventure Examination API on Minecraft 26.x.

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
