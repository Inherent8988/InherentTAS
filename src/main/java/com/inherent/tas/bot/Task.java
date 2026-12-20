package com.inherent.tas.bot;

/** One step of the run plan. */
public abstract class Task {
    public enum Status { RUNNING, DONE, FAILED }

    public int attempts;
    public String failMessage = "";

    public abstract String name();

    /** Called before the first tick and again before every retry. */
    public void start(Bot b) {}

    public abstract Status tick(Bot b);
}
