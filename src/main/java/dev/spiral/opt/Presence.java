package dev.spiral.opt;

/** A level owns the mask. Only classification by Java class survives a level change. */
public final class Presence {
    public static final int MAHOU = 1, VEHICLE = 2, LUCAS = 4;
    private static final ClassValue<Integer> KINDS = new ClassValue<>() {
        @Override protected Integer computeValue(Class<?> type) {
            int result = 0;
            for (var c = type; c != null; c = c.getSuperclass()) result |= classify(c.getName());
            return result;
        }
    };

    static int classify(String name) {
        if (name.startsWith("stepsword.mahoutsukai.entity.")) return MAHOU;
        if (name.equals("com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity")) return VEHICLE;
        if (name.equals("nl.smartstreamlabs.sbwdroneconfig.LucasDroneEntity")) return LUCAS;
        return 0;
    }

    // No lifecycle hooks. Recheck membership even between passes of the same frame.
    public static boolean noMahou(Iterable<?> entities) {
        for (Object entity : entities) {
            if (entity == null || (KINDS.get(entity.getClass()) & MAHOU) != 0) return false;
        }
        return true;
    }

    private int mask = -1;
    public void invalidate() { mask = -1; }
    public boolean empty(Iterable<?> entities, int kinds) {
        if (mask == -1) {
            int next = 0;
            for (Object entity : entities) {
                if (entity == null) return false;
                next |= KINDS.get(entity.getClass());
            }
            mask = next;
        }
        return (mask & kinds) == 0;
    }
}
