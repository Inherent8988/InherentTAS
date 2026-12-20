package com.inherent.tas.bot;

import com.inherent.tas.Chat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** The run plan and the building blocks it is made of. */
public final class Tasks {
    private Tasks() {}

    /**
     * Stage 1: wood -> table -> wooden pickaxe -> cobblestone -> stone tools + furnace.
     * Next stages (iron, bucket, nether portal, fortress, stronghold, dragon) are added on top of this.
     */
    public static List<Task> plan() {
        List<Task> q = new ArrayList<>();
        q.add(new Say("Этап 1: дерево и каменные инструменты"));
        q.add(new Gather("брёвна", new Predicate<IBlockState>() {
            @Override
            public boolean test(IBlockState s) {
                return Rules.isLog(s);
            }
        }, Rules::isLogItem, 5, 32));
        q.add(new CraftInv(Recipes.PLANKS, 4));
        q.add(new CraftInv(Recipes.TABLE, 1));
        q.add(new CraftInv(Recipes.STICK, 2));
        q.add(new TableCraft(Arrays.asList(Recipes.WOODEN_PICKAXE)));
        q.add(new Gather("булыжник", new Predicate<IBlockState>() {
            @Override
            public boolean test(IBlockState s) {
                return Rules.isStone(s);
            }
        }, Rules::isCobbleItem, 14, 24));
        q.add(new TableCraft(Arrays.asList(Recipes.STONE_PICKAXE, Recipes.STONE_SWORD, Recipes.FURNACE)));
        q.add(new Say("Этап 1 готов: есть каменная кирка, меч и печь."));
        return q;
    }

    // ================================================================== Say

    public static class Say extends Task {
        private final String text;

        public Say(String text) {
            this.text = text;
        }

        @Override
        public String name() {
            return "сообщение";
        }

        @Override
        public Status tick(Bot b) {
            Chat.say(text);
            return Status.DONE;
        }
    }

    // ================================================================== Gather

    /** Collects items by breaking blocks: finds the nearest block, walks to it, mines it, picks up the drop. */
    public static class Gather extends Task {
        private final String label;
        private final Predicate<IBlockState> block;
        private final Predicate<ItemStack> have;
        private final int need;
        private final int radius;

        private BlockPos target;
        private final Set<BlockPos> bad = new HashSet<>();
        private int collect;
        private boolean exploring;
        private int exploreFails;

        public Gather(String label, Predicate<IBlockState> block, Predicate<ItemStack> have, int need, int radius) {
            this.label = label;
            this.block = block;
            this.have = have;
            this.need = need;
            this.radius = radius;
        }

        @Override
        public String name() {
            return "добываю " + label;
        }

        @Override
        public void start(Bot b) {
            target = null;
            collect = 0;
            exploring = false;
            bad.clear();
        }

        @Override
        public Status tick(Bot b) {
            if (b.count(have) >= need) {
                b.nav.cancel();
                return Status.DONE;
            }

            // pick up what dropped
            if (collect > 0) {
                collect--;
                final EntityItem it = b.nearestItem(7);
                if (it != null) {
                    if (b.nav.key() != it) {
                        b.nav.setGoal(it, new Predicate<BlockPos>() {
                            @Override
                            public boolean test(BlockPos p) {
                                double dx = p.getX() + 0.5 - it.posX;
                                double dz = p.getZ() + 0.5 - it.posZ;
                                return dx * dx + dz * dz < 0.8 && Math.abs(p.getY() - it.posY) < 1.5;
                            }
                        });
                    }
                    Navigator.Status st = b.nav.tick();
                    if (st == Navigator.Status.FAILED) {
                        b.nav.cancel();
                        collect = 0;
                    }
                    return Status.RUNNING;
                }
                b.nav.cancel();
                collect = 0;
            }

            if (target != null && !block.test(b.mc.world.getBlockState(target))) {
                target = null;
                collect = 40;
                b.nav.cancel();
                b.miner.reset();
                return Status.RUNNING;
            }

            if (target == null) {
                target = b.findBlock(block, radius, bad);
                if (target == null) return explore(b);
                exploring = false;
                b.nav.cancel();
            }

            BlockPos feet = b.feet();
            if (b.canReach(target) && !target.equals(feet.down()) && !target.equals(feet) && !target.equals(feet.up())) {
                b.nav.cancel();
                b.miner.mine(target);
                if (b.miner.ticks() > 300) {
                    bad.add(target);
                    target = null;
                    b.miner.reset();
                }
                return Status.RUNNING;
            }

            final BlockPos t = target;
            if (b.nav.key() != t) {
                b.nav.setGoal(t, new Predicate<BlockPos>() {
                    @Override
                    public boolean test(BlockPos p) {
                        return Bot.reachFrom(p, t) && !t.equals(p.down()) && !t.equals(p) && !t.equals(p.up());
                    }
                });
            }
            Navigator.Status st = b.nav.tick();
            if (st == Navigator.Status.FAILED || st == Navigator.Status.ARRIVED) {
                // arrived but cannot reach (or no path): give up on this block
                if (st == Navigator.Status.FAILED || !b.canReach(t)) {
                    bad.add(t);
                    target = null;
                    b.nav.cancel();
                }
            }
            return Status.RUNNING;
        }

