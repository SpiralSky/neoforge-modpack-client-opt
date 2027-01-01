package dev.spiral.probe;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameRules;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.nio.file.*;
import java.util.Arrays;
import static org.lwjgl.opengl.GL33C.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import appeng.api.parts.*;
import com.tacz.guns.block.entity.GunSmithTableBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.item.ItemStack;

@Mod(value="worldprobe", dist=net.neoforged.api.distmarker.Dist.CLIENT)
public final class WorldProbe {
    private final long[] frames = new long[100000];
    public static float travel;
    private int stage, count;
    private long entered, last;
    private int startQuery,endQuery,gpuSamples;
    private long gpuNs;
    private boolean pending,timing;
    private void pre(RenderFrameEvent.Pre event) {
        if (REAL && stage==2 && entered!=0) {
            var mc=Minecraft.getInstance();
            long now=System.nanoTime();
            if (mc.player==null || mc.level==null || mc.screen!=null || mc.isPaused()) return;
            if (last==0) {
                if (!settled(mc,now)) return;
                snapshot();
                var target=mc.getMainRenderTarget();
                System.out.println("PROBE framebuffer "+target.width+" "+target.height);
                start=mc.player.position();
                System.out.println("PROBE camera "+start);
                cpuStart=java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
                System.out.println("PROBE sampleStartMs "+System.currentTimeMillis());
                entered=now=System.nanoTime();
            } else frames[count++]=now-last;
            last=now;
            double seconds=(now-entered)*1e-9;
            if (seconds>=nextSecond) {
                System.out.println("PROBE F3 "+nextSecond+++" "+Minecraft.getInstance().getFps());
            }
            if (seconds>=20) {
                stage=3;
                System.out.println("PROBE sampleEndMs "+System.currentTimeMillis());
                snapshot();
                System.out.println("PROBE CPU "+(java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()-cpuStart));
                System.out.println("PROBE GL_ERROR "+glGetError());
                System.out.println("PROBE loads "+loads);
                finishTiming();
                seconds=20;
            } else if (seconds>=10 && midpoint==null) seconds=10;
            double angle=seconds*Math.PI/10;
            if (!mc.player.getAbilities().flying) throw new IllegalStateException("Flight lost");
            mc.player.moveTo(start.x+64*(Math.cos(angle)-1),start.y,start.z+64*Math.sin(angle),
                             (float)Math.toDegrees(angle),28f);
            mc.player.setDeltaMovement(0,0,0);
            capture=seconds==10 || seconds==20;
        }
        if (stage!=2 || last==0 || count%16!=0) return;
        if (startQuery==0) {
            startQuery=glGenQueries();
            endQuery=glGenQueries();
        }
        if (pending) {
            if (glGetQueryObjecti(endQuery,GL_QUERY_RESULT_AVAILABLE)==0) return;
            gpuNs+=glGetQueryObjecti64(endQuery,GL_QUERY_RESULT)-glGetQueryObjecti64(startQuery,GL_QUERY_RESULT);
            gpuSamples++;
            pending=false;
        }
        glQueryCounter(startQuery,GL_TIMESTAMP);
        timing=true;
    }
    private static final boolean REAL=Boolean.getBoolean("probe.real");
    private static final boolean FRESH_TRAVEL=Boolean.getBoolean("probe.freshTravel");
    private net.minecraft.world.phys.Vec3 start;
    private com.mojang.blaze3d.platform.NativeImage midpoint;
    private boolean capture;
    private int nextSecond=1, loads;
    private long cpuStart, quiet;

