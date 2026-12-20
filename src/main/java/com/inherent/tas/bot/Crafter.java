package com.inherent.tas.bot;

import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import java.util.ArrayDeque;
import java.util.function.Predicate;

/**
 * Crafts by moving items in the crafting grid with window clicks (one click per tick).
 * Works in the 2x2 inventory grid and in the 3x3 crafting table window.
 */
public class Crafter {
    private final Bot bot;
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    public boolean failed;
    public String error = "";

    public Crafter(Bot bot) {
        this.bot = bot;
    }

    public boolean busy() {
        return !queue.isEmpty();
    }

    public void clear() {
        queue.clear();
        failed = false;
        error = "";
    }

    public void tick() {
        Runnable r = queue.poll();
        if (r != null) r.run();
    }

    private void click(Container c, int slot, int button, ClickType type) {
        bot.mc.playerController.windowClick(c.windowId, slot, button, type, bot.mc.player);
    }

    private int findSlot(Container c, Predicate<ItemStack> pred) {
        for (Slot s : c.inventorySlots) {
            if (s.inventory == bot.mc.player.inventory && s.getHasStack() && pred.test(s.getStack())) {
                return s.slotNumber;
            }
        }
        return -1;
    }

    private void fail(final Container c, String message) {
        queue.clear();
        failed = true;
        error = message;
        // put the item that may still be on the cursor back into the inventory
        queue.add(new Runnable() {
            @Override
            public void run() {
                if (bot.mc.player.inventory.getItemStack().isEmpty()) return;
                for (Slot s : c.inventorySlots) {
                    if (s.inventory == bot.mc.player.inventory && !s.getHasStack()) {
                        click(c, s.slotNumber, 0, ClickType.PICKUP);
                        return;
                    }
                }
            }
        });
    }

    private void clearGrid(final Container c, int cells) {
        for (int i = 1; i <= cells; i++) {
            final int slot = i;
            queue.add(new Runnable() {
                @Override
                public void run() {
                    if (c.getSlot(slot).getHasStack()) click(c, slot, 0, ClickType.QUICK_MOVE);
                }
            });
        }
    }

    /** Queues one craft of the recipe in the currently open crafting window. */
    public void start(final Recipe r) {
        failed = false;
        error = "";
        queue.clear();
        final Container c = bot.mc.player.openContainer;
        final boolean table = c instanceof ContainerWorkbench;
        if (!table && !(c instanceof ContainerPlayer)) {
            fail(c, "открыто неподходящее окно");
            return;
        }
        final int gw = table ? 3 : 2;
        if (r.width() > gw || r.height() > gw) {
            fail(c, "рецепт «" + r.name + "» не помещается в сетку");
            return;
        }

        clearGrid(c, gw * gw);

        for (int row = 0; row < r.rows.length; row++) {
            for (int col = 0; col < r.rows[row].length(); col++) {
                char ch = r.rows[row].charAt(col);
                if (ch == ' ') continue;
                final Predicate<ItemStack> pred = r.key.get(ch);
                final int gridSlot = 1 + row * gw + col;
                final int[] src = {-1};
                queue.add(new Runnable() {
                    @Override
                    public void run() {
                        if (failed) return;
                        src[0] = findSlot(c, pred);
                        if (src[0] < 0) {
                            fail(c, "не хватает материалов для «" + r.name + "»");
                            return;
                        }
                        click(c, src[0], 0, ClickType.PICKUP);
                    }
                });
                queue.add(new Runnable() {
                    @Override
                    public void run() {
                        if (failed || src[0] < 0) return;
                        click(c, gridSlot, 1, ClickType.PICKUP);
                    }
                });
                queue.add(new Runnable() {
                    @Override
                    public void run() {
                        if (failed || src[0] < 0) return;
                        click(c, src[0], 0, ClickType.PICKUP);
                    }
                });
            }
        }

        queue.add(new Runnable() {
            @Override
            public void run() {
                if (failed) return;
                click(c, 0, 0, ClickType.QUICK_MOVE);
            }
        });
        clearGrid(c, gw * gw);
    }
}
