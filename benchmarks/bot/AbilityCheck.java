import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Tests that the abilities of ItemBuilder do what they say when a player uses the item, with
 * AbilityTestScript on the server.
 *
 * <p>Arguments: the port, the file or pipe that the console of the server reads, and {@code before}
 * or {@code after} a restart of the server.
 */
public class AbilityCheck {

  private static final List<String> FAILED = new ArrayList<>();
  private static Bot bot;
  private static int sequence = 1;

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(args[0]);
    Files.writeString(
        Path.of(args[1]),
        "js disable BeforeJoinExample\ndifficulty easy\nop Tester\ntime set day\n"
            + "gamerule spawn_mobs false\nkill @e[type=!player]\n",
        StandardOpenOption.WRITE);
    Thread.sleep(1000);
    bot = new Bot("Tester", port).await("joining", 20, b -> b.playing);
    Thread.sleep(300);
    bot.send(
        new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
    bot.await("a place", b -> b.last(ClientboundPlayerPositionPacket.class) != null);
    Thread.sleep(1000);

    set("mode", 0);
    if (args[2].equals("after")) {
      check("items are the same after a restart", AbilityCheck::same);
    } else {
      check("saving, stacking and changing", AbilityCheck::self);
      check("eating", AbilityCheck::eating);
      check("eating when not hungry", AbilityCheck::notHungry);
      check("drinking", AbilityCheck::drinking);
      check("bread that is no food", AbilityCheck::notFood);
      check("blocking", AbilityCheck::blocking);
      check("saving from death", AbilityCheck::totem);
      check("wearing", AbilityCheck::wearing);
      check("gliding", AbilityCheck::gliding);
      check("hitting", AbilityCheck::hitting);
      check("stacks of swords", AbilityCheck::stacks);
      check("breaking in adventure mode", AbilityCheck::adventure);
      check("what the player's game is told", AbilityCheck::shown);
      check("every item in a dialog before joining", () -> beforeJoining(port));
      check("names this version does not have", AbilityCheck::warnings);
      check("filling the inventory", AbilityCheck::fill);
    }
    check("unreadable packets", () -> that(bot.unreadable.isEmpty(), bot.unreadable.toString()));
    bot.close();
    Bot.log("done, " + FAILED.size() + " failed " + FAILED);
    System.exit(FAILED.isEmpty() ? 0 : 1);
  }

  private static void self() throws Exception {
    bot.command("abilityself");
    bot.await("the result", b -> b.heard("self "));
    String result = bot.chat.stream().filter(line -> line.startsWith("self ")).findFirst().get();
    Bot.log(result);
    that(result.endsWith("wrong []"), result);
  }

  private static void eating() throws Exception {
    set("food", 10);
    give("snack");
    use();
    Thread.sleep(700);
    that(state().contains("food=10 "), "eaten too early " + state());
    until("eaten", s -> s.contains("food=15 "));
    that(state().contains("1xBOWL"), "a bowl is left " + state());
    that(state().contains("effects=[speed]"), "the effect " + state());
    that(state().contains(" cooldown=true"), "cooldown " + state());
    that(state().contains("stickcooldown=false"), "only this item " + state());
    ClientboundCooldownPacket shown = bot.last(ClientboundCooldownPacket.class);
    that(shown != null && shown.toString().contains("snack") && shown.toString().contains("100"),
        "cooldown shown " + shown);
    give("snack");
    use();
    Thread.sleep(2000);
    that(state().contains("food=15 "), "eaten during the cooldown " + state());
  }

  private static void notHungry() throws Exception {
    Thread.sleep(2500);
    set("food", 20);
    give("snack");
    use();
    Thread.sleep(2000);
    that(state().contains("1xSTICK"), "eaten without hunger " + state());
    for (String item : List.of("fast", "fast2")) {
      give(item);
      use();
      until(item + " is eaten", s -> s.contains("0xAIR"));
    }
  }

  private static void drinking() throws Exception {
    give("tea");
    set("speed", 1);
    that(state().contains("effects=[speed]"), "speed " + state());
    use();
    until("drunk", s -> s.contains("0xAIR"));
    that(state().contains("effects=[]"), "effects are gone " + state());
  }

  private static void notFood() throws Exception {
    set("food", 5);
    give("notfood");
    use();
    Thread.sleep(2000);
    that(state().contains("food=5 ") && state().contains("1xBREAD"), "still there " + state());
    set("food", 20);
  }

