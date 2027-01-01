package dev.spiral.opt;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RenderPredicatesTest {
    private static class Foreign extends stepsword.mahoutsukai.entity.Fixture {}

    @Test public void membershipInvalidationAndSubclass() {
        var index = new Presence();
        var entities = new ArrayList<>();
        entities.add("other");
        assertTrue(index.empty(entities,Presence.MAHOU));
        assertTrue(index.empty(() -> { throw new AssertionError("rescanned"); },Presence.VEHICLE));
        entities.add(new Foreign());
        index.invalidate();
        assertFalse(index.empty(entities,Presence.MAHOU));
        assertTrue(index.empty(entities,Presence.LUCAS));
        entities.removeLast();
        index.invalidate();
        assertTrue(index.empty(entities,Presence.MAHOU));
        assertEquals(Presence.VEHICLE, Presence.classify("com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity"));
        assertEquals(Presence.LUCAS, Presence.classify("nl.smartstreamlabs.sbwdroneconfig.LucasDroneEntity"));
    }

    @Test public void onlyReuseResultsForIdenticalKeys() {
        var table = new RenderPredicates.Types<String>();
        String a = new String("a"), b = new String("b");
        assertNull(table.get(a));
        table.put(a, false);
        table.put(b, true);
        assertEquals(Boolean.FALSE, table.get(a));
        assertEquals(Boolean.TRUE, table.get(b));
        assertNull(table.get(new String("a")));
        table.clear();
        assertNull(table.get(a));
        assertNull(table.get(b));
    }

    @Test public void settingsGate() {
        var enabled = new Settings(false,false,false,false,false,true,false,false,false,Set.of("skip"));
        assertTrue(enabled.compileFor("included"));
        assertFalse(enabled.compileFor("skip"));
        assertFalse(new Settings(true,true,true).compileFor("included"));
    }

    @Test public void nestedDrawCannotOverwriteOuterLight() {
        var scratch = new QuadScratch();
        assertTrue(scratch.acquire(123));
        assertFalse(scratch.acquire(456));
        assertArrayEquals(new int[]{123,123,123,123},scratch.lights);
        scratch.brightness[2] = 0;
        scratch.release();
        assertTrue(scratch.acquire(456));
        assertArrayEquals(new int[]{456,456,456,456},scratch.lights);
        assertArrayEquals(new float[]{1,1,1,1},scratch.brightness,0);
    }

    @Test public void trailMarginsAndReversedEndpoints() {
        assertEquals(0, Budget.axis(80,-80,0),0);
        assertEquals(0, Budget.axis(0,1,16),0);
        assertEquals(33, Budget.axis(0,1,-48),0);
        assertEquals(64, Budget.axis(1,0,80),0);
        assertTrue(Double.isNaN(Budget.axis(Double.NaN,0,1)));
    }
}
