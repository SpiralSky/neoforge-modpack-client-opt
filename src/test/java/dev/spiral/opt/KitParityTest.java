package dev.spiral.opt;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.joml.Matrix4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class KitParityTest {
    @Test public void reuseAndInvalidateAcrossCameras() throws Exception {
        var a=FrameVisibility.numbered(new Matrix4f());
        var b=FrameVisibility.numbered(new Matrix4f().translation(20,0,0));
        assertTrue(a.testSphere(0,0,0,1));
        assertFalse(b.testSphere(0,0,0,1));
        assertTrue(a.testSphere(0,0,0,1));
        var worker=Executors.newSingleThreadExecutor();
        try {
            assertTrue(worker.submit(() -> a.testSphere(0,0,0,1)).get());
            a.set(new Matrix4f().translation(20,0,0));
            assertFalse(worker.submit(() -> a.testSphere(0,0,0,1)).get());
            assertFalse(a.testSphere(0,0,0,1));
        } finally { worker.shutdownNow(); }
    }

    @Test public void platformOrderMatchesComparator() {
        for (var distances:List.of(List.of(Double.NaN,2.,2.),List.of(0.,-0.),List.of(3.,3.),List.<Double>of())) {
            var indices=java.util.stream.IntStream.range(0,distances.size()).boxed().toList();
            var expected=indices.stream().min(Comparator.comparingDouble(distances::get));
            var results=new ArrayList<Integer>();
            MtrFastPath.findClosePlatform(indices,0,5,i -> i,(i,p,r) -> true,(i,p) -> distances.get(i),results::add);
            assertEquals(expected.stream().toList(),results);
        }
    }

    @Test public void stationFirstMatchAndHoist() {
        var count=new AtomicInteger();
        for (var stations:List.of(List.<Integer>of(),List.of(1,4,5),List.of(2,1))) {
            count.set(0);
            var result=MtrFastPath.findStation(stations,3,x -> { count.incrementAndGet(); return x; },(x,p) -> x>p);
            assertEquals(stations.stream().filter(x -> x>3).findFirst().orElse(null),result);
            assertEquals(stations.isEmpty()?0:1,count.get());
        }
    }

    enum Phase { NONE, TERRAIN_CUTOUT_MIPPED, BLOCK_ENTITIES }
    @Test public void phaseLabels() {
        assertArrayEquals(new String[]{"None","Terrain cutout mipped","Block entities"},
                IrisPhaseLabels.buildLabels(Phase.values(),false));
        assertArrayEquals(new String[]{"Shadow None","Shadow Terrain cutout mipped","Shadow Block entities"},
                IrisPhaseLabels.buildLabels(Phase.values(),true));
    }

    @Test public void boundedDaemonRunsLatest() throws Exception {
        var started=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var finished=new CountDownLatch(1);
        var threads=new CopyOnWriteArrayList<Thread>();
        EmiSearchExecutor.submitLatest(() -> {
            threads.add(Thread.currentThread());
            started.countDown();
            try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        try {
            assertTrue(started.await(5,TimeUnit.SECONDS));
            for (int i=0;i<40;i++) EmiSearchExecutor.submitLatest(() -> threads.add(Thread.currentThread()));
            EmiSearchExecutor.submitLatest(() -> { threads.add(Thread.currentThread()); finished.countDown(); });
        } finally { release.countDown(); }
        assertTrue(finished.await(5,TimeUnit.SECONDS));
        assertEquals(2,threads.size());
        assertSame(threads.getFirst(),threads.getLast());
        assertTrue(threads.getFirst().isDaemon());
    }
}