    // Only after both captures and the timed window. Exercise the same
    // provider used by a real satellite map, including deferred first use.
    private static void checkMap() {
        try {
            var provider=Class.forName("org.mtr.MTRClient").getMethod("getMapTileProvider").invoke(null);
            var get=provider.getClass().getMethod("getTile",BlockPos.class);
            java.lang.reflect.Field counter=null;
            try { counter=Class.forName("dev.spiral.opt.TileUpload").getField("consumed"); }
            catch (ClassNotFoundException control) {}
            long before=counter==null ? 0 : counter.getLong(null);
            int ready=0;
            long start=System.nanoTime();
            for (int x=-2;x<=1;x++) for (int z=-2;z<=1;z++) {
                Object buffer=get.invoke(provider,new BlockPos(256*x,0,256*z));
                if (buffer instanceof com.mojang.blaze3d.vertex.VertexBuffer v && !v.isInvalid()) ready++;
            }
            long ns=System.nanoTime()-start;
            long consumed=counter==null ? 0 : counter.getLong(null)-before;
            System.out.println("PROBE mapRead "+ready+" "+consumed+" "+ns+" "+glGetError());
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private void finishTiming() {
        System.out.println("PROBE GPU "+gpuSamples+" "+gpuNs);
        glDeleteQueries(startQuery);
        glDeleteQueries(endQuery);
        Runtime rt=Runtime.getRuntime();
        System.out.println("PROBE end "+(rt.totalMemory()-rt.freeMemory())+" "+Arrays.toString(Arrays.copyOf(frames,count)));
    }
    private boolean identified;

    private void snapshot() {
        var options = Minecraft.getInstance().options;
        System.out.println("PROBE options "+options.renderDistance().get()+" "+options.getEffectiveRenderDistance()
                +" "+options.enableVsync().get()+" "+options.framerateLimit().get());
        try {
            Class.forName("dev.spiral.opt.Retained").getMethod("snapshot").invoke(null);
        } catch (ClassNotFoundException absent) {
            System.out.println("PROBE no candidate");
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private boolean settled(Minecraft mc,long now) {
        if (!Files.isRegularFile(Path.of(".emi-ready")) || !mc.levelRenderer.hasRenderedAllSections()) {
            quiet=0;
            return false;
        }
        if (quiet==0) quiet=now;
        return now-quiet>=30_000_000_000L;
    }

    private String screen = "";

    private static final boolean HEAVY = Files.isRegularFile(Path.of(".heavy"));
    // One bay per row and horizontal repeat. Adjacent cells form real networks.
    private static final String[] IDS = {"create:creative_motor","create:mechanical_press",
        "mekanism:basic_energy_cube","mekanism:basic_universal_cable","mekanism:enrichment_chamber",
        "ae2:drive","ae2:cable_bus","mtr:train_sensor","railways:locometal_boiler",
        "tacz:gun_smith_table","create:depot","mekanism:basic_energy_cube"};
    private static final int ROWS = HEAVY ? 32 : 4, WIDTH = HEAVY ? 4 : 2;
    private static final ResourceLocation TABLE = ResourceLocation.parse("tacz:gun_smith_table");
    private BlockPos origin;
    private final java.util.Set<java.util.UUID> fixtures=new java.util.HashSet<>();
    private volatile boolean placed;

    private BlockPos position(int bay) {
        int row=bay/WIDTH;
        return origin.offset((bay%WIDTH-WIDTH/2)*IDS.length,3*(row%6),14+3*(row/2));
    }

    private static IPartItem<?> part(String name) {
        return (IPartItem<?>)BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:"+name));
    }

    private void stageScene(Minecraft mc) {
        origin = mc.player.blockPosition();
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try { populate(server.overworld()); }
            catch (RuntimeException | LinkageError e) {
                e.printStackTrace();
                mc.execute(mc::stop);
            }
        });
    }

    private void populate(net.minecraft.server.level.ServerLevel level) {
        for (int bay=0;bay<ROWS*WIDTH;bay++) {
            var base=position(bay);
            for (int k=0;k<IDS.length;k++) {
                var pos=base.east(k);
                var id=ResourceLocation.parse(IDS[k]);
                if (!BuiltInRegistries.BLOCK.containsKey(id)) throw new IllegalStateException("Missing "+id);
                var block=BuiltInRegistries.BLOCK.get(id);
                level.setBlock(pos.below(),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                if (k==6) {
                    level.removeBlock(pos,false);
                    if (PartHelper.setPart(level,pos,null,null,part("fluix_glass_cable"))==null ||
                        PartHelper.setPart(level,pos,Direction.NORTH,null,part("terminal"))==null)
                        throw new IllegalStateException("Missing AE2 parts");
                } else {
                    var state=block.defaultBlockState();
                    if (k==0) state=state.setValue(BlockStateProperties.FACING,Direction.EAST);
                    if (k==1) state=state.setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
                    level.setBlock(pos,state,3);
                    if (id.equals(TABLE)) {
                        block.setPlacedBy(level,pos,state,null,new ItemStack(block));
                        var table=(GunSmithTableBlockEntity)level.getBlockEntity(pos);
                        table.setId(TABLE);
                        table.setChanged();
                        level.sendBlockUpdated(pos,state,state,3);
                    }
                }
            }
            var aisle=base.north(2);
            for (int x=0;x<IDS.length;x++) {
                var pos=aisle.east(x);
                level.setBlock(pos.below(),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                level.removeBlock(pos,false);
                level.removeBlock(pos.above(),false);
                if (x%4==0) {
                    var cow=EntityType.COW.create(level);
                    cow.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,180,0);
                    cow.setNoAi(true);
                    cow.setPersistenceRequired();
                    fixtures.add(cow.getUUID());
                    level.addFreshEntity(cow);
                } else if (x%4==2) {
                    var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(IDS[x==2 ? 2 : x==6 ? 9 : 1]));
                    var drop=new ItemEntity(level,pos.getX()+.5,pos.getY()+.1,pos.getZ()+.5,new ItemStack(item),0,0,0);
                    drop.setNeverPickUp();
                    fixtures.add(drop.getUUID());
                    level.addFreshEntity(drop);
                }
            }
        }
        placed = true;
    }

    private void census(Minecraft mc) {
        try {
            Class.forName("dev.spiral.opt.Retained").getMethod("snapshot").invoke(null);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        int[] blocks = new int[IDS.length], bes = new int[IDS.length];
        int cows=0,drops=0,cables=0,terminals=0,tables=0;
        for (int bay=0;bay<ROWS*WIDTH;bay++) for (int k=0;k<IDS.length;k++) {
            var pos=position(bay).east(k);
            if (mc.level.getBlockState(pos).is(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(IDS[k])))) {
                blocks[k]++;
                var be=mc.level.getBlockEntity(pos);
                if (be!=null) bes[k]++;
                if (be instanceof GunSmithTableBlockEntity t && TABLE.equals(t.getId())) tables++;
                if (k==6) {
                    if (PartHelper.getPart(part("fluix_glass_cable"),mc.level,pos,null)!=null) cables++;
                    if (PartHelper.getPart(part("terminal"),mc.level,pos,Direction.NORTH)!=null) terminals++;
                }
            }
        }
        for (var e:mc.level.entitiesForRendering()) {
            if (!fixtures.contains(e.getUUID())) continue;
            if (e.getType()==EntityType.COW) cows++;
            if (e instanceof ItemEntity drop && !drop.getItem().isEmpty()) drops++;
        }
        System.out.println("PROBE scene "+Arrays.toString(blocks)+" "+Arrays.toString(bes)+
            " cables="+cables+" terminals="+terminals+" tables="+tables+" cows="+cows+" drops="+drops);
    }

    private static net.minecraft.client.resources.model.ModelResourceLocation potato() {
        return net.minecraft.client.resources.model.ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("quark","tiny_potato"));
    }

    private long routeEnd, nextPosition;
    private final boolean forward = Boolean.getBoolean("probe.forward");

    private void route(RenderFrameEvent.Post event) {
        if (routeEnd == 0) return;
        var mc = Minecraft.getInstance();
        long now = System.nanoTime();
        boolean ready = PlayGate.playable(mc.level!=null,mc.player!=null,mc.screen!=null,
                mc.getOverlay()!=null,mc.isPaused());
        boolean active = ready && now < routeEnd;
        if (forward) mc.options.keyUp.setDown(active);
        if (!active) {
            if (!ready) System.out.println("PROBE route blocked");
            routeEnd = 0;
        } else if (now >= nextPosition) {
            nextPosition = now + 500_000_000L;
            if (forward && Boolean.getBoolean("probe.progress")) {
                var session = xaero.map.WorldMapSession.getCurrentSession();
                long updates = session == null ? -1 : session.getMapProcessor().getMapWriter().getUpdateCounter();
                System.out.println("PROBE progress " + System.currentTimeMillis() + " "
                        + mc.level.getChunkSource().getLoadedChunksCount() + " "
                        + mc.levelRenderer.countRenderedSections() + " "
                        + mc.levelRenderer.hasRenderedAllSections() + " " + updates);
            }
            System.out.println("PROBE route " + System.currentTimeMillis() + " " +
                    mc.player.getX() + " " + mc.player.getZ());
        }
    }

    private boolean answered;
    private long nextCheck;

    private void checkGameplay(RenderFrameEvent.Post event) {
        if (answered || System.nanoTime()<nextCheck) return;
        nextCheck=System.nanoTime()+50_000_000L;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null && mc.screen.getClass().getName().equals("frontline.combat.fcp.client.screen.DisclaimerScreen")) {
            answered=true;
            System.out.println("PROBE screen "+mc.screen.getClass().getName());
            mc.stop();
            return;
        }
        if (!Files.isRegularFile(Path.of(".play-request"),LinkOption.NOFOLLOW_LINKS)) return;
        boolean ready=PlayGate.playable(mc.level!=null,mc.player!=null,mc.screen!=null,mc.getOverlay()!=null,mc.isPaused());
        answered=true;
        try {
            if (ready && Boolean.getBoolean("probe.route")) routeEnd = System.nanoTime()+28_000_000_000L;
            Files.createFile(Path.of(ready ? ".play-ok" : ".play-blocked"));
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    public WorldProbe(net.neoforged.bus.api.IEventBus bus) {
        if (FRESH_TRAVEL && (REAL || Boolean.getBoolean("probe.stationary") || !forward
                || !Boolean.getBoolean("probe.route") || !Boolean.getBoolean("wave2")
                || !Path.of("").toAbsolutePath().equals(Path.of("/bench/inworld-fresh"))
                || !Files.isRegularFile(Path.of(".claimed"), LinkOption.NOFOLLOW_LINKS))) {
            throw new IllegalStateException("Fresh travel requires the disposable capture sandbox");
        }
        if (Boolean.getBoolean("probe.stationary") && System.getenv("GAMESCOPE_WAYLAND_DISPLAY")!=null
                && Path.of("").toAbsolutePath().getFileName().toString().equals("minecraft")) {
            NeoForge.EVENT_BUS.addListener(this::checkGameplay);
            if (Boolean.getBoolean("probe.route")) NeoForge.EVENT_BUS.addListener(this::route);
            return;
        }
        if (Path.of("").toAbsolutePath().getFileName().toString().startsWith("inworld-")
                && Files.isRegularFile(Path.of(".disposable-bench"))
                && System.getenv("GAMESCOPE_WAYLAND_DISPLAY") != null && Boolean.getBoolean("wave2"))
        {
            bus.addListener((net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional e) ->
                    e.register(potato()));
            if (REAL) NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.ChunkEvent.Load e) -> {
                if (e.getLevel().isClientSide() && stage==2 && last!=0) loads++;
            });
            if (REAL || FRESH_TRAVEL) NeoForge.EVENT_BUS.addListener(this::checkGameplay);
            NeoForge.EVENT_BUS.addListener(this::pre);
            NeoForge.EVENT_BUS.addListener(this::frame);
        }
    }

