package com.inherent.tas.bot;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Breaks one block at a time, picking the best tool. Call mine() every tick. */
public class Miner {
    private final Bot bot;
    private BlockPos current;
    private int ticks;

    public Miner(Bot bot) {
        this.bot = bot;
    }

    public int ticks() {
        return ticks;
    }

    public void reset() {
        current = null;
        ticks = 0;
    }

    /** @return true when the block is gone. */
    public boolean mine(BlockPos pos) {
        IBlockState st = bot.mc.world.getBlockState(pos);
        if (st.getMaterial() == Material.AIR) {
            reset();
            return true;
        }
        if (!pos.equals(current)) {
            current = pos;
            ticks = 0;
            bot.debug("ломаю " + st.getBlock().getLocalizedName() + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
        }
        ticks++;
        bot.selectBestTool(st);
        Vec3d center = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        bot.lookAt(center);
        Vec3d eye = bot.mc.player.getPositionEyes(1.0F);
        Vec3d d = eye.subtract(center);
        EnumFacing face = EnumFacing.getFacingFromVector((float) d.x, (float) d.y, (float) d.z);
        bot.mc.playerController.onPlayerDamageBlock(pos, face);
        bot.mc.player.swingArm(EnumHand.MAIN_HAND);
        return false;
    }
}
