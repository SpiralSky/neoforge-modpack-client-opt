package dev.spiral.opt;

import java.util.*;
import dev.spiral.opt.Rewires.Adapter;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

public final class Adapters implements IMixinConfigPlugin {
    private final TailPatch tail = new TailPatch();
    private static final Properties FLAGS = Settings.FLAGS;
    static boolean flag(String key) { return Boolean.parseBoolean(FLAGS.getProperty(key)); }

    public boolean shouldApplyMixin(String target, String mixin) {
        String simple=mixin.substring(mixin.lastIndexOf('.')+1);
        var kit=KitPatch.HOOKS.get(simple);
        if (kit!=null) {
            if (!kit.requested(FLAGS,target)) return false;
            try {
                for (String id:kit.dependencies()) {
                    var file=LoadingModList.get().getModFileById(id);
                    if (file==null || !TextureScan.pinned(file.getFile().getFilePath(),KitPatch.PINS.get(id))) return false;
                }
                return true;
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
        return switch (simple) {
            case "OcclusionArgsHooks" -> OcclusionArgsPatch.TARGET.equals(target)
                    && OcclusionArgsPatch.requested(FLAGS)
                    && (pinnedMod("sodium", OcclusionArgsPatch.SODIUM_JAR)
                        || pinnedMod("sodium", OcclusionArgsPatch.SODIUM_NESTED_JAR))
                    && pinnedMod("sodium_extra", OcclusionArgsPatch.EXTRA_JAR);
            case "FogCubicSamplerHooks" -> flag("fogCubicSampler") && FogCubicSamplerPatch.TARGET.equals(target);
            case "SbwResolverHooks" -> flag("sbwResolverNoToString")
                    && (SbwResolverNoToStringPatch.ENTITY.equals(target) || SbwResolverNoToStringPatch.ITEM.equals(target))
                    && SbwResolverPin.enabled;
            case "DroneHudHooks" -> flag("droneHudKey") && DroneHudPatch.TARGET.equals(target)
                    && pinnedMod("superbwarfaredronehud", DroneHudPatch.JAR);
            case "XaeroHeightHooks" -> flag("xaeroLazyHeights") && XaeroHeightPatch.TARGET.equals(target)
                    && ScanGate.enabled;
            case "CurioKeyHooks" -> flag("curioKey") && curioKeyEnabled(target);
            case "TailHooks" -> flag("tailPhaseProbe") && TailPatch.targets(target);
            case "SpikeFrames" -> legacyProbe();
            case "Round3Hooks" -> (flag("framePacing") || legacyProbe()) && PacingGate.enabled;
            case "BiomeCorners" -> flag("biomeCorners");
            case "SpriteLists" -> spriteEnabled(target);
            case "SkySampler" -> flag("cubicSamplerFast") && SkyPatch.TARGET.equals(target);
            case "MahouPasses" -> flag("mahouPasses") && matches(Rewires.OPTIONAL.get("MahouPasses"));
            case "MapLayers" -> flag("mapLayers") && matches(Rewires.OPTIONAL.get("MapLayers"));
            case "MinimapFboHooks" -> flag("xaeroFboCache") && flag("xaeroRegionSkip") && !flag("xaeroScan")
                    && ScanGate.enabled && matches(Rewires.OPTIONAL.get("MinimapFboHooks"))
                    && TextureScan.pinned(LoadingModList.get().getModFileById("xaerominimap").getFile().getFilePath(),
                            MinimapFboPatch.SHA);
            case "RegionOwner", "RegionHooks" -> flag("xaeroRegionSkip") && !flag("xaeroScan") && ScanGate.enabled;
            case "ScanRegion", "ScanLeaf", "ScanTile" -> flag("xaeroScan") && ScanGate.enabled;
            case "WaypointView" -> flag("waypointView") && matches(Rewires.OPTIONAL.get("WaypointView"));
            case "SectionExpiry" -> flag("sectionExpiry") && matches(Rewires.OPTIONAL.get("SectionExpiry"));
            case "MtrRuns", "XaeroHeights" -> flag("asyncMapLight") &&
                matches(Rewires.OPTIONAL.get(mixin.substring(mixin.lastIndexOf('.')+1)));
            case "LightSections" -> flag("asyncMapLight");
            case "CameraVisibility" -> flag("frameVisibility");
            case "SodiumVisibility" -> flag("frameVisibility") && matches(Rewires.OPTIONAL.get("SectionExpiry"));
            case "FlywheelVisibility" -> flag("frameVisibility") && matches(Rewires.OPTIONAL.get("FlywheelVisibility"));
            default -> false;
        };
    }
    private static boolean legacyProbe() { return flag("spikeProbe") && !flag("tailPhaseProbe"); }
    private static boolean spriteRequested(String target) {
        return SpritePatch.LIST.requested(FLAGS,target) || SpritePatch.MANAGER.requested(FLAGS,target);
    }
    private static boolean spriteEnabled(String target) {
        if (!spriteRequested(target)) return false;
        try { return matches(Rewires.OPTIONAL.get("SectionExpiry")) && SodiumPin.pinned(); }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }
    private static boolean pinnedMod(String id, String hash) {
        try {
            var mod = LoadingModList.get().getModFileById(id);
            return mod != null && TextureScan.pinned(mod.getFile().getFilePath(), hash);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static class SbwResolverPin {
        static final boolean enabled = pinnedMod("sbwdroneconfig", SbwResolverNoToStringPatch.JAR);
    }

    private static boolean curioKeyEnabled(String target) {
        try {
            if (!"top.theillusivec4.curios.Curios".equals(target) || !CurioKeyPatch.requested(FLAGS)
                    || !matches(new Adapter("superbwarfare","0.8.9.2"))) return false;
            var file=LoadingModList.get().getModFileById("curios");
            return file!=null && TextureScan.pinned(file.getFile().getFilePath(),CurioKeyPatch.JAR);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
    private static class PacingGate {
        static final boolean enabled = ScanGate.enabled && matches(Rewires.OPTIONAL.get("MinimapFboHooks"))
                && TextureScan.pinned(LoadingModList.get().getModFileById("xaerominimap").getFile().getFilePath(), MinimapFboPatch.SHA)
                && matches(Rewires.OPTIONAL.get("SectionExpiry")) && SodiumPin.pinned();
    }
    private static class SodiumPin {
        private static boolean pinned() {
            var path = LoadingModList.get().getModFileById("sodium").getFile().getFilePath();
            return TextureScan.pinned(path,"2cb5842101f43d21ebeaa03dc0cf3cd5c88e3893306d00431f276ddfa599bb9a")
                    || TextureScan.pinned(path,"a65961b7aba6bb67af3fb3c0c9055f5bbcd77f84a9a6105ece7b6f34be557db1");
        }
    }
    private static class ScanGate {
        static final boolean enabled = matches(Rewires.OPTIONAL.get("ScanTile")) &&
            TextureScan.pinned(LoadingModList.get().getModFileById("xaeroworldmap").getFile().getFilePath());
    }
    private static boolean matches(Adapter adapter) {
        return adapter != null && LoadingModList.get().getMods().stream().anyMatch(m ->
            m.getModId().equals(adapter.id()) && m.getVersion().toString().equals(adapter.version()));
    }
    public void onLoad(String pkg) {
        FramePacing.configure(flag("framePacing"), flag("framePacing"));
    }
    public String getRefMapperConfig() { return null; }
    public void acceptTargets(Set<String> own, Set<String> others) {}
    public List<String> getMixins() { return null; }
    // Mixin runs every preApply before its injection passes. The pinned
    // bodies still match here, and neither rewrite consumes the other
    // mods' injection sites (Superb Warfare RETURN and Iris Forge readyUp).
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        if (mixin.endsWith(".SpriteLists") && SpritePatch.MANAGER.owner().equals(name)
                && spriteRequested(name) && name.equals(node.name.replace('/','.'))) tail.expectSprite(node);
        if (mixin.endsWith(".TailHooks") && shouldApplyMixin(name,mixin)
                && name.equals(node.name.replace('/','.'))) tail.pin(node);
        if (mixin.endsWith(".SkySampler") && shouldApplyMixin(name,mixin)) {
            if (!SkyPatch.apply(node)) System.err.println("OPT skipped changed binding SkySampler");
            else if (HotCaches.COUNT) System.out.println("OPT applied SkySampler");
        }
        if (mixin.endsWith(".FogCubicSamplerHooks") && shouldApplyMixin(name, mixin))
            reportBinding("FogCubicSamplerHooks", FogCubicSamplerPatch.apply(node));
        if (mixin.endsWith(".SbwResolverHooks") && shouldApplyMixin(name, mixin))
            reportBinding("SbwResolverHooks " + name, SbwResolverNoToStringPatch.apply(node));
        if (mixin.endsWith(".DroneHudHooks") && flag("droneHudKey"))
            reportBinding("DroneHudHooks", DroneHudPatch.apply(node));
        if (mixin.endsWith(".XaeroHeightHooks") && flag("xaeroLazyHeights"))
            reportBinding("XaeroHeightHooks", XaeroHeightPatch.apply(node));
        if (mixin.endsWith(".IrisShadowOpt")) applyKit("IrisShadowOpt",name,node);
    }

    private static void reportBinding(String hook, boolean applied) {
        if (!applied) System.err.println("OPT skipped changed binding " + hook);
        else if (HotCaches.COUNT) System.out.println("OPT applied " + hook);
    }

    private static void applyKit(String simple, String name, ClassNode node) {
        var kit=KitPatch.HOOKS.get(simple);
        if (kit!=null && kit.requested(FLAGS,name)) {
            reportBinding(simple, KitPatch.apply(simple,node));
        }
    }

    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        if (mixin.endsWith(".TailHooks") && shouldApplyMixin(name,mixin)
                && name.equals(node.name.replace('/','.'))) tail.apply(node);
        if (mixin.endsWith(".SpriteLists") && spriteRequested(name) && name.equals(node.name.replace('/','.'))) {
            if (!SpritePatch.apply(node)) System.err.println("OPT skipped changed sprite binding "+name);
            else if (HotCaches.COUNT) System.out.println("OPT applied SpriteLists "+name);
            tail.spriteFinished(node);
        }
        String simple=mixin.substring(mixin.lastIndexOf('.')+1);
        if (!simple.equals("IrisShadowOpt")) applyKit(simple,name,node);
        if (simple.equals("FlywheelVisibility") && flag("frameVisibility") && flag("frameGeneration")
                && Arrays.stream(FLAGS.getProperty("excludedMods","").split(",")).noneMatch(id -> id.strip().equals("flywheel")))
            KitPatch.numbered(node);
        if (mixin.endsWith(".CurioKeyHooks") && flag("curioKey") && !CurioKeyPatch.apply(node))
            System.err.println("OPT curioKey skipped changed Curios bytecode");
        if (simple.equals("OcclusionArgsHooks"))
            reportBinding(simple, OcclusionArgsPatch.apply(node));
        if (mixin.endsWith(".Round3Hooks")) FramePacingPatch.apply(node,flag("framePacing"),legacyProbe());
        if (mixin.endsWith(".MinimapFboHooks")) MinimapFboPatch.apply(node);
        if (mixin.endsWith(".RegionHooks") || mixin.endsWith(".RegionOwner")) RegionPatch.apply(node);
    }
}
