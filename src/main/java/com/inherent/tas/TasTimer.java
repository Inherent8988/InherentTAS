package com.inherent.tas;

public class TasTimer {
    private boolean running;
    private long startNs;
    private long endNs;

    public void start() {
        running = true;
        startNs = System.nanoTime();
        endNs = 0;
    }

    public void stop() {
        if (running) {
            running = false;
            endNs = System.nanoTime();
        }
    }

    public void reset() {
        running = false;
        startNs = 0;
        endNs = 0;
    }

    public boolean isRunning() {
        return running;
    }

    public long elapsedMs() {
        if (startNs == 0) return 0;
        long end = running ? System.nanoTime() : endNs;
        return (end - startNs) / 1_000_000L;
    }

    public String format() {
        long ms = elapsedMs();
        long min = ms / 60000;
        long sec = (ms / 1000) % 60;
        long milli = ms % 1000;
        return String.format("%02d:%02d.%03d", min, sec, milli);
    }
}
