package dev.mukulx.javaskript.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;

public class UpdateChecker {

  private static final String MODRINTH_API = "https://api.modrinth.com/v2/project/DYqeyxbi/version";
  private final JavaSkriptPlugin plugin;
  private String latestVersion = null;

  public UpdateChecker(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
  }

  public void checkAsync() {
    if (dev.mukulx.javaskript.util.ServerUtil.isFolia()) {
      plugin.getServer().getAsyncScheduler().runNow(plugin, task -> check());
    } else {
      plugin.getServer().getScheduler().runTaskAsynchronously(plugin, this::check);
    }
  }

  private void check() {
    try {
      URL url = URI.create(MODRINTH_API).toURL();
      HttpURLConnection connection = (HttpURLConnection) url.openConnection();
      connection.setRequestMethod("GET");
      connection.setConnectTimeout(5000);
      connection.setReadTimeout(5000);
      connection.setRequestProperty(
          "User-Agent", "JavaSkript/" + plugin.getPluginMeta().getVersion());

      int responseCode = connection.getResponseCode();
      if (responseCode != 200) {
        plugin.debug("Failed to check for updates: HTTP " + responseCode);
        return;
      }

      BufferedReader reader =
          new BufferedReader(new InputStreamReader(connection.getInputStream()));
      StringBuilder response = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) {
        response.append(line);
      }
      reader.close();

      JsonArray versions = JsonParser.parseString(response.toString()).getAsJsonArray();
      if (versions.size() == 0) {
        plugin.debug("No versions found on Modrinth");
        return;
      }

      latestVersion = versions.get(0).getAsJsonObject().get("version_number").getAsString();
      String currentVersion = plugin.getPluginMeta().getVersion();

      if (isNewer(latestVersion, currentVersion)) {
        plugin.getLogger().warning("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        plugin.getLogger().warning("Update available!");
        plugin.getLogger().warning("Current: " + currentVersion);
        plugin.getLogger().warning("Latest: " + latestVersion);
        plugin.getLogger().warning("Download: https://modrinth.com/plugin/javaskript");
        plugin.getLogger().warning("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
      } else {
        plugin.debug("Plugin is up to date");
      }

    } catch (Exception e) {
      // Being offline is not worth a stack trace on every start
      plugin.debug("Failed to check for updates: " + e);
    }
  }

  public String getLatestVersion() {
    return latestVersion;
  }

  /** Compares numerically, so 2.10.0 is newer than 2.9.0 and a development build is not older. */
  static boolean isNewer(String candidate, String current) {
    String[] left = numbers(candidate);
    String[] right = numbers(current);
    for (int i = 0; i < Math.max(left.length, right.length); i++) {
      java.math.BigInteger a =
          new java.math.BigInteger(i < left.length && !left[i].isEmpty() ? left[i] : "0");
      java.math.BigInteger b =
          new java.math.BigInteger(i < right.length && !right[i].isEmpty() ? right[i] : "0");
      int order = a.compareTo(b);
      if (order != 0) {
        return order > 0;
      }
    }
    // Same numbers: a release is newer than its own beta
    return !candidate.contains("-") && current.contains("-");
  }

  private static String[] numbers(String version) {
    return version
        .replaceFirst("^[vV]", "")
        .replaceFirst("[-+].*$", "")
        .replaceAll("[^0-9.]", "")
        .split("\\.");
  }
}
