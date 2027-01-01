package dev.spiral.opt;

import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;

public class RegionMemoTest {
    @Test public void reductionsAndCleanup() {
        for (int bits=0; bits<16; bits++) {
            var m = new RegionMemo();
            assertEquals(-1,m.lookup(m.sample(),false));
            m.remember(bits);
            int expected = (bits & 4)==0 ? -1 : bits;
            assertEquals(expected,m.lookup(m.sample(),false));
            assertEquals((bits & 9)==8 ? -1 : expected,m.lookup(m.sample(),true));
        }
    }

    @Test public void overlappingWritersAndForeignSlots() {
        var m = new RegionMemo();
        long old = m.sample();
        m.lookup(old,false);
        m.remember(12);
        m.begin("write"); m.begin("write"); m.end();
        assertEquals(-1,m.lookup(m.sample(),false));
        m.end();
        m.remember(12);
        assertEquals(-1,m.lookup(m.sample(),false));
        m.remember(12);
        assertEquals(-1,m.lookup(old,false));
        m.lookup(m.sample(),false);
        m.begin("write"); m.end();
        m.remember(12);
        assertEquals(-1,m.lookup(m.sample(),false));
        m.reject();
        m.remember(12);
        assertEquals(-1,m.lookup(m.sample(),false));
    }

    @Test public void firstInvalidatorOnly() {
        var m = new RegionMemo(true);
        RegionMemo.invalidators.clear();
        for (String site : new String[]{"tile", "slot"}) {
            m.lookup(m.sample(),false);
            m.remember(7);
            m.begin(site); m.end();
            m.begin("coalesced"); m.end();
            assertEquals(-1,m.lookup(m.sample(),false));
            assertEquals(-1,m.lookup(m.sample(),false));
        }
        assertEquals(java.util.Map.of("tile",1L,"slot",1L),RegionMemo.invalidators);
    }

    @Test public void pinnedTransform() throws Exception {
        try (var jar = new JarFile(System.getProperty("flight.xaero"))) {
            var sites = new java.util.HashSet<String>();
            for (String name : new String[]{"MapProcessor","region/MapRegion","region/MapTileChunk","region/texture/RegionTexture"}) {
                var c = new ClassNode();
                new ClassReader(jar.getInputStream(jar.getJarEntry("xaero/map/"+name+".class"))).accept(c,0);
                RegionPatch.apply(c);
                for (var method : c.methods) {
                    if (method.instructions.size() > 0)
                        new org.objectweb.asm.tree.analysis.Analyzer<>(
                                new org.objectweb.asm.tree.analysis.BasicVerifier()).analyze(c.name, method);
                    for (var n : method.instructions)
                        if (n instanceof MethodInsnNode f && f.owner.endsWith("/RegionLoop") &&
                                (f.name.equals("begin") || f.name.equals("store")))
                            assertTrue(sites.add((String)((LdcInsnNode)n.getPrevious()).cst));
                    if (!method.name.equals("onRenderProcess")) continue;
                    var calls = new java.util.ArrayList<String>();
                    for (var n : method.instructions) {
                        if (n instanceof MethodInsnNode f) calls.add(f.name);
                    }
                    assertTrue(calls.indexOf("lookup") > calls.indexOf("cleanAndCacheRequestsBlocked"));
                    assertTrue(calls.indexOf("lookup") < calls.indexOf("preUpload"));
                    assertTrue(calls.indexOf("remember") > calls.indexOf("postUpload"));
                    assertTrue(calls.indexOf("remember") < calls.indexOf("processWhenLoadedChunksExist"));
                }
            }
            assertEquals(29,sites.size());
            assertFalse(sites.contains("MapRegion.setBeingWritten.beingWritten"));
            for (String site : java.util.List.of("MapTileChunk.setToUpdateBuffers.toUpdateBuffers",
                    "MapRegion.setChunk.chunks", "RegionTexture.setToUpload.toUpload")) {
                assertTrue(site, sites.contains(site));
                var memo = new RegionMemo(false);
                memo.lookup(0,false);
                memo.remember(7);
                memo.begin(site);
                assertEquals(-1,memo.lookup(memo.sample(),false));
                memo.end();
                assertEquals(-1,memo.lookup(memo.sample(),false));
            }
        }
    }
}
