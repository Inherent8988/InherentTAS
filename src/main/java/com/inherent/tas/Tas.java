package com.inherent.tas;

import com.inherent.tas.bot.Bot;
import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;

/** Main controller: analysis -> timer -> bot. */
public final class Tas {
    public enum State { IDLE, ANALYZING, RUNNING, REJECTED, FINISHED, STOPPED }

    public static State state = State.IDLE;
    public static SeedAnalyzer analyzer;
    public static SeedAnalyzer.Result lastResult;
    public static final TasTimer timer = new TasTimer();
    public static final Bot bot = new Bot();

    /** Analyze the seed automatically when a world is opened. */
    public static boolean autoAnalyze = true;
    /** Start the run automatically when the seed is suitable. */
    public static boolean autoStart = true;
    /** Fast route (dig to the stronghold portal) instead of the full from-scratch route. */
    public static boolean fastMode = true;
    /** Maximum distance spawn -> stronghold for the fast route. */
    public static int fastDistance = 150;
    /** Maximum distance spawn -> stronghold for the full route. */
    public static int fullDistance = 1800;

    private Tas() {}

    public static void reset() {
        if (state == State.IDLE) return;
        bot.stop();
        timer.reset();
        analyzer = null;
        state = State.IDLE;
    }

    public static void beginAnalysis() {
        Minecraft mc = Minecraft.getMinecraft();
        IntegratedServer server = mc.getIntegratedServer();
        if (server == null) {
            Chat.bad("Мод работает только в одиночной игре.");
            return;
        }
        bot.stop();
        timer.reset();
        state = State.ANALYZING;
        analyzer = new SeedAnalyzer(server, fastMode ? fastDistance : fullDistance);
        Chat.say("Анализирую сид... (крепость не дальше " + (fastMode ? fastDistance : fullDistance)
                + " блоков, портал 12/12). Режим: " + (fastMode ? "быстрый" : "полный"));
    }

    /** Skips the analysis (command /tas force). */
    public static void forceStart() {
        bot.stop();
        startRun(null);
    }

    public static void stop(boolean message) {
        if (state == State.RUNNING) {
            bot.stop();
            timer.stop();
            state = State.STOPPED;
            if (message) Chat.say("Остановлено. Время: " + timer.format());
        } else if (state == State.ANALYZING) {
            analyzer = null;
            state = State.IDLE;
            if (message) Chat.say("Анализ отменён.");
        }
    }

    private static void startRun(net.minecraft.util.math.BlockPos portal) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        timer.start();
        state = State.RUNNING;
        bot.start(portal);
        Chat.good("Старт! Таймер запущен. Остановить: клавиша K или /tas stop");
    }

    public static void tick() {
        if (state == State.ANALYZING && analyzer != null) {
            analyzer.tick();
            SeedAnalyzer.Result r = analyzer.getResult();
            if (r != null) {
                lastResult = r;
                analyzer = null;
                report(r);
                if (r.ok) {
                    if (autoStart) {
                        startRun(fastMode ? r.portal : null);
                    } else {
                        state = State.IDLE;
                        Chat.say("Сид подходит. Запуск: /tas force");
                    }
                } else {
                    state = State.REJECTED;
                }
            }
        } else if (state == State.RUNNING) {
            bot.tick();
            if (bot.isFinished()) {
                timer.stop();
                state = State.FINISHED;
                Chat.good("Бот закончил реализованную часть прохождения за " + timer.format());
            } else if (bot.isFailed()) {
                timer.stop();
                state = State.STOPPED;
                Chat.bad("Бот остановился: " + bot.failReason() + " (время " + timer.format() + ")");
            }
        }
    }

    private static void report(SeedAnalyzer.Result r) {
        if (r.ok) {
            Chat.good("Сид подходит: " + r.reason);
            if (r.portal != null) {
                Chat.say("Сид: " + r.seed + ", портал около X=" + r.portal.getX()
                        + " Y=" + r.portal.getY() + " Z=" + r.portal.getZ());
            }
        } else {
            Chat.bad("Сид не подходит: " + r.reason);
            if (r.stronghold != null) {
                Chat.say("Ближайшая крепость около X=" + r.stronghold.getX()
                        + " Z=" + r.stronghold.getZ() + " (" + (int) r.distance + " блоков)");
            }
        }
    }

    public static String statusLine() {
        switch (state) {
            case ANALYZING:
                return "Анализ сида...";
            case RUNNING:
                return bot.status();
            case REJECTED:
                return "Сид не подходит";
            case FINISHED:
                return "Готово";
            case STOPPED:
                return "Остановлено";
            default:
                return "";
        }
    }
}
