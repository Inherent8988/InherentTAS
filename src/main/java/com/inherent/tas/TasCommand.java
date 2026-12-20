package com.inherent.tas;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;

/** Client command: /tas analyze | force | stop | status | auto on/off */
public class TasCommand extends CommandBase {
    @Override
    public String getName() {
        return "tas";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/tas <analyze|force|stop|status|auto on|auto off>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        return true;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        String sub = args.length > 0 ? args[0].toLowerCase() : "status";
        switch (sub) {
            case "analyze":
                Tas.beginAnalysis();
                break;
            case "force":
                Tas.forceStart();
                break;
            case "stop":
                Tas.stop(true);
                break;
            case "auto":
                boolean on = args.length < 2 || !args[1].equalsIgnoreCase("off");
                Tas.autoAnalyze = on;
                Chat.say("Автоанализ при входе в мир: " + (on ? "включён" : "выключен"));
                break;
            default:
                Chat.say("Состояние: " + Tas.state + ", время " + Tas.timer.format());
                if (Tas.lastResult != null) {
                    Chat.say((Tas.lastResult.ok ? "Сид подходит: " : "Сид не подходит: ") + Tas.lastResult.reason);
                }
                Chat.say(getUsage(sender));
                break;
        }
    }
}
