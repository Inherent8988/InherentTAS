package com.inherent.tas.bot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockStone;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Block / item predicates used by the plan. */
public final class Rules {
    private Rules() {}

    public static boolean isLog(IBlockState s) {
        Block b = s.getBlock();
        return b == Blocks.LOG || b == Blocks.LOG2;
    }

    public static boolean isStone(IBlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.COBBLESTONE) return true;
        return b == Blocks.STONE && s.getValue(BlockStone.VARIANT) == BlockStone.EnumType.STONE;
    }

    private static boolean item(ItemStack s, Block b) {
        return !s.isEmpty() && s.getItem() == Item.getItemFromBlock(b);
    }

    public static boolean isLogItem(ItemStack s) {
        return item(s, Blocks.LOG) || item(s, Blocks.LOG2);
    }

    public static boolean isPlanksItem(ItemStack s) {
        return item(s, Blocks.PLANKS);
    }

    public static boolean isStickItem(ItemStack s) {
        return !s.isEmpty() && s.getItem() == Items.STICK;
    }

    public static boolean isCobbleItem(ItemStack s) {
        return item(s, Blocks.COBBLESTONE);
    }

    public static boolean isTableItem(ItemStack s) {
        return item(s, Blocks.CRAFTING_TABLE);
    }

    public static boolean isFurnaceItem(ItemStack s) {
        return item(s, Blocks.FURNACE);
    }

    public static boolean is(ItemStack s, Item i) {
        return !s.isEmpty() && s.getItem() == i;
    }
}
