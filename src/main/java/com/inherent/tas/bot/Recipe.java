package com.inherent.tas.bot;

import net.minecraft.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Shaped recipe described by rows of characters; ' ' means an empty cell. */
public class Recipe {
    public final String name;
    public final String[] rows;
    public final Map<Character, Predicate<ItemStack>> key = new HashMap<>();
    /** Matches the crafted item (used to verify that the craft worked). */
    public Predicate<ItemStack> result = new Predicate<ItemStack>() {
        @Override
        public boolean test(ItemStack s) {
            return false;
        }
    };

    public Recipe(String name, String... rows) {
        this.name = name;
        this.rows = rows;
    }

    public Recipe with(char c, Predicate<ItemStack> p) {
        key.put(c, p);
        return this;
    }

    public Recipe produces(Predicate<ItemStack> p) {
        this.result = p;
        return this;
    }

    public int height() {
        return rows.length;
    }

    public int width() {
        int w = 0;
        for (String r : rows) w = Math.max(w, r.length());
        return w;
    }

    public boolean needsTable() {
        return width() > 2 || height() > 2;
    }
}
