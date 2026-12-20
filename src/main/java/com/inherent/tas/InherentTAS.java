package com.inherent.tas;

import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

/**
 * InherentTAS - Tool Assisted Speedrun mod (client side, singleplayer).
 * Put the jar into the mods folder, open a world, the mod analyzes the seed
 * and, if the seed is suitable, starts the timer and plays the run by itself.
 */
@Mod(modid = InherentTAS.MODID, name = "InherentTAS", version = "1.0.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.12.2]")
public class InherentTAS {
    public static final String MODID = "inherenttas";

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(new EventHandler());
        ClientRegistry.registerKeyBinding(EventHandler.STOP_KEY);
        ClientCommandHandler.instance.registerCommand(new TasCommand());
    }
}
