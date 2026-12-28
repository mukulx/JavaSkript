<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/logo-for-dark.png">
    <img src="assets/logo-for-light.png" alt="JavaSkript" width="520">
  </picture>
</p>

<p align="center">
  Write Minecraft server features as single <code>.java</code> files. Save, and they are live.
</p>

<p align="center">
  <a href="https://modrinth.com/plugin/javaskript">Modrinth</a> ·
  <a href="https://github.com/mukulx/JavaSkript/releases">Releases</a> ·
  <a href="docs/QUICKSTART.md">Quick start</a> ·
  <a href="docs/README.md">Documentation</a>
</p>

JavaSkript is a plugin for Paper and Folia. It compiles your scripts in memory to normal JVM bytecode, so you get plain Java without a plugin project, a build step or a server restart.

```java
@FoliaSupport
public class Welcome extends Script {

    public void onEnable() {
        on(PlayerJoinEvent.class, e -> send(e.getPlayer(), "<gold>Welcome!"));
        command("hello", player -> send(player, "<aqua>Hi " + player.getName()));
    }
}
```

Common imports are added for you, and mistakes show up in chat with their line number.

## Install

1. Download the jar from [Modrinth](https://modrinth.com/plugin/javaskript) or the [releases page](https://github.com/mukulx/JavaSkript/releases) and put it in `plugins/`.
2. Restart the server.
3. Save the script above as `plugins/JavaSkript/scripts/Welcome.java`.

You need Paper or Folia and Java 21 or newer (Minecraft 26.x needs Java 25). Spigot and CraftBukkit do not work. Tested on Paper 1.21.11, 26.3 and 26.4.1, and on Folia 1.21.11 and 26.3.

## What you can use

- **Interface:** menus, forms, sidebars, titles, boss bars, action bars and chat prompts
- **World:** NPCs, holograms, sounds, custom items, recipes and advancements
- **Data:** player data, configs, databases, shared variables and HTTP requests
- **Server:** commands, events, schedulers, teams, economy and resource packs
- **Libraries:** any Maven dependency, loaded from inside a script

Other plugins can add their own features through `JavaSkript.getAPI()`.

## Documentation

- **Start:** [Quick start](docs/QUICKSTART.md) · [Tutorial](docs/TUTORIAL.md) · [Examples](docs/EXAMPLES.md)
- **Reference:** [API](docs/API.md) · [Commands](docs/COMMAND_REGISTRATION.md) · [Dependencies](docs/DEPENDENCIES.md) · [Multiple classes](docs/MULTIPLE_CLASSES.md)
- **Running it:** [Lifecycle](docs/LIFECYCLE.md) · [Folia](docs/FOLIA.md) · [Performance](docs/PERFORMANCE.md) · [Troubleshooting](docs/TROUBLESHOOTING.md) · [Changelog](docs/CHANGELOG.md)

## Use it as a dependency

```kotlin
repositories {
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("com.github.mukulx:JavaSkript:2.2.0")
}
```

## Build

```bash
./gradlew build
```

The jar is written to `build/libs/`.

## Contributing

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first, and include the output of `/js info` when you report a bug.

## License

[GNU General Public License v3.0](LICENSE)
