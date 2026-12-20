package com.inherent.tas.bot;

import com.inherent.tas.Chat;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityMob;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** The player-controlling bot: runs the plan task by task, fights, eats, never gets stuck for long. */
public class Bot {
    public final Minecraft mc = Minecraft.getMinecraft();
    public final Navigator nav = new Navigator(this);
    public final Miner miner = new Miner(this);
    public final Crafter crafter = new Crafter(this);

    private final ArrayDeque<Task> queue = new ArrayDeque<>();
    private Task current;
    private boolean running;
    private boolean finished;
    private boolean failed;
    private String failReason = "";
    private String status = "";
    private boolean eating;
    private int tickCounter;
    private int lastDim = Integer.MIN_VALUE;
    private String lastDebug = "";
    private int lastDebugTick = -1000;

    /** Print what the bot is doing into the chat (helps to find where it gets stuck). */
    public static boolean debugOn = true;

    // ------------------------------------------------------------------ control

    /** @param portal position of the stronghold portal for the fast route, or null for the full route */
    public void start(BlockPos portal) {
        stop();
        queue.clear();
        queue.addAll(portal != null ? Tasks.fastPlan(portal) : Tasks.plan());
        current = null;
        finished = false;
        failed = false;
        failReason = "";
        running = true;
    }

    public void stop() {
        running = false;
        current = null;
        nav.cancel();
        miner.reset();
        crafter.clear();
        if (mc.player != null && mc.currentScreen != null) mc.player.closeScreen();
        releaseAll();
    }

    public boolean isFinished() {
        return finished;
    }

    public boolean isFailed() {
        return failed;
    }

    public String failReason() {
        return failReason;
    }

    public String status() {
        return status;
    }

    public void debug(String text) {
        if (!debugOn) return;
        if (text.equals(lastDebug) && tickCounter - lastDebugTick < 60) return;
        lastDebug = text;
        lastDebugTick = tickCounter;
        Chat.say("\u00a77" + text);
    }

    private void fail(String reason) {
        failed = true;
        failReason = reason;
        stop();
    }

    public void tick() {
        if (!running) return;
        EntityPlayerSP p = mc.player;
        if (p == null || mc.world == null) return;
        if (!p.isEntityAlive()) {
            fail("бот погиб");
            p.respawnPlayer();
            return;
        }

        tickCounter++;
        if (lastDim != p.dimension) {
            // changed dimension: forget the old path / window
            if (lastDim != Integer.MIN_VALUE) {
                nav.cancel();
                miner.reset();
                crafter.clear();
            }
            lastDim = p.dimension;
        }
        releaseAll();
        crafter.tick();
        if (p.isInWater() || p.isInLava()) press(mc.gameSettings.keyBindJump);
        if (survival()) {
            status = "бой / еда";
            return;
        }

        if (current == null) {
            current = queue.poll();
            if (current == null) {
                finished = true;
                running = false;
                releaseAll();
                return;
            }
            current.start(this);
            debug("шаг: " + current.name());
        }
        status = current.name();
        Task.Status s = current.tick(this);
        if (s == Task.Status.DONE) {
            current = null;
        } else if (s == Task.Status.FAILED) {
            current.attempts++;
            if (current.attempts < 3) {
                Chat.say("Шаг «" + current.name() + "» не вышел (" + current.failMessage + "), пробую ещё раз");
                nav.cancel();
                miner.reset();
                crafter.clear();
                if (mc.currentScreen != null) p.closeScreen();
                current.start(this);
            } else {
                String why = current.name() + ": " + current.failMessage;
                fail(why);
            }
        }
    }

    // ------------------------------------------------------------------ keys / looking

    public static net.minecraft.world.World world() {
        return Minecraft.getMinecraft().world;
    }

    public void press(KeyBinding k) {
        KeyBinding.setKeyBindState(k.getKeyCode(), true);
    }

    public void releaseAll() {
        GameSettings g = mc.gameSettings;
        KeyBinding[] keys = {g.keyBindForward, g.keyBindBack, g.keyBindLeft, g.keyBindRight,
                g.keyBindJump, g.keyBindSneak, g.keyBindSprint, g.keyBindAttack, g.keyBindUseItem};
        for (KeyBinding k : keys) KeyBinding.setKeyBindState(k.getKeyCode(), false);
    }

    public void lookAt(Vec3d t) {
        EntityPlayerSP p = mc.player;
        Vec3d eye = p.getPositionEyes(1.0F);
        double dx = t.x - eye.x;
        double dy = t.y - eye.y;
        double dz = t.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        p.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        p.rotationPitch = (float) -Math.toDegrees(Math.atan2(dy, h));
    }

    // ------------------------------------------------------------------ world helpers

