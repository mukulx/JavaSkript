package dev.mukulx.javaskript.script;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import java.util.function.Consumer;

/** Gives tests in other packages a manager that hands server thread work to them. */
public final class TestScriptManager extends ScriptManager {

  public TestScriptManager(JavaSkriptPlugin plugin, Consumer<Runnable> serverThread) {
    super(plugin, serverThread::accept, serverThread::accept);
  }
}