    private void frame(RenderFrameEvent.Post event) {
        if (timing) {
            glQueryCounter(endQuery,GL_TIMESTAMP);
            pending=true;
            timing=false;
        }
        Minecraft mc = Minecraft.getInstance();
        if ((REAL || FRESH_TRAVEL) && !identified) {
            identified=true;
            String renderer=glGetString(GL_RENDERER);
            System.out.println("PROBE GL_RENDERER "+renderer);
            System.out.println("PROBE GL_VERSION "+glGetString(GL_VERSION));
            if (renderer==null || !renderer.startsWith("NVIDIA GeForce RTX 4060")) {
                stage=3;
                mc.stop();
                return;
            }
        }
        String nowScreen = mc.screen == null ? "none" : mc.screen.getClass().getName();
        if (!nowScreen.equals(screen)) System.out.println("PROBE screen " + (screen = nowScreen));
        if (REAL && capture) {
            capture=false;
            var camera=mc.gameRenderer.getMainCamera();
            System.out.println("PROBE waypoint "+camera.getPosition()+" "+camera.getYRot()+" "+camera.getXRot());
            var image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());
            if (stage==2) midpoint=image;
            else {
                String tag=System.getProperty("probe.tag");
                try (image; var mid=midpoint) {
                    mid.writeToFile(Path.of(tag+"-mid.png"));
                    image.writeToFile(Path.of(tag+".png"));
                } catch (java.io.IOException e) { throw new IllegalStateException(e); }
                checkMap();
                mc.stop();
            }
        }
        if (stage == 3) return;
        if (entered != 0 && (mc.getOverlay() != null || mc.screen != null || mc.isPaused()
                || mc.level == null || mc.player == null)) {
            if (FRESH_TRAVEL) mc.options.keyUp.setDown(false);
            stage = 3;
            System.out.println("PROBE interrupted");
            mc.stop();
            return;
        }
        if (mc.getOverlay() != null) return;
        if (stage == 0 && mc.screen instanceof TitleScreen title) {
            if (REAL) {
                stage=2;
                mc.executeIfPossible(() -> mc.createWorldOpenFlows().openWorld(System.getProperty("probe.world", "BenchWorld"), mc::stop));
                return;
            }
            stage++;
            mc.executeIfPossible(() -> CreateWorldScreen.openFresh(mc, title));
        } else if (stage == 1 && mc.screen instanceof CreateWorldScreen create) {
            stage++;
            create.getUiState().setName("WaveTwo");
            create.getUiState().setSeed("670202");
            create.getUiState().getGameRules().getRule(GameRules.RULE_SPAWN_RADIUS).set(0, null);
            create.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            create.setFocused(null);
            create.keyPressed(257, 0, 0);
        } else if (stage == 2 && mc.screen == null && mc.player != null && mc.level != null && !mc.isPaused()) {
            long now = System.nanoTime();
            if (FRESH_TRAVEL) {
                freshTravel(mc, event, now);
                return;
            }
            if (REAL && entered==0) {
                entered=now;
                System.out.println("PROBE world "+mc.options.enableVsync().get()+" "+mc.options.framerateLimit().get());
            }
            if (entered == 0) {
                // Exercise transformations only. Never initialize or register dormant handlers.
                for (String target : new String[]{
                        "nl.smartstreamlabs.sbwdroneconfig.DroneEngineSoundClient",
                        "nl.smartstreamlabs.sbwdroneconfig.LucasDroneSoundManager",
                        "starlight_lnk.tacz_x_guns_lights_addon.integration.tacz.BulletTrailEmitter"}) {
                    try {
                        Class.forName(target,false,getClass().getClassLoader());
                        System.out.println("PROBE linked "+target);
                    } catch (ClassNotFoundException e) {
                        throw new IllegalStateException(e);
                    }
                }
                {
                    var manager=mc.getModelManager();
                    var model=manager.getModel(potato());
                    System.out.println("PROBE potato "+model.getClass().getName()+" particle="+
                        model.getParticleIcon().contents().name()+" missing="+(model==manager.getMissingModel()));
                }
                entered = now;
                System.out.println("PROBE world " + mc.options.enableVsync().get() + " " + mc.options.framerateLimit().get());
            }
            if (!REAL && origin == null && now-entered >= 3_000_000_000L) stageScene(mc);
            if (Boolean.getBoolean("probe.smoke")) {
                if (!placed || now-entered<20_000_000_000L) return;
                if (count==0 || count==120) census(mc);
                if (count%30==0) {
                    var c=mc.gameRenderer.getMainCamera();
                    System.out.println("PROBE motion "+count+" "+c.getPosition()+" "+c.getYRot()+" "+c.getXRot());
                    try (var image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                        image.writeToFile(Path.of(count==120 ? "smoke.png" : "view"+count+".png"));
                    } catch (java.io.IOException e) { throw new IllegalStateException(e); }
                }
                if (count==60) {
                    try { Class.forName("dev.spiral.opt.Retained").getMethod("clear").invoke(null); }
                    catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                    System.out.println("PROBE invalidated");
                }
                if (++count<=120) {
                    travel=Math.min(1,Math.min(count,120-count)/45f);
                    return;
                }
                stage++;
                System.out.println("PROBE smoke complete");
                mc.stop();
                return;
            }
            if (REAL || !placed || (last==0 && now-entered<30_000_000_000L)) return;
            if (last==0) {
                census(mc);
                var camera=mc.gameRenderer.getMainCamera();
                System.out.println("PROBE camera "+camera.getPosition()+" "+camera.getXRot()+" "+camera.getYRot());
                now=System.nanoTime();
                System.out.println("PROBE sampleStartMs "+System.currentTimeMillis());
                entered=now;
            } else frames[count++]=now-last;
            last=now;
            if (now-entered>=20_000_000_000L && count>0) {
                stage++;
                System.out.println("PROBE sampleEndMs "+System.currentTimeMillis());
                census(mc);
                finishTiming();
                try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    image.writeToFile(Path.of(System.getProperty("probe.tag")+".png"));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                mc.stop();
            }
        }
    }

    // The fresh client starts on the ground. Move once, on the integrated
    // server, then let normal creative forward input drive the entire sample.
    private long flightStart, flightEnd;
    private boolean requested;
    private void freshTravel(Minecraft mc, RenderFrameEvent.Post event, long now) {
        if (flightEnd != 0) {
            // Leave frames on both sides of the window for the external logger.
            if (now-flightEnd >= 1_500_000_000L) {
                stage = 3;
                mc.stop();
            }
            return;
        }
        if (entered == 0) {
            entered = now;
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            System.out.println("PROBE world " + mc.options.enableVsync().get() + " " + mc.options.framerateLimit().get());
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null || !player.isCreative() || !player.mayFly()) return;
                player.connection.teleport(player.getX(), player.getY()+48, player.getZ(), 0, 28);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
            });
            return;
        }
        if (!requested) {
            if (now-entered < 30_000_000_000L || !mc.player.getAbilities().flying
                    || !mc.levelRenderer.hasRenderedAllSections()) return;
            requested = true;
            var target = mc.getMainRenderTarget();
            System.out.println("PROBE framebuffer " + target.width + " " + target.height);
            snapshot();
            System.out.println("PROBE freshReady");
            return;
        }
        if (!answered) return;
        if (routeEnd == 0 || now >= routeEnd || !mc.player.getAbilities().flying) {
            mc.options.keyUp.setDown(false);
            System.out.println("PROBE route blocked");
            mc.stop();
            return;
        }
        if (now < routeEnd-27_000_000_000L) return;
        if (flightStart == 0) {
            flightStart = now;
            System.out.println("PROBE sampleStartMs " + System.currentTimeMillis());
        }
        route(event);
        if (now-flightStart >= 25_000_000_000L) {
            mc.options.keyUp.setDown(false);
            flightEnd = now;
            System.out.println("PROBE sampleEndMs " + System.currentTimeMillis());
            snapshot();
            System.out.println("PROBE GL_ERROR " + glGetError());
            try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                image.writeToFile(Path.of("endpoint.png"));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