    public BlockPos feet() {
        EntityPlayerSP p = mc.player;
        return new BlockPos(Math.floor(p.posX), Math.floor(p.posY + 0.001), Math.floor(p.posZ));
    }

    public static boolean reachFrom(BlockPos feet, BlockPos target) {
        double ex = feet.getX() + 0.5;
        double ey = feet.getY() + 1.62;
        double ez = feet.getZ() + 0.5;
        double dx = target.getX() + 0.5 - ex;
        double dy = target.getY() + 0.5 - ey;
        double dz = target.getZ() + 0.5 - ez;
        return dx * dx + dy * dy + dz * dz <= 4.2 * 4.2;
    }

    public boolean canReach(BlockPos target) {
        Vec3d eye = mc.player.getPositionEyes(1.0F);
        double dx = target.getX() + 0.5 - eye.x;
        double dy = target.getY() + 0.5 - eye.y;
        double dz = target.getZ() + 0.5 - eye.z;
        return dx * dx + dy * dy + dz * dz <= 4.4 * 4.4;
    }

    public int count(Predicate<ItemStack> pred) {
        int n = 0;
        InventoryPlayer inv = mc.player.inventory;
        for (int i = 0; i < inv.mainInventory.size(); i++) {
            ItemStack s = inv.mainInventory.get(i);
            if (!s.isEmpty() && pred.test(s)) n += s.getCount();
        }
        return n;
    }

