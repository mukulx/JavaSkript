package dev.mukulx.javaskript.api.dialog;

import dev.mukulx.javaskript.script.loader.ScriptClassLoader;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import java.lang.StackWalker.StackFrame;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.kyori.adventure.audience.Audience;

/**
 * Lets go of dialog buttons when their script unloads. The server remembers what a button does
 * until it is pressed or 12 hours have passed, which would keep the script in memory as well.
 */
public final class ScriptButtons {

  private static final StackWalker CALLERS =
      StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

  // The server holds the buttons. Once it drops one, it disappears from here too
  private static final Map<ClassLoader, Set<Button>> BUTTONS = new WeakHashMap<>();

  // A task of an unloaded script may still be running and make more
  private static final Set<ClassLoader> UNLOADED = Collections.newSetFromMap(new WeakHashMap<>());

  private ScriptButtons() {}

  /** What the server gets instead of the callback of a script. */
  private static final class Button implements DialogActionCallback {

    private volatile DialogActionCallback callback;

    Button(DialogActionCallback callback) {
      this.callback = callback;
    }

    @Override
    public void accept(DialogResponseView response, Audience audience) {
      DialogActionCallback current = callback;
      if (current != null) {
        current.accept(response, audience);
      }
    }
  }

  /**
   * @param callback what the button does
   * @param code the function of the script that it runs
   * @return the callback to give to the server
   */
  static DialogActionCallback track(DialogActionCallback callback, Object code) {
    ClassLoader script = scriptOf(code);
    if (script == null) {
      return callback;
    }
    Button button = new Button(callback);
    synchronized (BUTTONS) {
      if (UNLOADED.contains(script)) {
        return new Button(null);
      }
      BUTTONS
          .computeIfAbsent(script, key -> Collections.newSetFromMap(new WeakHashMap<>()))
          .add(button);
    }
    return button;
  }

  /** Forget what the buttons of a script do. Pressing one that is still open does nothing. */
  public static void releaseAllOf(ClassLoader script) {
    synchronized (BUTTONS) {
      UNLOADED.add(script);
      Set<Button> buttons = BUTTONS.remove(script);
      if (buttons != null) {
        buttons.forEach(button -> button.callback = null);
      }
    }
  }

  /** The script a function belongs to, or null if no script is involved. */
  private static ClassLoader scriptOf(Object code) {
    if (code != null && code.getClass().getClassLoader() instanceof ScriptClassLoader script) {
      return script;
    }
    // A function made by Java or a library, such as first.andThen(second)
    return CALLERS.walk(
        frames ->
            frames
                .map(StackFrame::getDeclaringClass)
                .map(Class::getClassLoader)
                .filter(ScriptClassLoader.class::isInstance)
                .findFirst()
                .orElse(null));
  }
}