        private Status explore(Bot b) {
            if (!exploring) {
                exploring = true;
                final double angle = Math.random() * Math.PI * 2;
                final double cos = Math.cos(angle);
                final double sin = Math.sin(angle);
                final BlockPos origin = b.feet();
                b.nav.setGoal(new Object(), new Predicate<BlockPos>() {
                    @Override
                    public boolean test(BlockPos p) {
                        double dx = p.getX() - origin.getX();
                        double dz = p.getZ() - origin.getZ();
                        return dx * cos + dz * sin >= 24;
                    }
                });
            }
            Navigator.Status st = b.nav.tick();
            if (st == Navigator.Status.ARRIVED) {
                exploring = false;
                b.nav.cancel();
            } else if (st == Navigator.Status.FAILED) {
                exploring = false;
                b.nav.cancel();
                exploreFails++;
                if (exploreFails > 8) {
                    failMessage = "не нашёл " + label + " поблизости";
                    return Status.FAILED;
                }
            }
            return Status.RUNNING;
        }
    }

    // ================================================================== CraftInv

    /** Crafts in the 2x2 inventory grid. */
    public static class CraftInv extends Task {
        private final Recipe recipe;
        private final int times;
        private int remaining;
        private boolean waiting;
        private int before;

        public CraftInv(Recipe recipe, int times) {
            this.recipe = recipe;
            this.times = times;
        }

        @Override
        public String name() {
            return "кафт: " + recipe.name;
        }

        @Override
        public void start(Bot b) {
            remaining = times;
            waiting = false;
        }

        @Override
        public Status tick(Bot b) {
            if (b.crafter.busy()) return Status.RUNNING;
            if (waiting) {
                waiting = false;
                if (b.crafter.failed) {
                    failMessage = b.crafter.error;
                    return Status.FAILED;
                }
                if (b.count(recipe.result) <= before) {
                    failMessage = "предмет не появился";
                    return Status.FAILED;
                }
                remaining--;
            }
            if (remaining <= 0) return Status.DONE;
            if (b.mc.currentScreen != null) {
                b.mc.player.closeScreen();
                return Status.RUNNING;
            }
            before = b.count(recipe.result);
            b.crafter.start(recipe);
            waiting = true;
            return Status.RUNNING;
        }
    }

    // ================================================================== TableCraft

    /** Finds (or places) a crafting table, opens it and crafts the recipes one after another. */
    public static class TableCraft extends Task {
        private final List<Recipe> recipes;
        private int state;
        private int idx;
        private BlockPos table;
        private int wait;
        private int tries;
        private int before;
        private boolean waitingResult;

        public TableCraft(List<Recipe> recipes) {
            this.recipes = recipes;
        }

        @Override
        public String name() {
            return "верстак: " + recipes.get(Math.min(idx, recipes.size() - 1)).name;
        }

        @Override
        public void start(Bot b) {
            state = 0;
            idx = 0;
            table = null;
            wait = 0;
            tries = 0;
            waitingResult = false;
        }

