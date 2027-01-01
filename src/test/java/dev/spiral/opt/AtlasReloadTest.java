package dev.spiral.opt;

import java.util.concurrent.CompletableFuture;
import org.junit.Test;
import static org.junit.Assert.*;

public class AtlasReloadTest {
    @Test public void deferThroughLastCompletion() {
        assertFalse(AtlasReload.busy());
        var first=new CompletableFuture<Void>();
        var second=new CompletableFuture<Void>();
        AtlasReload.track(first);
        AtlasReload.track(second);
        first.complete(null);
        assertTrue(AtlasReload.busy());
        second.completeExceptionally(new IllegalStateException());
        assertFalse(AtlasReload.busy());
        AtlasReload.track(first);
        assertFalse(AtlasReload.busy());
    }
}
