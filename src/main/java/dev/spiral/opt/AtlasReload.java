package dev.spiral.opt;

import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

/** Register at createReload return, before the render thread can tick
 * the atlas again. A pending upload belongs to the mod until it runs. */
public final class AtlasReload {
    public static long deferred, allowed;
    private static final AtomicInteger pending=new AtomicInteger();
    public static void track(CompletionStage<?> reload) {
        pending.incrementAndGet();
        reload.whenComplete((value,error)->pending.decrementAndGet());
    }
    public static boolean busy() { return pending.get()!=0; }
}
