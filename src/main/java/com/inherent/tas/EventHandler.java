package com.inherent.tas;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

public class EventHandler {
    public static final KeyBinding STOP_KEY = new KeyBinding("Остановить TAS", Keyboard.KEY_K, "InherentTAS");

    private int joinDelay = -1;
    private Object lastWorld;
    private int nullTicks;

    @SubscribeEvent
    public void onJoin(EntityJoinWorldEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        // a respawn after death creates a new player in the same world: do not restart the analysis then
        if (e.getWorld().isRemote && mc.player != null && e.getEntity() == mc.player && mc.world != lastWorld) {
            lastWorld = mc.world;
            // the bot goes through the portal into the End: that is a new world object, do not stop the run
            if (Tas.state == Tas.State.RUNNING && mc.getIntegratedServer() != null) return;
            Tas.reset();
            joinDelay = 60;
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null) {
            // loading screens between dimensions can briefly have no player: only reset after a while
            if (++nullTicks > 100) {
                Tas.reset();
                joinDelay = -1;
                lastWorld = null;
            }
            return;
        }
        nullTicks = 0;
        if (joinDelay > 0) {
            joinDelay--;
            if (joinDelay == 0) {
                joinDelay = -1;
                if (Tas.autoAnalyze) Tas.beginAnalysis();
            }
        }
        if (STOP_KEY.isPressed()) {
            Tas.stop(true);
        }
        Tas.tick();
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post e) {
        if (e.getType() != RenderGameOverlayEvent.ElementType.ALL) return;
        if (Tas.state == Tas.State.IDLE) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.showDebugInfo) return;
        mc.fontRenderer.drawStringWithShadow("\u00a7bInherentTAS", 4, 4, 0xFFFFFF);
        mc.fontRenderer.drawStringWithShadow("\u00a7f" + Tas.timer.format(), 4, 15, 0xFFFFFF);
        String st = Tas.statusLine();
        if (!st.isEmpty()) {
            mc.fontRenderer.drawStringWithShadow("\u00a77" + st, 4, 26, 0xFFFFFF);
        }
    }
}