  private static void blocking() throws Exception {
    set("health", 20);
    give("guard");
    double open = lost(10);
    that(open > 5, "damage without blocking " + open);
    set("health", 20);
    use();
    until("blocking", s -> s.contains("blocking=true"));
    double all = lost(10);
    that(all == 0, "blocked everything but " + all);
    release();
    until("not blocking", s -> s.contains("blocking=false"));

    give("halfguard");
    set("health", 20);
    use();
    until("blocking", s -> s.contains("blocking=true"));
    double half = lost(10);
    that(Math.abs(half - open / 2) < 0.2, "half of " + open + " is " + half);
    release();
    set("health", 20);
  }

  private static void totem() throws Exception {
    for (String item : List.of("charm", "charm2")) {
      set("health", 10);
      give(item);
      set("hurt", 1000);
      String after = state();
      that(after.contains("dead=false") && after.contains("0xAIR"), item + " " + after);
      that(after.contains(item.equals("charm") ? "regeneration" : "effects=[speed]"), after);
    }
    Thread.sleep(600);
    set("health", 20);
  }

  private static void wearing() throws Exception {
    give("crown");
    use();
    until("worn", s -> s.contains("head=PAPER") && s.contains("max=24.0"));
    give("robe");
    use();
    until("worn", s -> s.contains("chest=PAPER") && s.contains("max=20.0"));
  }

  private static void gliding() throws Exception {
    for (String item : List.of("wings", "wingedplate")) {
      give(item);
      use();
      until("worn", s -> !s.contains("chest=none"));
      set("up", 1);
      Thread.sleep(500);
      // In the air, which the game wants to know before it starts
      bot.send(
          new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.StatusOnly(
              false, false));
      bot.send(command());
      until("gliding with " + item, s -> s.contains("gliding=true"));
      give("tea");
      set("up", 1);
      Thread.sleep(300);
      set("health", 20);
    }
    bot.command("abilityset ground 1");
    bot.await("ground", b -> b.heard("done ground"));
    Thread.sleep(500);
  }

  private static ServerboundPlayerCommandPacket command() throws Exception {
    // The first argument is an entity, which a bot does not have
    for (var made : ServerboundPlayerCommandPacket.class.getDeclaredConstructors()) {
      if (made.getParameterCount() == 1) {
        made.setAccessible(true);
        var bytes =
            new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        bytes.writeVarInt(bot.entityId);
        bytes.writeEnum(ServerboundPlayerCommandPacket.Action.START_FALL_FLYING);
        bytes.writeVarInt(0);
        return (ServerboundPlayerCommandPacket) made.newInstance(bytes);
      }
    }
    throw new IllegalStateException("No way to start gliding");
  }

  private static void hitting() throws Exception {
    give("blade");
    until("attributes", s -> s.contains("damage=9.0") && s.contains("speed=1.6"));
    Thread.sleep(1500);
    bot.entities.clear();
    set("pig", 1);
    bot.await("a cow", b -> b.entities.containsValue("cow"));
    int cow =
        bot.entities.entrySet().stream()
            .filter(each -> each.getValue().equals("cow"))
            .findFirst()
            .get()
            .getKey();
    bot.attack(cow);
    until("3 damage to the item", s -> s.contains("1xSTICK:3"));
    set("piglife", 1);
    bot.await("the cow", b -> b.heard("cow "));
    that(bot.heard("cow 91.0"), "9 damage " + bot.chat);
  }

  private static void stacks() throws Exception {
    give("swords");
    that(state().contains("16xSTONE_SWORD:0"), state());
  }

  private static void adventure() throws Exception {
    set("mode", 2);
    give("breaker");
    set("blocks", 1);
    String line = bot.chat.stream().filter(each -> each.startsWith("blocks ")).toList().getLast();
    String[] at = line.split(" ");
    BlockPos stone =
        new BlockPos(Integer.parseInt(at[1]), Integer.parseInt(at[2]), Integer.parseInt(at[3]));
    for (BlockPos each : List.of(stone, stone.south())) {
      bot.send(
          new ServerboundPlayerActionPacket(
              ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
              each,
              Direction.UP,
              sequence++));
    }
    Thread.sleep(300);
    set("blockstate", 1);
    that(bot.heard("now AIR GLASS"), "stone breaks and glass stays " + bot.chat);
    set("mode", 0);
  }