    /** Nearest block matching the predicate inside a cube (the bot "sees" every loaded block). */
    public BlockPos findBlock(Predicate<IBlockState> pred, int radius, Set<BlockPos> exclude) {
        BlockPos c = feet();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        int y0 = Math.max(1, c.getY() - radius);
        int y1 = Math.min(250, c.getY() + radius);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = c.getX() - radius; x <= c.getX() + radius; x++) {
            for (int z = c.getZ() - radius; z <= c.getZ() + radius; z++) {
                for (int y = y0; y <= y1; y++) {
                    m.setPos(x, y, z);
                    IBlockState s = mc.world.getBlockState(m);
                    if (!pred.test(s)) continue;
                    double dx = x - c.getX();
                    double dy = (y - c.getY()) * 1.5;
                    double dz = z - c.getZ();
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d < bestD && (exclude == null || !exclude.contains(m))) {
                        bestD = d;
                        best = m.toImmutable();
                    }
                }
            }
        }
        return best;
    }

    public EntityItem nearestItem(double radius) {
        EntityPlayerSP p = mc.player;
        List<EntityItem> items = mc.world.getEntitiesWithinAABB(EntityItem.class,
                p.getEntityBoundingBox().grow(radius, radius, radius));
        EntityItem best = null;
        double bd = Double.MAX_VALUE;
        for (EntityItem it : items) {
            if (it.isDead) continue;
            double d = p.getDistanceSq(it);
            if (d < bd) {
                bd = d;
                best = it;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ inventory helpers

    /** Makes sure an item matching the predicate is in the hotbar; returns the hotbar index or -1. */
    public int ensureHotbar(Predicate<ItemStack> pred) {
        InventoryPlayer inv = mc.player.inventory;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && pred.test(s)) return i;
        }
        for (int i = 9; i < 36; i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && pred.test(s)) {
                mc.playerController.windowClick(0, i, 8, ClickType.SWAP, mc.player);
                return 8;
            }
        }
        return -1;
    }

    public void selectBestTool(IBlockState state) {
        InventoryPlayer inv = mc.player.inventory;
        boolean needsTool = !state.getMaterial().isToolNotRequired();
        float bestScore = -1;
        int best = -2;
        for (int i = -1; i < 36; i++) {
            ItemStack s = i < 0 ? ItemStack.EMPTY : inv.getStackInSlot(i);
            float speed = s.isEmpty() ? 1.0F : s.getDestroySpeed(state);
            boolean ok = !needsTool || (!s.isEmpty() && s.canHarvestBlock(state));
            float score = speed + (needsTool && ok ? 1000F : 0F);
            if (score > bestScore + 0.01F) {
                bestScore = score;
                best = i;
            }
        }
        if (best >= 0) holdInventorySlot(best);
    }

    private void holdInventorySlot(int idx) {
        InventoryPlayer inv = mc.player.inventory;
        if (idx < 9) {
            inv.currentItem = idx;
        } else {
            mc.playerController.windowClick(0, idx, 8, ClickType.SWAP, mc.player);
            inv.currentItem = 8;
        }
    }

    private void selectWeapon() {
        InventoryPlayer inv = mc.player.inventory;
        float bestDmg = 0;
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && s.getItem() instanceof ItemSword) {
                float d = ((ItemSword) s.getItem()).getAttackDamage();
                if (d > bestDmg) {
                    bestDmg = d;
                    best = i;
                }
            }
        }
        if (best >= 0) holdInventorySlot(best);
    }

    // ------------------------------------------------------------------ survival

    /** @return true if survival took control this tick (fight or eat). */
    private boolean survival() {
        EntityPlayerSP p = mc.player;

        EntityMob target = null;
        double bd = 6.0 * 6.0;
        List<EntityMob> mobs = mc.world.getEntitiesWithinAABB(EntityMob.class,
                p.getEntityBoundingBox().grow(6, 3, 6));
        for (EntityMob m : mobs) {
            if (m.isDead || m.getHealth() <= 0) continue;
            if (m instanceof EntityEnderman || m instanceof EntityPigZombie) continue;
            double d = p.getDistanceSq(m);
            if (d < bd) {
                bd = d;
                target = m;
            }
        }
        if (target != null) {
            fight(target);
            return true;
        }

        int food = p.getFoodStats().getFoodLevel();
        if (food < 14 || (eating && food < 20)) {
            int hb = ensureHotbar(new Predicate<ItemStack>() {
                @Override
                public boolean test(ItemStack s) {
                    return s.getItem() instanceof ItemFood;
                }
            });
            if (hb >= 0) {
                eating = true;
                p.inventory.currentItem = hb;
                press(mc.gameSettings.keyBindUseItem);
                return true;
            }
        }
        eating = false;
        return false;
    }

    private void fight(EntityMob m) {
        EntityPlayerSP p = mc.player;
        nav.cancel();
        miner.reset();
        selectWeapon();
        lookAt(new Vec3d(m.posX, m.posY + m.height * 0.6, m.posZ));
        double d = p.getDistance(m);
        if (m instanceof EntityCreeper && d < 3.0) {
            press(mc.gameSettings.keyBindBack);
        } else if (d > 2.6) {
            press(mc.gameSettings.keyBindForward);
            press(mc.gameSettings.keyBindSprint);
            if (p.collidedHorizontally && p.onGround) press(mc.gameSettings.keyBindJump);
        }
        if (d <= 3.0 && p.getCooledAttackStrength(0.5F) >= 1.0F) {
            mc.playerController.attackEntity(p, m);
            p.swingArm(EnumHand.MAIN_HAND);
            p.resetCooldown();
        }
    }

    // ------------------------------------------------------------------ placing / using blocks

    /** Places a block (that is in the inventory) on the ground next to the player. */
    public boolean placeNearby(final Block block) {
        final Item item = Item.getItemFromBlock(block);
        int hb = ensureHotbar(new Predicate<ItemStack>() {
            @Override
            public boolean test(ItemStack s) {
                return s.getItem() == item;
            }
        });
        if (hb < 0) return false;
        mc.player.inventory.currentItem = hb;
        BlockPos feet = feet();
        for (int dist = 1; dist <= 2; dist++) {
            for (EnumFacing f : EnumFacing.HORIZONTALS) {
                BlockPos q = feet.offset(f, dist);
                if (!Pathfinder.passable(mc.world, q) || !Pathfinder.passable(mc.world, q.up())) continue;
                if (!Pathfinder.solidFloor(mc.world, q.down())) continue;
                Vec3d hit = new Vec3d(q.getX() + 0.5, q.getY(), q.getZ() + 0.5);
                lookAt(hit);
                mc.playerController.processRightClickBlock(mc.player, mc.world, q.down(),
                        EnumFacing.UP, hit, EnumHand.MAIN_HAND);
                mc.player.swingArm(EnumHand.MAIN_HAND);
                return true;
            }
        }
        return false;
    }

    /** Puts the first item of the given kind into the hand. */
    public boolean holdItem(final Item item) {
        int hb = ensureHotbar(new Predicate<ItemStack>() {
            @Override
            public boolean test(ItemStack s) {
                return s.getItem() == item;
            }
        });
        if (hb < 0) return false;
        mc.player.inventory.currentItem = hb;
        return true;
    }

    /** Uses the held item once (throws a pearl, etc.). */
    public void useHeldOnce() {
        mc.playerController.processRightClick(mc.player, mc.world, EnumHand.MAIN_HAND);
        mc.player.swingArm(EnumHand.MAIN_HAND);
    }

    public void rightClickBlock(BlockPos pos) {
        Vec3d hit = new Vec3d(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
        lookAt(new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        mc.playerController.processRightClickBlock(mc.player, mc.world, pos,
                EnumFacing.UP, hit, EnumHand.MAIN_HAND);
        mc.player.swingArm(EnumHand.MAIN_HAND);
    }
}
