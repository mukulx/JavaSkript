package dev.mukulx.javaskript.api.dialog;

import io.papermc.paper.dialog.Dialog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Finds dialogs that the game cannot show before joining. It does not know anything the server
 * defines at that point, such as enchantments, and would disconnect with an unclear error.
 */
final class ClientReadable {

  /** The way the server writes such a dialog, or null where that is not known. */
  private static final ClientReadable CHECK = find();

  private final Method holder;
  private final Method value;
  private final Method buffer;
  private final Object codec;
  private final Method encode;
  private final Method decode;

  private ClientReadable() throws ReflectiveOperationException {
    holder =
        Class.forName("io.papermc.paper.dialog.PaperDialog")
            .getMethod("bukkitToMinecraftHolder", Dialog.class);
    value = Class.forName("net.minecraft.core.Holder").getMethod("value");
    buffer = Class.forName("io.netty.buffer.Unpooled").getMethod("buffer");
    codec =
        Class.forName("net.minecraft.server.dialog.Dialog")
            .getField("CONTEXT_FREE_STREAM_CODEC")
            .get(null);
    encode =
        Class.forName("net.minecraft.network.codec.StreamEncoder")
            .getMethod("encode", Object.class, Object.class);
    decode =
        Class.forName("net.minecraft.network.codec.StreamDecoder")
            .getMethod("decode", Object.class);
  }

  private static ClientReadable find() {
    try {
      return new ClientReadable();
    } catch (ReflectiveOperationException | LinkageError e) {
      return null; // only the early warning is missing
    }
  }

  /** Fail if a player who has not joined yet could not see this dialog. */
  static void check(Dialog dialog) {
    if (CHECK == null) {
      return;
    }
    try {
      Object data = CHECK.buffer.invoke(null);
      CHECK.encode.invoke(CHECK.codec, data, CHECK.value.invoke(CHECK.holder.invoke(null, dialog)));
      CHECK.decode.invoke(CHECK.codec, data);
    } catch (InvocationTargetException e) {
      throw new IllegalArgumentException(
          "The game can't show this dialog before joining. Leave out enchantments, armor trims and"
              + " the like on items, and put at least two dialogs in a list for 1.21.11",
          e.getCause());
    } catch (IllegalAccessException e) {
      // Not possible to check
    }
  }
}
