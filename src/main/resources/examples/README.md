# JavaSkript Example Scripts

This folder contains example scripts demonstrating various JavaSkript features.

## Quick Start

Copy any example to `plugins/JavaSkript/scripts/` on your server to use it.

## Available Examples

### Basic Examples

- **WelcomeScript.java** - Simple welcome message on player join
- **HealCommand.java** - A command in one line
- **FlyCommand.java** - Flight for yourself or others, with a permission and Tab completion

### API Examples

- **ConfigExample.java** - Config files with comments, defaults and versions
- **DatabaseExample.java** - SQLite in the background, with player tracking
- **SchedulerExample.java** - Repeating, delayed and background tasks
- **ShopExample.java** - Start here: a shop, a sidebar and saved player data in one short script without imports
- **FormExample.java** - Dialogs with icons, inputs, pages and input checks in one short script
- **BeforeJoinExample.java** - Dialogs before a player joins: rules, a form and what they answered
- **ItemAbilitiesExample.java** - Items players can eat, block with, wear or fly with, in one line each
- **GUIExample.java** - Menus with pages, a back button and clickable items
- **DialogExample.java** - Native Minecraft dialogs (alerts, confirmations, multi-action menus, forms)
- **PDCExample.java** - PersistentDataContainer (PDC / NBT) on items and entities
- **ParticleExample.java** - Every particle, shapes and running effects, in one line each
- **HologramExample.java** - Modern Display Entity holograms (floating text, 3D items, blocks)
- **MovingHologramExample.java** - Holograms that spin, float, slide and grow, and run code when clicked
- **MannequinExample.java** - Paper 1.21.11+ Mannequins (interactive NPCs, player skins, poses, equipment)
- **ResourcePackExample.java** - A resource pack with a custom item, a picture in text and text effects
- **AdvancementExample.java** - Paper 1.21.11+ Advancements (instant toasts, custom tabs & backgrounds, quest criteria, completion callbacks)
- **PlaceholderExample.java** - Custom PlaceholderAPI placeholders
- **PermissionExample.java** - Dynamic permission registration

### Advanced Examples

- **MultiClassExample.java** - Multiple classes in one file
- **ExtraInventory.java** - Complete inventory storage system with HikariCP + SQLite
- **TeamExample.java** - Full Team / Clan / Party system with friendly fire, chat, bank, and waypoints

### Compatibility Examples

- **FoliaCompatibleExample.java** - Script marked with @FoliaSupport
- **PaperOnlyExample.java** - Script marked with @PaperOnly

## How to Use

1. Choose an example script
2. Copy it to `plugins/JavaSkript/scripts/` on your server
3. The script loads automatically (or use `/js reload`)
4. Test the functionality in-game

## Learning Path

**Beginners:**
1. Start with `WelcomeScript.java` - Simple event listener
2. Try `HealCommand.java` - Basic command
3. Explore `FlyCommand.java` - Command with permissions

**Intermediate:**
4. Learn `ConfigExample.java` - Config management
5. Try `DatabaseExample.java` - Data persistence
6. Explore `SchedulerExample.java` - Task scheduling
7. Study `GUIExample.java` - Menus with several pages

**Advanced:**
8. Analyze `MultiClassExample.java` - Multiple classes in one file
9. Study `ExtraInventory.java` - Production-ready inventory system with HikariCP

## Features Demonstrated

| Feature | Examples |
|---------|----------|
| Event Listeners | WelcomeScript, DatabaseExample, FoliaCompatibleExample, ExtraInventory |
| Commands | HealCommand, FlyCommand, ConfigExample, GUIExample, ExtraInventory |
| Tab Completion | FlyCommand, GUIExample, all command examples |
| Permissions | FlyCommand, PermissionExample, ExtraInventory |
| Config Files | ConfigExample |
| Database (SQLite) | DatabaseExample, ExtraInventory |
| Database (HikariCP) | ExtraInventory |
| Scheduler | SchedulerExample |
| Menus | GUIExample, ShopExample |
| Paper Dialogs | FormExample, DialogExample |
| Dialogs before joining | BeforeJoinExample |
| PersistentData (PDC) | PDCExample |
| Particles | ParticleExample |
| Modern Holograms | HologramExample, MovingHologramExample |
| PlaceholderAPI | PlaceholderExample |
| Multiple Classes | MultiClassExample |
| Maven Dependencies | ExtraInventory (HikariCP) |
| Dupe Prevention | ExtraInventory |
| Folia Support | Examples marked with @FoliaSupport |
| Team / Clan Engine | TeamExample |

## Notes

- All examples extend `Script`: short, and usually without imports
- Examples marked with `@FoliaSupport` are written for Folia too; AdvancementExample, NBSPlayer, TeamExample and PaperOnlyExample are for Paper
- Commands are registered automatically (no plugin.yml needed)
- APIs are auto-injected into scripts

## Documentation

For detailed documentation, see:
- [Quick Start Guide](../../docs/QUICKSTART.md) - Get started in 5 minutes
- [Tutorial](../../docs/TUTORIAL.md) - Step-by-step guide
- [API Documentation](../../docs/API.md) - Complete API reference
- [Examples Guide](../../docs/EXAMPLES.md) - More examples and patterns
- [Dependencies Guide](../../docs/DEPENDENCIES.md) - Using Maven libraries

## Support

- Check console for errors
- Use `/js info <script>` to see script status
- Use `/js reload <script>` to reload a specific script
- Read [Troubleshooting Guide](../../docs/TROUBLESHOOTING.md)

---

**Happy scripting!**
