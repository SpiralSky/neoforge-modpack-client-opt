package dev.spiral.opt;

import java.nio.file.Path;
import java.util.Properties;

public record Settings(boolean profile, boolean cache, boolean cull, boolean json, boolean defer,
                       boolean compiled, boolean adaptive, boolean particles, boolean lights,
                       java.util.Set<String> excluded) {
    static final String DEFAULTS = """
        enabled=true
        profile=false
        mtsCache=false
        cullDistantDrops=false
        jsonCache=false
        deferCosmetics=true
        compiledDraws=true
        adaptiveVisibility=false
        particleBudget=false
        lightBudget=false
        biomeCorners=true
        quartCacheFastPath=true
        sodiumExtraCullArgs=false
        fogCubicSampler=true
        sbwResolverNoToString=true
        cubicSamplerFast=false
        spriteWalk=false
        mahouPasses=true
        mapLayers=true
        xaeroScan=false
        xaeroRegionSkip=true
        xaeroFboCache=true
        xaeroLazyHeights=false
        droneHudKey=false
        framePacing=true
        spikeProbe=false
        tailPhaseProbe=false
        veilShaderCache=false
        registryContainsFast=false
        playerInfoEpochCache=false
        waypointView=true
        sectionExpiry=true
        asyncMapLight=true
        frameVisibility=true
        frameGeneration=false
        mtrFastPath=false
        mtrConnectionLight=false
        createFastPath=false
        irisPhaseLabels=false
        irisShadowOpt=false
        curiosFastRender=false
        sbwClientOpt=false
        emiSearchPool=false
        excludedMods=
        """;
    public Settings(boolean profile, boolean cache, boolean cull) {
        this(profile, cache, cull, false, false, false, false, false, false, java.util.Set.of());
    }
    static final Properties FLAGS = HotCaches.flags(Path.of("config/iliekguns67-opt.properties"));
    public static final Settings INSTANCE = from(FLAGS);

    static Settings load(Path file) {
        return from(HotCaches.flags(file));
    }

    private static Settings from(Properties p) {
        if (on(p, "enabled"))
            return new Settings(on(p, "profile"), on(p, "mtsCache"), on(p, "cullDistantDrops"),
                on(p,"jsonCache"), on(p,"deferCosmetics"), on(p,"compiledDraws"),
                on(p,"adaptiveVisibility"), on(p,"particleBudget"), on(p,"lightBudget"),
                java.util.Set.copyOf(java.util.Arrays.asList(p.getProperty("excludedMods","").replace(" ","").split(","))));
        return new Settings(false, false, false);
    }

    private static boolean on(Properties p, String key) { return Boolean.parseBoolean(p.getProperty(key)); }

    public boolean compileFor(String mod) { return compiled && !excluded.contains(mod); }

    public boolean skipDrop(double squaredDistance, boolean special) {
        return cull && !special && squaredDistance > 32 * 32;
    }
}