  private static void shown() throws Exception {
    ItemStack looks = received("looks");
    that("minecraft:diamond".equals(looks.get(DataComponents.ITEM_MODEL).toString()), "model");
    that(looks.hasFoil(), "glint");
    that(looks.get(DataComponents.RARITY).name().equals("EPIC"), "rarity");
    that(looks.get(DataComponents.TOOLTIP_STYLE).toString().equals("mypack:gold"), "style");
    String hidden = looks.get(DataComponents.TOOLTIP_DISPLAY).toString();
    for (String part : List.of("lore", "enchantments", "unbreakable")) {
      that(hidden.contains(part), part + " hidden in " + hidden);
    }
    that(looks.has(DataComponents.DAMAGE_RESISTANT), "fireproof");
    that(looks.has(DataComponents.REPAIRABLE) && looks.has(DataComponents.ENCHANTABLE), "anvil");
    String secret = received("secret").get(DataComponents.TOOLTIP_DISPLAY).toString();
    that(secret.contains("hideTooltip=true"), secret);
    ItemStack named = received("byname");
    that(named.getMaxStackSize() == 5, "stack");
    that(named.get(DataComponents.REPAIR_COST) == 7, "repair cost");
    that(named.has(DataComponents.JUKEBOX_PLAYABLE), "song");
    ItemStack blade = received("blade");
    that(blade.getComponents().toString().contains("STAB"), "swing " + blade.getComponents());
    ItemStack mixed = received("mixed");
    that(mixed.getHoverName().getString().equals("<red>x"), "name " + mixed.getHoverName());
    that(mixed.get(DataComponents.LORE).lines().size() == 3, "lore");
    that(!mixed.has(DataComponents.USE_COOLDOWN), "cooldown(0)");
  }

  private static void beforeJoining(int port) throws Exception {
    for (String item :
        List.of("snack", "tea", "guard", "halfguard", "charm2", "robe", "wings", "blade", "spade",
            "breaker", "looks", "byname", "mixed")) {
      Bot visitor = new Bot("Item_" + item, port);
      visitor.await("the dialog with " + item, b -> b.dialogText().contains("look"));
      that(visitor.unreadable.isEmpty(), item + " " + visitor.unreadable);
      visitor.close();
    }
  }

  private static void warnings() throws Exception {
    bot.command("abilitywarn");
    bot.await("the error", b -> b.heard("says: Cannot read the value of the item component 'food'"));
    that(bot.chat.stream().filter(line -> line.equals("still food true")).count() == 3, "food");
    Bot.log(bot.chat.getLast());
  }

  private static void fill() throws Exception {
    bot.command("abilityfill");
    bot.await("the items", b -> b.heard("filled"));
    same();
  }

  private static void same() throws Exception {
    bot.command("abilitysame");
    bot.await("the result", b -> b.heard("lost "));
    that(bot.heard("lost [] of"), bot.chat.getLast());
  }

  // ==========================================
  // What the bot does
  // ==========================================

  private static void give(String item) throws Exception {
    bot.chat.clear();
    bot.command("ability " + item);
    bot.await(item, b -> b.heard("given " + item));
    Thread.sleep(150);
  }

  /** The item as it arrived, read by the game itself. */
  private static ItemStack received(String item) throws Exception {
    bot.packets.clear();
    give(item);
    ItemStack last = ItemStack.EMPTY;
    for (var packet : bot.packets) {
      if (packet instanceof ClientboundContainerSetSlotPacket p && p.getSlot() == 36) {
        last = p.getItem();
      } else if (packet instanceof ClientboundContainerSetContentPacket p
          && p.containerId() == 0) {
        last = p.items().get(36);
      }
    }
    that(!last.isEmpty(), item + " did not arrive");
    return last;
  }

  private static void use() throws Exception {
    bot.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence++, 0, 0));
  }

  private static void release() throws Exception {
    bot.send(
        new ServerboundPlayerActionPacket(
            ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
            BlockPos.ZERO,
            Direction.DOWN));
  }

  private static void set(String what, int value) throws Exception {
    bot.chat.clear();
    bot.command("abilityset " + what + " " + value);
    bot.await(what, b -> b.heard("done " + what + " " + value));
  }

  private static double lost(int damage) throws Exception {
    double before = health();
    set("hit", damage);
    return before - health();
  }

  private static double health() throws Exception {
    return Double.parseDouble(state().replaceAll(".* health=([\\d.]+) .*", "$1"));
  }

  private static String state() throws Exception {
    bot.chat.removeIf(line -> line.startsWith("state "));
    bot.command("abilitystate");
    bot.await("state", b -> b.heard("state "));
    return bot.chat.stream().filter(line -> line.startsWith("state ")).findFirst().get();
  }

  private static void until(String what, Predicate<String> done) throws Exception {
    long end = System.nanoTime() + 4_000_000_000L;
    String state = state();
    while (!done.test(state)) {
      that(System.nanoTime() < end, what + ": " + state);
      Thread.sleep(100);
      state = state();
    }
  }

  interface Check {
    void run() throws Exception;
  }

  private static void check(String name, Check check) {
    try {
      bot.chat.clear();
      check.run();
      Bot.log("ok     " + name);
    } catch (Throwable t) {
      FAILED.add(name);
      Bot.log("FAILED " + name + ": " + t);
    }
  }

  private static void that(boolean right, String what) {
    if (!right) {
      throw new AssertionError(what);
    }
  }
}
