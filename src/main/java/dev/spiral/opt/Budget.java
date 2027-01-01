package dev.spiral.opt;

/** Hysteresis avoids switching visibility on every slow frame. */
public final class Budget {
    public static final Budget CLIENT = new Budget();
    private int pressure;
    private boolean busy;

    public void frame(long ns) {
        if (ns <= 0 || ns > 250_000_000L) return;
        pressure = Math.clamp(pressure + (ns > 20_000_000L ? 1 : -1),0,30);
        if (pressure == 30) busy = true;
        if (pressure == 0) busy = false;
    }

    public boolean busy() { return busy; }

    // Distance to the projection of a trail inflated by its light radius.
    static double axis(double a, double b, double camera) {
        return Math.max(0,Math.max(Math.min(a,b)-15-camera,camera-(Math.max(a,b)+15)));
    }

    public boolean skip(double distanceSquared, int range, boolean outside) {
        return distanceSquared > 32*32 && (outside || (busy && distanceSquared > range*range));
    }
}
