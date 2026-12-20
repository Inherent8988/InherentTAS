package com.inherent.tas.bot;

import net.minecraft.block.material.Material;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.function.Predicate;

/**
 * Follows paths from the Pathfinder: walks, jumps, digs, replans when something blocks the way
 * and detects when the bot is stuck.
 */
public class Navigator {
    public enum Status { IDLE, MOVING, ARRIVED, FAILED }

    private final Bot bot;
    private Object key;
    private Predicate<BlockPos> goal;
    private List<Pathfinder.Node> path;
    private int idx;
    private int replans;
    private Vec3d lastPos;
    private int stuckTicks;
    private int stuckStrikes;
    private boolean wiggle;
    private BlockPos hint;
    private boolean shaft;

    public Navigator(Bot bot) {
        this.bot = bot;
    }

    public Object key() {
        return key;
    }

    public void setGoal(Object key, Predicate<BlockPos> goal) {
        setGoal(key, goal, null, false);
    }

    /** Goal with a direction hint (fast weighted A*) and optional "dig a shaft down" mode. */
    public void setGoal(Object key, Predicate<BlockPos> goal, BlockPos hint, boolean shaft) {
        this.hint = hint;
        this.shaft = shaft;
        this.key = key;
        this.goal = goal;
        this.path = null;
        this.idx = 0;
        this.replans = 0;
        this.stuckTicks = 0;
        this.stuckStrikes = 0;
        this.lastPos = null;
    }

    public void cancel() {
        key = null;
        goal = null;
        path = null;
        idx = 0;
    }

    public Status tick() {
        if (goal == null) return Status.IDLE;
        EntityPlayerSP p = bot.mc.player;
        World w = bot.mc.world;
        BlockPos feet = bot.feet();

        if (goal.test(feet) && (p.onGround || p.isInWater())) {
            return Status.ARRIVED;
        }
        if (path == null || idx >= path.size()) {
            if (!p.onGround && !p.isInWater()) {
                return Status.MOVING; // wait until we land
            }
            path = Pathfinder.find(w, feet, goal, hint != null ? 25000 : 6000,
                    hint, hint != null ? 6.0 : 0.0, shaft);
            idx = 1;
            bot.debug(path == null ? "путь не найден из " + feet.getX() + " " + feet.getY() + " " + feet.getZ()
                    : "путь найден: " + path.size() + " шагов");
            stuckTicks = 0;
            lastPos = null;
            if (path == null) {
                replans++;
                return replans >= 3 ? Status.FAILED : Status.MOVING;
            }
            if (path.size() <= 1) {
                path = null;
                replans++;
                return replans >= 3 ? Status.FAILED : Status.MOVING;
            }
        }
        return follow(p, w);
    }

    private Status follow(EntityPlayerSP p, World w) {
        Pathfinder.Node n = path.get(idx);
        double dx = n.pos.getX() + 0.5 - p.posX;
        double dz = n.pos.getZ() + 0.5 - p.posZ;
        double hd = Math.sqrt(dx * dx + dz * dz);
        double dy = p.posY - n.pos.getY();
        Vec3d here = new Vec3d(p.posX, p.posY, p.posZ);

        // 1. remove blocks that are in the way
        for (BlockPos bp : n.breaks) {
            if (w.getBlockState(bp).getMaterial() == Material.AIR) continue;
            if (w.getBlockState(bp).getMaterial().isLiquid()) {
                path = null;
                return Status.MOVING;
            }
            if (!Pathfinder.passable(w, bp)) {
                bot.miner.mine(bp);
                stuckTicks = 0;
                lastPos = here;
                return Status.MOVING;
            }
        }
        bot.miner.reset();

        // 2. the next cell must be free now, otherwise plan again
        if (!Pathfinder.passable(w, n.pos) || !Pathfinder.passable(w, n.pos.up())) {
            path = null;
            replans++;
            return replans >= 6 ? Status.FAILED : Status.MOVING;
        }

        // 3. reached this node?
        if (hd < 0.3 && dy < 0.55 && dy > -0.55) {
            idx++;
            stuckTicks = 0;
            stuckStrikes = 0;
            lastPos = here;
            return Status.MOVING;
        }

        // 4. move toward the node
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        p.rotationYaw = yaw;
        p.rotationPitch += (12.0F - p.rotationPitch) * 0.3F;
        if (hd > 0.15) {
            bot.press(bot.mc.gameSettings.keyBindForward);
            if (hd > 1.5 && n.breaks.isEmpty() && p.getFoodStats().getFoodLevel() > 6) {
                bot.press(bot.mc.gameSettings.keyBindSprint);
            }
        }
        boolean needUp = n.pos.getY() > Math.floor(p.posY + 0.01);
        if (p.onGround && (needUp || wiggle || (p.collidedHorizontally && n.pos.getY() >= Math.floor(p.posY + 0.01)))) {
            bot.press(bot.mc.gameSettings.keyBindJump);
        }
        wiggle = false;

        // 5. stuck detection
        stuckTicks++;
        if (lastPos == null) lastPos = here;
        if (stuckTicks >= 40) {
            if (here.distanceTo(lastPos) < 0.4) {
                stuckStrikes++;
                if (stuckStrikes >= 2) {
                    path = null;
                    stuckStrikes = 0;
                    replans++;
                    if (replans >= 6) return Status.FAILED;
                } else {
                    wiggle = true;
                }
            } else {
                stuckStrikes = 0;
            }
            lastPos = here;
            stuckTicks = 0;
        }
        return Status.MOVING;
    }
}
