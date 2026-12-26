package dev.mukulx.javaskript.command.sub;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptManager;
import dev.mukulx.javaskript.util.ServerUtil;
import java.io.File;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

public class RestartSubCommand extends SubCommand {

  public RestartSubCommand(JavaSkriptPlugin plugin) {
    super(plugin);
  }

  @Override
  public void execute(CommandSender sender, String[] args) {
    if (args.length < 2) {
      sender.sendMessage(
          Component.text("Usage: /js restart <script|folder|all>").color(NamedTextColor.RED));
      sender.sendMessage(
          Component.text("  /js restart <script> - Restart a specific script")
              .color(NamedTextColor.GRAY));
      sender.sendMessage(
          Component.text("  /js restart <folder> - Restart all scripts in a folder")
              .color(NamedTextColor.GRAY));
      sender.sendMessage(
          Component.text("  /js restart all - Restart all scripts").color(NamedTextColor.GRAY));
      return;
    }

    String rawTarget = joinArgs(args, 1);

    ScriptManager scripts = plugin.getScriptManager();
    if (rawTarget.equalsIgnoreCase("all")) {
      sender.sendMessage(Component.text("Restarting all scripts...").color(NamedTextColor.YELLOW));
      runBatch(
          sender,
          scripts.getScriptsFolder(),
          () -> {
            scripts.unloadAllScripts();
            sender.sendMessage(Component.text("All scripts unloaded").color(NamedTextColor.GRAY));
            later(
                () -> {
                  scripts.loadAllGradually(
                      () -> {
                        int count = scripts.getLoadedScripts().size();
                        sender.sendMessage(
                            Component.text("Successfully restarted " + count + " script(s)!")
                                .color(NamedTextColor.GREEN));
                      });
                });
          });
    } else if (scripts.isDirectory(rawTarget)) {
      File dir = scripts.resolveDirectory(rawTarget);
      runBatch(
          sender,
          dir,
          () -> {
            int unloaded = scripts.unloadDirectory(rawTarget);
            sender.sendMessage(
                Component.text(
                        "Restarting folder: "
                            + rawTarget
                            + " ("
                            + unloaded
                            + " script(s) unloaded)...")
                    .color(NamedTextColor.YELLOW));
            later(
                () -> {
                  int count = scripts.loadDirectory(dir);
                  sender.sendMessage(
                      Component.text(
                              "Successfully restarted folder: "
                                  + rawTarget
                                  + " ("
                                  + count
                                  + " script(s) loaded)!")
                          .color(NamedTextColor.GREEN));
                });
          });
    } else {
      String scriptKey = rawTarget.endsWith(".java") ? rawTarget : rawTarget + ".java";
      sender.sendMessage(
          Component.text("Restarting script: " + scriptKey).color(NamedTextColor.YELLOW));

      File scriptFile = scripts.resolveScriptFile(scriptKey);
      if (!scriptFile.exists()) {
        sender.sendMessage(
            Component.text("Script not found: " + scriptKey).color(NamedTextColor.RED));
        return;
      }

      scripts.unloadScript(scripts.getScriptKey(scriptFile));
      sender.sendMessage(Component.text("Script unloaded").color(NamedTextColor.GRAY));
      later(
          () ->
              scripts.loadScriptAsync(
                  scriptFile,
                  result -> sendLoadResult(sender, scriptKey, "restarted", "restart", result)));
    }
  }

  /** Give the unloaded scripts a second to finish what they were doing. */
  private void later(Runnable load) {
    ServerUtil.runLaterSync(plugin, load, 20L);
  }

  @Override
  public List<String> complete(CommandSender sender, String[] args) {
    return suggestScripts(args, true, plugin.getScriptManager().getLoadedScripts().keySet());
  }
}
