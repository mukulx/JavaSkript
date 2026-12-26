package dev.mukulx.javaskript.script.loader;

import java.lang.invoke.MethodHandles;

/**
 * Defined again inside each script's class loader. Java only lets code create direct calls to
 * classes of its own module, and every class loader is a module of its own.
 */
public final class ScriptLookup {

  private ScriptLookup() {}

  public static MethodHandles.Lookup lookup() {
    return MethodHandles.lookup();
  }
}
