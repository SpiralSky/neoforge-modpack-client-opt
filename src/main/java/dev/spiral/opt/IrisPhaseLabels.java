package dev.spiral.opt;

import java.util.Locale;

/**
 * Precomputed debug group label tables for IrisRenderingPipeline.setPhase().
 * Eliminates 3-4 String allocations per render phase transition
 * (toLowerCase, replace, StringUtils.capitalize, and "Shadow " concat).
 */
public final class IrisPhaseLabels {
    private IrisPhaseLabels() {}

    public static String[] buildLabels(Enum<?>[] values, boolean shadow) {
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = format(values[i].name(), shadow);
        }
        return labels;
    }

    /** Exact parity with StringUtils.capitalize(phase.name().toLowerCase(Locale.ROOT).replace("_", " ")). */
    public static String format(String enumName, boolean shadow) {
        String base = enumName.toLowerCase(Locale.ROOT).replace('_', ' ');
        String cap;
        if (base.isEmpty()) {
            cap = base;
        } else {
            char first = base.charAt(0);
            char upper = Character.toTitleCase(first);
            cap = (first == upper) ? base : (upper + base.substring(1));
        }
        return shadow ? ("Shadow " + cap) : cap;
    }

}
