package com.inherent.tas.bot;

import com.inherent.tas.Chat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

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

    /**
     * Fast route (like the TAS): the seed analysis already knows where the stronghold portal is, so the bot
     * digs straight to it, takes the loot from the chests, jumps into the End and shoots the dragon.
     */
    public static List<Task> fastPlan(BlockPos portal) {
        List<Task> q = new ArrayList<>();
        q.add(new Say("Быстрый режим: копаю прямо к порталу (" + portal.getX() + " " + portal.getY() + " " + portal.getZ() + ")"));
        q.add(new DigTo(portal));
        q.add(new LootChests(portal, 3));
        q.add(new EnterPortal(portal));
        q.add(new Say("Я в Энде. Пробую трюк: жемчуг + одна стрела."));
        q.add(new PearlArrowKill());
        q.add(new Say("Дракон убит!"));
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
                if (target == null) {
                    b.debug("не вижу " + label + " рядом, иду искать");
                    return explore(b);
                }
                b.debug("цель (" + label + "): " + target.getX() + " " + target.getY() + " " + target.getZ());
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
                    b.debug("не дойти до цели " + t.getX() + " " + t.getY() + " " + t.getZ() + ", беру другую");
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

    // ================================================================== DigTo

    /** Digs / walks to a place near the given position (weighted A*, can dig shafts down). */
    public static class DigTo extends Task {
        private final BlockPos dest;
        private final Object key = new Object();

        public DigTo(BlockPos dest) {
            this.dest = dest;
        }

        @Override
        public String name() {
            return "копаю к порталу";
        }

        @Override
        public void start(Bot b) {
            b.nav.cancel();
        }

        @Override
        public Status tick(Bot b) {
            if (b.nav.key() != key) {
                final BlockPos d = dest;
                b.nav.setGoal(key, new Predicate<BlockPos>() {
                    @Override
                    public boolean test(BlockPos p) {
                        return Math.abs(p.getX() - d.getX()) <= 4 && Math.abs(p.getZ() - d.getZ()) <= 4
                                && p.getY() >= d.getY() - 4 && p.getY() <= d.getY() + 2;
                    }
                }, dest, true);
            }
            Navigator.Status st = b.nav.tick();
            if (st == Navigator.Status.ARRIVED) {
                b.nav.cancel();
                return Status.DONE;
            }
            if (st == Navigator.Status.FAILED) {
                b.nav.cancel();
                failMessage = "не могу докопать до портала";
                return Status.FAILED;
            }
            return Status.RUNNING;
        }
    }

    // ================================================================== LootChests

    /** Opens chests near the portal and takes everything. */
    public static class LootChests extends Task {
        private final BlockPos portal;
        private final int max;
        private int looted;
        private int state;
        private int wait;
        private int tries;
        private int slotIdx;
        private BlockPos chest;
        private final Set<BlockPos> done = new HashSet<>();

        public LootChests(BlockPos portal, int max) {
            this.portal = portal;
            this.max = max;
        }

        @Override
        public String name() {
            return "собираю лут";
        }

        @Override
        public void start(Bot b) {
            state = 0;
            looted = 0;
            done.clear();
        }

        @Override
        public Status tick(Bot b) {
            switch (state) {
                case 0: {
                    if (looted >= max) return Status.DONE;
                    chest = b.findBlock(new Predicate<IBlockState>() {
                        @Override
                        public boolean test(IBlockState s) {
                            return s.getBlock() == Blocks.CHEST;
                        }
                    }, 20, done);
                    if (chest == null) return Status.DONE;
                    if (chest.distanceSq(portal) > 40 * 40) {
                        done.add(chest);
                        return Status.RUNNING;
                    }
                    b.debug("сундук: " + chest.getX() + " " + chest.getY() + " " + chest.getZ());
                    b.nav.cancel();
                    state = 1;
                    return Status.RUNNING;
                }
                case 1: {
                    if (b.canReach(chest) && b.mc.player.getDistanceSq(chest) <= 16.0) {
                        b.nav.cancel();
                        state = 2;
                        wait = 0;
                        tries = 0;
                        return Status.RUNNING;
                    }
                    final BlockPos c = chest;
                    if (b.nav.key() != c) {
                        b.nav.setGoal(c, new Predicate<BlockPos>() {
                            @Override
                            public boolean test(BlockPos p) {
                                return Bot.reachFrom(p, c) && p.distanceSq(c) <= 9;
                            }
                        });
                    }
                    Navigator.Status st = b.nav.tick();
                    if (st == Navigator.Status.FAILED) {
                        done.add(chest);
                        b.nav.cancel();
                        state = 0;
                    }
                    return Status.RUNNING;
                }
                case 2: {
                    if (b.mc.player.openContainer instanceof ContainerChest) {
                        state = 3;
                        slotIdx = 0;
                        return Status.RUNNING;
                    }
                    if (wait > 0) {
                        wait--;
                        return Status.RUNNING;
                    }
                    if (++tries > 6) {
                        done.add(chest);
                        state = 0;
                        return Status.RUNNING;
                    }
                    b.rightClickBlock(chest);
                    wait = 10;
                    return Status.RUNNING;
                }
                default: {
                    Container c = b.mc.player.openContainer;
                    if (c instanceof ContainerChest) {
                        while (slotIdx < c.inventorySlots.size()) {
                            Slot s = c.getSlot(slotIdx++);
                            if (s.inventory != b.mc.player.inventory && s.getHasStack()) {
                                b.mc.playerController.windowClick(c.windowId, s.slotNumber, 0,
                                        ClickType.QUICK_MOVE, b.mc.player);
                                return Status.RUNNING;
                            }
                        }
                    }
                    b.mc.player.closeScreen();
                    done.add(chest);
                    looted++;
                    state = 0;
                    return Status.RUNNING;
                }
            }
        }
    }

    // ================================================================== EnterPortal

    /** Walks to the end portal and jumps in. */
    public static class EnterPortal extends Task {
        private final BlockPos portal;
        private final Object key = new Object();
        private int state;
        private int ticks;

        public EnterPortal(BlockPos portal) {
            this.portal = portal;
        }

        @Override
        public String name() {
            return "иду в портал";
        }

        @Override
        public void start(Bot b) {
            state = 0;
            ticks = 0;
            b.nav.cancel();
        }

        @Override
        public Status tick(Bot b) {
            if (b.mc.player.dimension == 1) {
                b.nav.cancel();
                return Status.DONE;
            }
            if (state == 0) {
                if (b.nav.key() != key) {
                    final BlockPos d = portal;
                    b.nav.setGoal(key, new Predicate<BlockPos>() {
                        @Override
                        public boolean test(BlockPos p) {
                            return Math.abs(p.getX() - d.getX()) <= 5 && Math.abs(p.getZ() - d.getZ()) <= 5
                                    && Math.abs(p.getY() - d.getY()) <= 3 && Pathfinder.solidFloor(Bot.world(), p.down());
                        }
                    }, portal, true);
                }
                Navigator.Status st = b.nav.tick();
                if (st == Navigator.Status.ARRIVED) {
                    b.nav.cancel();
                    state = 1;
                } else if (st == Navigator.Status.FAILED) {
                    b.nav.cancel();
                    failMessage = "не дошёл до портала";
                    return Status.FAILED;
                }
                return Status.RUNNING;
            }
            // final approach: run into the portal
            BlockPos pb = b.findBlock(new Predicate<IBlockState>() {
                @Override
                public boolean test(IBlockState s) {
                    return s.getBlock() == Blocks.END_PORTAL;
                }
            }, 8, null);
            if (pb == null) {
                failMessage = "портал не активен";
                return Status.FAILED;
            }
            b.lookAt(new Vec3d(pb.getX() + 0.5, pb.getY() + 0.5, pb.getZ() + 0.5));
            b.press(b.mc.gameSettings.keyBindForward);
            b.press(b.mc.gameSettings.keyBindSprint);
            if (b.mc.player.onGround && ticks % 8 == 0) b.press(b.mc.gameSettings.keyBindJump);
            if (++ticks > 160) {
                failMessage = "не получилось войти в портал";
                return Status.FAILED;
            }
            return Status.RUNNING;
        }
    }

    // ================================================================== KillDragon

    /** Shoots the ender dragon with a bow (the real "bug" kill is not implemented yet). */
    public static class KillDragon extends Task {
        private int ticks;
        private int hold;
        private boolean seen;
        private int waitDragon;

        @Override
        public String name() {
            return "стреляю по дракону";
        }

        @Override
        public void start(Bot b) {
            ticks = 0;
            hold = 0;
            seen = false;
            waitDragon = 0;
        }

        @Override
        public Status tick(Bot b) {
            if (b.mc.player.dimension != 1) {
                failMessage = "я не в Энде";
                return Status.FAILED;
            }
            if (++ticks > 20 * 120) {
                failMessage = "дракон не убит за 2 минуты";
                return Status.FAILED;
            }
            Vec3d me = b.mc.player.getPositionVector();
            List<EntityDragon> dragons = b.mc.world.getEntitiesWithinAABB(EntityDragon.class,
                    new AxisAlignedBB(me.x - 250, 0, me.z - 250, me.x + 250, 256, me.z + 250));
            EntityDragon d = null;
            for (EntityDragon e : dragons) {
                if (!e.isDead) d = e;
            }
            if (d == null) {
                if (seen) return Status.DONE;
                if (++waitDragon > 20 * 15) {
                    failMessage = "дракона нет";
                    return Status.FAILED;
                }
                return Status.RUNNING;
            }
            seen = true;
            if (d.getHealth() <= 0) return Status.DONE;

            int hb = b.ensureHotbar(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return s.getItem() == Items.BOW;
                }
            });
            if (hb < 0) {
                failMessage = "нет лука";
                return Status.FAILED;
            }
            if (b.count(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return s.getItem() == Items.ARROW;
                }
            }) == 0) {
                failMessage = "нет стрел";
                return Status.FAILED;
            }
            b.mc.player.inventory.currentItem = hb;
            double dist = b.mc.player.getDistance(d);
            Vec3d aim = new Vec3d(d.posX + d.motionX * dist / 3.0, d.posY + d.height / 2 + d.motionY * dist / 3.0 + dist * 0.03,
                    d.posZ + d.motionZ * dist / 3.0);
            b.lookAt(aim);
            hold++;
            if (hold <= 22) {
                b.press(b.mc.gameSettings.keyBindUseItem);
            } else if (hold > 25) {
                hold = 0;
            }
            return Status.RUNNING;
        }
    }

    // ================================================================== PearlArrowKill

    /**
     * EXPERIMENTAL one-arrow dragon kill (as described for the TAS runs):
     * a pearl teleports the player into the dragon, the dragon's knockback gives the drawn arrow a huge speed
     * and the arrow kills the dragon in one hit. A second pearl, thrown earlier, brings the player back safely.
     * Falls back to plain bow shots when there are not enough pearls or the trick keeps failing.
     */
    public static class PearlArrowKill extends Task {
        /** The bow is released when the player is this close to the dragon (blocks). */
        public static double releaseDist = 4.5;
        /** Multiplier for how far ahead of the dragon the pearl is aimed. */
        public static double leadScale = 1.0;
        /** Distance of the "return" pearl from the player (blocks). */
        public static int farDist = 35;

        private final KillDragon fallback = new KillDragon();
        private boolean useFallback;
        private int state;
        private int ticks;
        private int total;
        private int attempts;
        private int wait;
        private boolean seen;
        private Vec3d landTarget;
        private Vec3d farTarget;
        private Vec3d prevDragon;
        private Vec3d dragonVel = Vec3d.ZERO;

        @Override
        public String name() {
            return "трюк: жемчуг + стрела";
        }

        @Override
        public void start(Bot b) {
            useFallback = false;
            state = 0;
            ticks = 0;
            total = 0;
            attempts = 0;
            wait = 0;
            seen = false;
            prevDragon = null;
            dragonVel = Vec3d.ZERO;
            fallback.start(b);
        }

        private static EntityDragon findDragon(Bot b) {
            Vec3d me = b.mc.player.getPositionVector();
            List<EntityDragon> list = b.mc.world.getEntitiesWithinAABB(EntityDragon.class,
                    new AxisAlignedBB(me.x - 300, 0, me.z - 300, me.x + 300, 256, me.z + 300));
            EntityDragon best = null;
            for (EntityDragon e : list) {
                if (!e.isDead) best = e;
            }
            return best;
        }

        private static boolean isPearl(ItemStack s) {
            return s.getItem() == Items.ENDER_PEARL;
        }

        private void aim(Bot b, double[] sol) {
            b.mc.player.rotationYaw = (float) sol[0];
            b.mc.player.rotationPitch = (float) sol[1];
        }

        @Override
        public Status tick(Bot b) {
            if (useFallback) return fallback.tick(b);
            net.minecraft.client.entity.EntityPlayerSP p = b.mc.player;
            if (p.dimension != 1) {
                failMessage = "я не в Энде";
                return Status.FAILED;
            }
            if (++total > 20 * 150) {
                failMessage = "трюк не удался за 2.5 минуты";
                return Status.FAILED;
            }

            EntityDragon d = findDragon(b);
            if (d != null) {
                seen = true;
                Vec3d pos = new Vec3d(d.posX, d.posY + 1.5, d.posZ);
                if (prevDragon != null) {
                    dragonVel = dragonVel.scale(0.6).add(pos.subtract(prevDragon).scale(0.4));
                }
                prevDragon = pos;
                if (d.getHealth() <= 0) return Status.DONE;
            } else if (seen) {
                return Status.DONE;
            }

            int arrows = b.count(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return s.getItem() == Items.ARROW;
                }
            });
            int bows = b.count(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return s.getItem() == Items.BOW;
                }
            });
            int pearls = b.count(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return isPearl(s);
                }
            });
            if (bows == 0 || arrows == 0) {
                failMessage = "нет лука или стрел";
                return Status.FAILED;
            }
            if (pearls < 2) {
                b.debug("жемчуга меньше двух (" + pearls + "), стреляю из лука обычным способом");
                useFallback = true;
                return Status.RUNNING;
            }

            Vec3d eye = p.getPositionEyes(1.0F);
            switch (state) {
                case 0: { // aim the first pearl at the island (a pearl flies about 40 blocks at most)
                    double len = Math.sqrt(p.posX * p.posX + p.posZ * p.posZ);
                    if (len < 1) len = 1;
                    double ux = -p.posX / len;
                    double uz = -p.posZ / len;
                    Vec3d bestTarget = null;
                    double[] bestSol = null;
                    for (int dist = 40; dist >= 15; dist -= 2) {
                        int tx = (int) Math.round(p.posX + ux * dist);
                        int tz = (int) Math.round(p.posZ + uz * dist);
                        if (!b.mc.world.isBlockLoaded(new BlockPos(tx, 64, tz))) continue;
                        int h = b.mc.world.getHeight(new BlockPos(tx, 0, tz));
                        if (h < 40) continue; // void
                        Vec3d t = new Vec3d(tx + 0.5, h - 0.5, tz + 0.5);
                        double[] sol = Ballistics.solve(eye, t);
                        if (sol[3] <= 1.5) {
                            bestTarget = t;
                            bestSol = sol;
                            break;
                        }
                    }
                    if (bestTarget == null) {
                        failMessage = "не нашёл, куда бросить жемчуг на остров";
                        return Status.FAILED;
                    }
                    landTarget = bestTarget;
                    aim(b, bestSol);
                    b.holdItem(Items.ENDER_PEARL);
                    b.debug("бросаю жемчуг на остров: " + (int) landTarget.x + " " + (int) landTarget.y + " " + (int) landTarget.z);
                    state = 1;
                    return Status.RUNNING;
                }
                case 1: { // throw (the rotation was sent to the server during the previous tick)
                    b.holdItem(Items.ENDER_PEARL);
                    b.useHeldOnce();
                    ticks = 0;
                    state = 2;
                    return Status.RUNNING;
                }
                case 2: { // wait for the teleport
                    ticks++;
                    double dx = p.posX - landTarget.x;
                    double dz = p.posZ - landTarget.z;
                    if (dx * dx + dz * dz < 64) {
                        b.debug("я на острове, жду дракона");
                        state = 3;
                        wait = 20;
                    } else if (ticks > 140) {
                        failMessage = "жемчуг не телепортировал на остров";
                        return Status.FAILED;
                    }
                    return Status.RUNNING;
                }
                case 3: { // wait until the dragon is in range
                    if (wait > 0) {
                        wait--;
                        return Status.RUNNING;
                    }
                    if (d == null) return Status.RUNNING;
                    double dist = p.getDistance(d);
                    if (dist >= 10 && dist <= 30 && p.canEntityBeSeen(d) && pickFarTarget(b, d)) {
                        double[] far = Ballistics.solve(eye, farTarget);
                        aim(b, far);
                        b.holdItem(Items.ENDER_PEARL);
                        b.debug("дракон в " + (int) dist + " блоках: бросаю возвратный жемчуг");
                        state = 4;
                    }
                    return Status.RUNNING;
                }
                case 4: { // throw the return pearl
                    b.holdItem(Items.ENDER_PEARL);
                    b.useHeldOnce();
                    state = 5;
                    return Status.RUNNING;
                }
                case 5: { // aim at the dragon
                    if (d == null) {
                        state = 3;
                        return Status.RUNNING;
                    }
                    Vec3d now = new Vec3d(d.posX, d.posY + 1.5, d.posZ);
                    double dist = eye.distanceTo(now);
                    double t = dist / 1.3;
                    Vec3d target = now.add(dragonVel.scale(t * leadScale));
                    double[] sol = Ballistics.solve(eye, target);
                    t = sol[2];
                    target = now.add(dragonVel.scale(t * leadScale));
                    sol = Ballistics.solve(eye, target);
                    aim(b, sol);
                    b.holdItem(Items.ENDER_PEARL);
                    state = 6;
                    return Status.RUNNING;
                }
                case 6: { // throw the pearl into the dragon, then draw the bow
                    b.holdItem(Items.ENDER_PEARL);
                    b.useHeldOnce();
                    ticks = 0;
                    state = 7;
                    return Status.RUNNING;
                }
                case 7: { // draw the bow, release as soon as we are inside the dragon
                    ticks++;
                    b.holdItem(Items.BOW);
                    b.press(b.mc.gameSettings.keyBindUseItem);
                    if (d != null) {
                        b.lookAt(new Vec3d(d.posX, d.posY + 1.5, d.posZ));
                        if (p.getDistance(d) <= releaseDist) {
                            b.mc.playerController.onStoppedUsingItem(p);
                            b.debug("выстрел из дракона!");
                            state = 8;
                            ticks = 0;
                            return Status.RUNNING;
                        }
                    }
                    if (ticks > 90) {
                        b.debug("жемчуг не попал в дракона");
                        b.holdItem(Items.ENDER_PEARL); // changing the item cancels the draw without shooting
                        attempts++;
                        state = 3;
                        wait = 40;
                    }
                    return Status.RUNNING;
                }
                default: { // check the result
                    ticks++;
                    if (ticks < 14) return Status.RUNNING;
                    if (d == null || d.getHealth() <= 0) return Status.DONE;
                    attempts++;
                    b.debug("дракон жив (попытка " + attempts + ")");
                    if (attempts >= 3) {
                        useFallback = true;
                    } else {
                        state = 3;
                        wait = 40;
                    }
                    return Status.RUNNING;
                }
            }
        }

        /** Picks a landing point for the return pearl: on the island, far from the dragon. */
        private boolean pickFarTarget(Bot b, EntityDragon d) {
            net.minecraft.client.entity.EntityPlayerSP p = b.mc.player;
            Vec3d eye = p.getPositionEyes(1.0F);
            double bestScore = -1;
            Vec3d best = null;
            for (int a = 0; a < 360; a += 20) {
                double rad = Math.toRadians(a);
                int x = (int) Math.round(p.posX + Math.cos(rad) * farDist);
                int z = (int) Math.round(p.posZ + Math.sin(rad) * farDist);
                if (!b.mc.world.isBlockLoaded(new BlockPos(x, 64, z))) continue;
                int h = b.mc.world.getHeight(new BlockPos(x, 0, z));
                if (h < 40) continue; // not island ground (void)
                Vec3d t = new Vec3d(x + 0.5, h - 0.5, z + 0.5);
                double[] sol = Ballistics.solve(eye, t);
                if (sol[3] > 2.0) continue;
                double score = t.distanceTo(new Vec3d(d.posX, d.posY, d.posZ));
                if (score > bestScore) {
                    bestScore = score;
                    best = t;
                }
            }
            farTarget = best;
            return best != null;
        }
    }
}
