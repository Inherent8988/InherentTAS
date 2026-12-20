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
        return "/tas <analyze|force|stop|status|mode fast|mode full|distance N|set <параметр> <число>|debug on|debug off|auto on|auto off>";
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
            case "mode":
                Tas.fastMode = args.length < 2 || !args[1].equalsIgnoreCase("full");
                Chat.say("Режим: " + (Tas.fastMode ? "быстрый (копаю к порталу)" : "полный (с нуля)"));
                break;
            case "distance":
                if (args.length >= 2) {
                    try {
                        int n = Integer.parseInt(args[1]);
                        if (Tas.fastMode) Tas.fastDistance = n; else Tas.fullDistance = n;
                        Chat.say("Максимум до крепости: " + n + " блоков");
                    } catch (NumberFormatException e) {
                        Chat.bad("Нужно число, например /tas distance 150");
                    }
                }
                break;
            case "set":
                if (args.length >= 3) {
                    try {
                        double v = Double.parseDouble(args[2]);
                        String n = args[1].toLowerCase();
                        if (n.equals("releasedist")) com.inherent.tas.bot.Tasks.PearlArrowKill.releaseDist = v;
                        else if (n.equals("lead")) com.inherent.tas.bot.Tasks.PearlArrowKill.leadScale = v;
                        else if (n.equals("fardist")) com.inherent.tas.bot.Tasks.PearlArrowKill.farDist = (int) v;
                        else {
                            Chat.bad("Параметры: releasedist, lead, fardist");
                            break;
                        }
                        Chat.say(n + " = " + v);
                    } catch (NumberFormatException e) {
                        Chat.bad("Нужно число, например /tas set lead 1.2");
                    }
                } else {
                    Chat.say("/tas set releasedist 4.5 | lead 1.0 | fardist 35");
                }
                break;
            case "debug":
                com.inherent.tas.bot.Bot.debugOn = args.length < 2 || !args[1].equalsIgnoreCase("off");
                Chat.say("Подробные сообщения бота: " + (com.inherent.tas.bot.Bot.debugOn ? "вкл" : "выкл"));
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
