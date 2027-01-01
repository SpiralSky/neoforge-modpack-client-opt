package dev.spiral.opt;

import net.irisshaders.iris.pipeline.WorldRenderingPhase;

public final class PhaseTable {
    private static final String[] NORMAL=IrisPhaseLabels.buildLabels(WorldRenderingPhase.values(),false);
    private static final String[] SHADOW=IrisPhaseLabels.buildLabels(WorldRenderingPhase.values(),true);
    public static String normal(WorldRenderingPhase phase) { return NORMAL[phase.ordinal()]; }
    public static String shadow(WorldRenderingPhase phase) { return SHADOW[phase.ordinal()]; }
}