        @Override
        public Status tick(Bot b) {
            switch (state) {
                case 0: { // look for a table
                    table = b.findBlock(new Predicate<IBlockState>() {
                        @Override
                        public boolean test(IBlockState s) {
                            return s.getBlock() == Blocks.CRAFTING_TABLE;
                        }
                    }, 24, null);
                    state = table == null ? 1 : 2;
                    return Status.RUNNING;
                }
                case 1: { // place a new table
                    if (b.crafter.busy()) return Status.RUNNING;
                    if (b.count(Rules::isTableItem) == 0) {
                        if (b.crafter.failed) {
                            failMessage = b.crafter.error;
                            return Status.FAILED;
                        }
                        if (b.count(Rules::isPlanksItem) < 4) {
                            failMessage = "нет досок на новый верстак";
                            return Status.FAILED;
                        }
                        if (b.mc.currentScreen != null) {
                            b.mc.player.closeScreen();
                            return Status.RUNNING;
                        }
                        b.crafter.start(Recipes.TABLE);
                        return Status.RUNNING;
                    }
                    if (wait > 0) {
                        wait--;
                        if (wait == 0) state = 0;
                        return Status.RUNNING;
                    }
                    if (b.placeNearby(Blocks.CRAFTING_TABLE)) {
                        wait = 6;
                    } else if (++tries > 20) {
                        failMessage = "нет места для верстака";
                        return Status.FAILED;
                    }
                    return Status.RUNNING;
                }
                case 2: { // walk to the table
                    final BlockPos t = table;
                    if (b.mc.world.getBlockState(t).getBlock() != Blocks.CRAFTING_TABLE) {
                        state = 0;
                        b.nav.cancel();
                        return Status.RUNNING;
                    }
                    if (b.canReach(t) && b.mc.player.getDistanceSq(t) <= 12.0) {
                        b.nav.cancel();
                        state = 3;
                        wait = 0;
                        tries = 0;
                        return Status.RUNNING;
                    }
                    if (b.nav.key() != t) {
                        b.nav.setGoal(t, new Predicate<BlockPos>() {
                            @Override
                            public boolean test(BlockPos p) {
                                double dx = p.getX() + 0.5 - (t.getX() + 0.5);
                                double dz = p.getZ() + 0.5 - (t.getZ() + 0.5);
                                double dy = p.getY() - t.getY();
                                return dx * dx + dz * dz <= 6.0 && Math.abs(dy) <= 1 && !(p.equals(t)) && !(p.equals(t.up()));
                            }
                        });
                    }
                    Navigator.Status st = b.nav.tick();
                    if (st == Navigator.Status.FAILED) {
                        failMessage = "не дошёл до верстака";
                        return Status.FAILED;
                    }
                    return Status.RUNNING;
                }
                case 3: { // open the window
                    if (b.mc.player.openContainer instanceof ContainerWorkbench) {
                        state = 4;
                        return Status.RUNNING;
                    }
                    if (wait > 0) {
                        wait--;
                        return Status.RUNNING;
                    }
                    if (++tries > 8) {
                        failMessage = "верстак не открывается";
                        return Status.FAILED;
                    }
                    b.rightClickBlock(table);
                    wait = 12;
                    return Status.RUNNING;
                }
                case 4: { // craft
                    if (b.crafter.busy()) return Status.RUNNING;
                    if (waitingResult) {
                        waitingResult = false;
                        Recipe done = recipes.get(idx);
                        if (b.crafter.failed) {
                            failMessage = b.crafter.error;
                            b.mc.player.closeScreen();
                            return Status.FAILED;
                        }
                        if (b.count(done.result) <= before) {
                            failMessage = "«" + done.name + "» не скрафтилось";
                            b.mc.player.closeScreen();
                            return Status.FAILED;
                        }
                        idx++;
                    }
                    if (idx >= recipes.size()) {
                        b.mc.player.closeScreen();
                        return Status.DONE;
                    }
                    Recipe r = recipes.get(idx);
                    before = b.count(r.result);
                    b.crafter.start(r);
                    waitingResult = true;
                    return Status.RUNNING;
                }
                default:
                    return Status.FAILED;
            }
        }
    }
}
