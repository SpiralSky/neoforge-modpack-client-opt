package dev.spiral.probe;

final class PlayGate {
    static boolean playable(boolean level, boolean player, boolean screen, boolean overlay, boolean paused) {
        return level && player && !screen && !overlay && !paused;
    }
}
