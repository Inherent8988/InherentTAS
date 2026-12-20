package com.inherent.tas;

import net.minecraft.client.Minecraft;
import net.minecraft.util.text.TextComponentString;

public final class Chat {
    private Chat() {}

    public static void say(String text) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player != null) {
            mc.player.sendMessage(new TextComponentString("\u00a7b[TAS]\u00a7r " + text));
        }
    }

    public static void good(String text) {
        say("\u00a7a" + text);
    }

    public static void bad(String text) {
        say("\u00a7c" + text);
    }
}
