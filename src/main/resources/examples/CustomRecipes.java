// Every kind of recipe. Players know them when they join.

@FoliaSupport
public class CustomRecipes extends Script {

  private RecipeHelper recipes;

  @Override
  public void onEnable() {
    recipes
        .shaped("triple_diamond", new ItemStack(Material.DIAMOND, 3))
        .shape("CCC", "CEC", "CCC")
        .ingredient('C', Material.COAL)
        .ingredient('E', Material.EMERALD)
        .register();
    recipes
        .shapeless("easy_golden_apple", new ItemStack(Material.GOLDEN_APPLE))
        .add(Material.APPLE)
        .add(Material.GOLD_NUGGET, 4)
        .register();

    // Cooking: experience and time in ticks
    recipes
        .furnace("smelt_diamond", new ItemStack(Material.DIAMOND), Material.COAL_BLOCK)
        .experience(10)
        .cookTime(200)
        .register();
    recipes
        .blasting(
            "blast_netherite", new ItemStack(Material.NETHERITE_INGOT), Material.ANCIENT_DEBRIS)
        .register();
    recipes
        .smoking("double_beef", new ItemStack(Material.COOKED_BEEF, 2), Material.BEEF)
        .register();
    recipes
        .campfire("double_chicken", new ItemStack(Material.COOKED_CHICKEN, 2), Material.CHICKEN)
        .register();

    recipes
        .stonecutting("efficient_bricks", new ItemStack(Material.STONE_BRICKS, 4), Material.STONE)
        .register();
    recipes
        .smithing("custom_upgrade", new ItemStack(Material.NETHERITE_SWORD))
        .template(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE)
        .base(Material.DIAMOND_SWORD)
        .addition(Material.NETHERITE_INGOT)
        .register();

    on(PlayerJoinEvent.class, e -> e.getPlayer().discoverRecipes(recipes.getRegisteredRecipes()));
  }
}
