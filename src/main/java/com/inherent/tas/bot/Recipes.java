package com.inherent.tas.bot;

import net.minecraft.init.Items;

/** Recipes the bot knows how to craft by moving items in the crafting grid. */
public final class Recipes {
    private Recipes() {}

    public static final Recipe PLANKS = new Recipe("доски", "L")
            .with('L', Rules::isLogItem).produces(Rules::isPlanksItem);

    public static final Recipe STICK = new Recipe("палки", "P", "P")
            .with('P', Rules::isPlanksItem).produces(Rules::isStickItem);

    public static final Recipe TABLE = new Recipe("верстак", "PP", "PP")
            .with('P', Rules::isPlanksItem).produces(Rules::isTableItem);

    public static final Recipe WOODEN_PICKAXE = new Recipe("деревянная кирка", "PPP", " S ", " S ")
            .with('P', Rules::isPlanksItem).with('S', Rules::isStickItem)
            .produces(s -> Rules.is(s, Items.WOODEN_PICKAXE));

    public static final Recipe STONE_PICKAXE = new Recipe("каменная кирка", "CCC", " S ", " S ")
            .with('C', Rules::isCobbleItem).with('S', Rules::isStickItem)
            .produces(s -> Rules.is(s, Items.STONE_PICKAXE));

    public static final Recipe STONE_SWORD = new Recipe("каменный меч", "C", "C", "S")
            .with('C', Rules::isCobbleItem).with('S', Rules::isStickItem)
            .produces(s -> Rules.is(s, Items.STONE_SWORD));

    public static final Recipe FURNACE = new Recipe("печь", "CCC", "C C", "CCC")
            .with('C', Rules::isCobbleItem).produces(Rules::isFurnaceItem);
}
