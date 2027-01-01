package dev.spiral.opt;

import org.junit.Test;
import static org.junit.Assert.*;

public class TileUploadTest {
    private final TileUpload tiles=new TileUpload();
    private boolean due(int x,int z) {
        return tiles.read(tiles,x,z,()->TileUpload.creation(tiles,99)==0);
    }

    @Test public void negativeEdgesAndRepeat() {
        tiles.mark(-1,-256);
        tiles.mark(-10,-2);
        tiles.mark(256,0);
        assertFalse(due(0,-1));
        assertFalse(due(-257,-1));
        assertTrue(due(-256,-1));
        assertFalse(due(-1,-1));
        assertTrue(due(511,255));
    }

    @Test public void boundedByMostRecentArrival() {
        for (int i=0;i<TileUpload.LIMIT;i++) tiles.mark(256*i,0);
        tiles.mark(0,0);
        tiles.mark(-1,0);
        assertFalse(due(256,0));
        assertTrue(due(0,0));
        assertTrue(due(-1,0));
    }

    @Test public void nestedCleanDemandAndFailure() {
        tiles.mark(0,0);
        assertThrows(IllegalStateException.class,()->tiles.read(tiles,0,0,()->{
            assertEquals(0,TileUpload.generation(99));
            assertEquals(99,TileUpload.creation(new Object(),99));
            assertEquals(99L,(long)new TileUpload().read(tiles,0,0,()->TileUpload.generation(99)));
            assertEquals(0,TileUpload.generation(99));
            throw new IllegalStateException();
        }));
        assertEquals(99,TileUpload.generation(99));
        assertTrue(due(0,0));
    }

    @Test public void newArrivalSurvivesRead() {
        tiles.mark(0,0);
        assertNull(tiles.read(tiles,0,0,()->{tiles.mark(1,1);return null;}));
        assertTrue(due(0,0));
    }
}
