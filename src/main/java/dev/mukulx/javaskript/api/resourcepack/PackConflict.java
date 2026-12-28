package dev.mukulx.javaskript.api.resourcepack;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Something several packs define differently, and who won.
 *
 * @param file the path inside the pack (optionally qualified by a JSON key or format range), {@code
 *     text-effect/<name>}, or {@code text-shaders}
 * @param packs ids of the packs, lowest priority first
 * @param winner the id of the pack that is used, or null if it was left out
 */
public record PackConflict(
    String file, List<String> packs, @Nullable String winner, Reason reason) {

  /** Why the winner was used. */
  public enum Reason {
    /** Picked with {@code /js pack use}. */
    CHOICE,
    /** It has a higher priority than the others. */
    PRIORITY,
    /** The packs have the same priority, so the last one by name is used. */
    TIE,
    /** The packs have the same priority and config.yml says to use none of them then. */
    LEFT_OUT
  }

  /** Whether nobody decided this, neither by priority nor by choice. */
  public boolean isUndecided() {
    return reason == Reason.TIE || reason == Reason.LEFT_OUT;
  }
}
