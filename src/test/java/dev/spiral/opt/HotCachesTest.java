package dev.spiral.opt;

import static org.junit.Assert.*;
import org.junit.Test;
import java.nio.file.*;
import java.util.Set;

public class HotCachesTest {
    @Test public void invalidateMisses() {
        var cache=new HotCaches.Misses();
        assertFalse(cache.contains(0,0,0,0));
        cache.add(0);
        assertTrue(cache.contains(0,0,0,0));
        assertFalse(cache.contains(0,0,0,1));
        assertFalse(cache.contains(1,0,0,0));
        cache.add(0);
        assertFalse(cache.contains(1,1,0,0));
        cache.add(0);
        assertFalse(cache.contains(1,1,1,0));
        for (int i=0;i<100;i++) cache.add(i);
        assertTrue(cache.contains(1,1,1,63));
        assertFalse(cache.contains(1,1,1,64));
    }

    @Test public void freshConfigAndExplicitOverrides() throws Exception {
        Set<String> defaultOn = Set.of("enabled", "deferCosmetics", "compiledDraws", "biomeCorners",
                "mahouPasses", "mapLayers", "waypointView", "sectionExpiry", "asyncMapLight",
                "frameVisibility", "xaeroRegionSkip", "xaeroFboCache", "framePacing",
                "fogCubicSampler", "sbwResolverNoToString", "quartCacheFastPath");
        Set<String> defaultOff = Set.of("profile", "mtsCache", "cullDistantDrops", "jsonCache",
                "adaptiveVisibility", "particleBudget", "lightBudget", "sodiumExtraCullArgs",
                "cubicSamplerFast", "spriteWalk", "xaeroScan", "xaeroLazyHeights", "droneHudKey",
                "spikeProbe", "tailPhaseProbe", "veilShaderCache", "registryContainsFast",
                "playerInfoEpochCache", "frameGeneration", "mtrFastPath", "mtrConnectionLight",
                "createFastPath", "irisPhaseLabels", "irisShadowOpt", "curiosFastRender",
                "sbwClientOpt", "emiSearchPool");
        Path directory = Files.createTempDirectory(Path.of("."), "flags");
        Path path = directory.resolve("config/iliekguns67-opt.properties");
        try {
            var defaults = HotCaches.flags(path);
            assertEquals(Settings.DEFAULTS, Files.readString(path));
            assertEquals(defaultOn.size() + defaultOff.size() + 1, defaults.size());
            defaultOn.forEach(key -> assertEquals(key, "true", defaults.getProperty(key)));
            defaultOff.forEach(key -> assertEquals(key, "false", defaults.getProperty(key)));
            assertEquals("", defaults.getProperty("excludedMods"));
            assertNull(defaults.getProperty("curioKey"));

            var keys = new java.util.TreeSet<>(defaults.stringPropertyNames());
            keys.remove("enabled");
            keys.remove("excludedMods");
            keys.add("curioKey");
            for (String value : new String[]{"true", "false"}) {
                var config = new StringBuilder("enabled=true\n");
                keys.forEach(key -> config.append(key).append('=').append(value).append('\n'));
                Files.writeString(path, config);
                var flags = HotCaches.flags(path);
                keys.forEach(key -> assertEquals(key, value, flags.getProperty(key)));
                assertEquals(config.toString(), Files.readString(path));
            }

            Files.writeString(path, "enabled=true\nbiomeCorners=false\n");
            var existing = HotCaches.flags(path);
            assertEquals("false", existing.getProperty("biomeCorners"));
            assertNull(existing.getProperty("framePacing"));
            Files.writeString(path, "enabled=false\nbiomeCorners=true\n");
            assertTrue(HotCaches.flags(path).isEmpty());
            Files.writeString(path, "enabled=true\nbiomeCorners=true\ninvalid=\\uXXXX\n");
            assertTrue(HotCaches.flags(path).isEmpty());
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(path.getParent());
            Files.delete(directory);
        }
    }
}
