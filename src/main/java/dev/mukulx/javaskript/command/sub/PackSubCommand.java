package dev.mukulx.javaskript.command.sub;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.api.resourcepack.PackConflict;
import dev.mukulx.javaskript.api.resourcepack.ResourcePack;
import dev.mukulx.javaskript.api.resourcepack.ResourcePackManager;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

/** {@code /js pack}: shows the resource packs and lets the owner settle their conflicts. */
public class PackSubCommand extends SubCommand {

  private static final int SHOWN_CONFLICTS = 20;

  public PackSubCommand(JavaSkriptPlugin plugin) {
    super(plugin);
  }

  @Override
  public void execute(CommandSender sender, String[] args) {
    ResourcePackManager packs = plugin.getResourcePackManager();
    if (!packs.isEnabled()) {
      say(sender, "Resource packs are disabled in config.yml", NamedTextColor.RED);
      return;
    }
    switch (args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list") {
      case "list" -> list(sender, packs);
      case "conflicts" -> conflicts(sender, packs);
      case "use" -> use(sender, packs, args);
      case "reset" -> reset(sender, packs, args);
      default ->
          say(
              sender,
              "Usage: /js pack [list | conflicts | use <file> <pack> | reset <file>]",
              NamedTextColor.RED);
    }
  }

  private void list(CommandSender sender, ResourcePackManager packs) {
    List<ResourcePack> all = packs.getAll();
    say(sender, "Resource packs (" + all.size() + "), lowest priority first", NamedTextColor.GOLD);
    for (ResourcePack pack : all) {
      String size = pack.isExternal() ? "external" : (pack.getSize() + 1023) / 1024 + " KiB";
      say(
          sender,
          "  * " + pack.getId() + " - priority " + pack.getPriority() + ", " + size,
          NamedTextColor.GREEN);
    }
    int conflicts = packs.getConflicts().size();
    if (conflicts > 0) {
      say(sender, "  " + conflicts + " conflicts: /js pack conflicts", NamedTextColor.YELLOW);
    }
  }

  private void conflicts(CommandSender sender, ResourcePackManager packs) {
    List<PackConflict> conflicts =
        packs.getConflicts().stream()
            .sorted((a, b) -> Boolean.compare(b.isUndecided(), a.isUndecided()))
            .toList();
    if (conflicts.isEmpty()) {
      say(sender, "No resource packs are in conflict", NamedTextColor.GREEN);
      return;
    }
    say(sender, "Resource pack conflicts (" + conflicts.size() + ")", NamedTextColor.GOLD);
    for (PackConflict conflict :
        conflicts.subList(0, Math.min(SHOWN_CONFLICTS, conflicts.size()))) {
      say(
          sender,
          "  " + conflict.file(),
          conflict.isUndecided() ? NamedTextColor.YELLOW : NamedTextColor.GRAY);
      Component line = Component.text("    ");
      for (String pack : conflict.packs()) {
        boolean wins = pack.equals(conflict.winner());
        line =
            line.append(
                Component.text((wins ? "[" + pack + "]" : pack) + "  ")
                    .color(wins ? NamedTextColor.GREEN : NamedTextColor.WHITE)
                    .hoverEvent(Component.text("Use the one of " + pack))
                    .clickEvent(
                        ClickEvent.suggestCommand("/js pack use " + conflict.file() + " " + pack)));
      }
      String reason =
          switch (conflict.reason()) {
            case CHOICE -> "your choice";
            case PRIORITY -> "higher priority";
            case TIE -> "same priority, last by name";
            case LEFT_OUT -> "same priority, none used";
          };
      sender.sendMessage(line.append(Component.text("(" + reason + ")", NamedTextColor.GRAY)));
    }
    if (conflicts.size() > SHOWN_CONFLICTS) {
      say(
          sender,
          "  ... and " + (conflicts.size() - SHOWN_CONFLICTS) + " more",
          NamedTextColor.GRAY);
    }
  }

  private void use(CommandSender sender, ResourcePackManager packs, String[] args) {
    if (args.length < 4) {
      say(sender, "Usage: /js pack use <file> <pack>", NamedTextColor.RED);
      return;
    }
    String file = args[2];
    String pack = joinArgs(args, 3); // script names may have spaces
    List<PackConflict> conflicts =
        packs.getConflicts().stream()
            .filter(
                c ->
                    c.file().equals(file)
                        || c.file().startsWith(file + "#")
                        || c.file().startsWith(file + "@"))
            .toList();
    List<String> contenders =
        conflicts.stream().flatMap(c -> c.packs().stream()).distinct().toList();
    if (conflicts.isEmpty()) {
      say(sender, "No packs are in conflict over " + file, NamedTextColor.RED);
    } else if (!contenders.contains(pack)) {
      say(
          sender,
          pack + " does not have this file. Choose from: " + String.join(", ", contenders),
          NamedTextColor.RED);
    } else {
      choose(sender, packs, file, pack, "Now using " + file + " of " + pack);
    }
  }

  private void reset(CommandSender sender, ResourcePackManager packs, String[] args) {
    if (args.length < 3 || !packs.getChoices().containsKey(args[2])) {
      say(sender, "Usage: /js pack reset <file you made a choice for>", NamedTextColor.RED);
      return;
    }
    choose(sender, packs, args[2], null, "Forgot the choice for " + args[2]);
  }

  private void choose(
      CommandSender sender, ResourcePackManager packs, String file, String pack, String done) {
    try {
      packs.choose(file, pack);
      say(sender, done + "; players get the new pack in a moment", NamedTextColor.GREEN);
    } catch (IOException e) {
      say(
          sender,
          "The choice works until a restart, but could not be saved: " + e.getMessage(),
          NamedTextColor.RED);
    }
  }

  @Override
  public List<String> complete(CommandSender sender, String[] args) {
    ResourcePackManager packs = plugin.getResourcePackManager();
    boolean use = args[1].equalsIgnoreCase("use");
    Collection<String> options = List.of();
    if (args.length == 2) {
      options = List.of("list", "conflicts", "use", "reset");
    } else if (args.length == 3 && use) {
      options = packs.getConflicts().stream().map(PackConflict::file).toList();
    } else if (args.length == 3 && args[1].equalsIgnoreCase("reset")) {
      options = packs.getChoices().keySet();
    } else if (args.length == 4 && use) {
      options =
          packs.getConflicts().stream()
              .filter(c -> c.file().equals(args[2]))
              .flatMap(c -> c.packs().stream())
              .toList();
    }
    String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
    return new TreeSet<>(options)
        .stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
  }

  private static void say(CommandSender sender, String text, NamedTextColor color) {
    sender.sendMessage(Component.text(text).color(color));
  }
}
