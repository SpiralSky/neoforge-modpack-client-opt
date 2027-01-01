package dev.spiral.opt;

import java.util.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Archive gates and post-merge checks for the optional measurement arms. */
final class KitPatch {
    record Hook(String flag,String mod,String owner,String methods,String hash) {
        List<String> dependencies() {
            return mod.equals("superbwarfare") ? List.of(mod,"curios") : List.of(mod);
        }
        boolean requested(Properties p,String target) {
            if (!target.equals(owner) || !Boolean.parseBoolean(p.getProperty("enabled"))
                    || !Boolean.parseBoolean(p.getProperty(flag))) return false;
            for (String id:p.getProperty("excludedMods","").split(","))
                if (dependencies().contains(id.strip())) return false;
            return true;
        }
        List<MethodNode> select(ClassNode node) {
            List<MethodNode> result=new ArrayList<>();
            for (String name:methods.split(",")) {
                var matches=node.methods.stream().filter(m -> m.name.equals(name) && (m.access & ACC_BRIDGE)==0).toList();
                if (matches.size()!=1) return List.of();
                result.add(matches.getFirst());
            }
            return result;
        }
    }
    static final Map<String,String> PINS=Map.of(
        "mtr","ff2b753d03f2bcc000d053a9014e4250c8ba720daa9b69b6899fe7dc26be1efa",
        "create","ef87fe5709f1ba1f5b8bb20a2925b5afb4669e178fd6d8bf10c167759eefe37a",
        "iris","60d5f8bf52f25e9986440f4a4270a6bd986d9cff994510e1108ac1547063b314",
        "curios","84188457b9ef22e74113f1856fca7ffeb1195445627bfdf976f2e3006f0f3f5b",
        "superbwarfare","f1003f5e6b9d8a6c5e27592aa33df9b88c87b71ff3b5e623f4224222ae140535",
        "emi","b68691f94f0727fc517cac2ab55bd6658d1179cc8cc715fe610b60c37469bc4c");
    static final Map<String,Hook> HOOKS=Map.ofEntries(
        Map.entry("MtrClientLookupMixin",new Hook("mtrFastPath","mtr",
                "org.mtr.MTRClient",
                "findStation,findClosePlatform,lambda$findStation$66,lambda$findClosePlatform$67,lambda$findClosePlatform$68",
                "feeef471c48961d1a79f2ac9bcf8f9e8e458f15d21764903f431b160bcb78941")),
        Map.entry("MtrRenderVehiclesMixin",new Hook("mtrConnectionLight","mtr",
                "org.mtr.render.RenderVehicles",
                "renderConnection",
                "4182eecd88d2f067397e29b8c2280fe1aa7e46bf47909cd2b31ba33908b23cb3")),
        Map.entry("CreateKineticRendererMixin",new Hook("createFastPath","create",
                "com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer",
                "getRenderType",
                "b26b0dc2df6b1f8fb3b0860cf0af47fade40251b5fc50a75ccd42ece50bcae38")),
        Map.entry("IrisPhaseOpt",new Hook("irisPhaseLabels","iris",
                "net.irisshaders.iris.pipeline.IrisRenderingPipeline",
                "setPhase",
                "ed98bf32f940c625f9eaeef2a54e2e5cae18d41154a54f6a5d2dd7bdb9f80b17")),
        Map.entry("IrisShadowOpt",new Hook("irisShadowOpt","iris",
                "net.irisshaders.iris.shadows.ShadowRenderer",
                "renderShadows",
                "1d7df393e682210114b65c06d2f5e35ce5bd3add816b480683f203c7364f6ea2")),
        Map.entry("CuriosRendererAccessor",new Hook("curiosFastRender","curios",
                "top.theillusivec4.curios.api.client.CuriosRendererRegistry",
                "getRenderer",
                "3ca10bd6f0289b1350e016b68fc50939ece8566e80d4f5950c9346911cb55a65")),
        Map.entry("CuriosLayerOpt",new Hook("curiosFastRender","curios",
                "top.theillusivec4.curios.client.render.CuriosLayer",
                "render,lambda$render$0,lambda$render$1,lambda$render$2",
                "5061820dc47a3cc03987329be585a1c869e00071b97068b8a2fbcae17ad3aa20")),
        Map.entry("SbwClientOpt",new Hook("sbwClientOpt","superbwarfare",
                "com.atsuishio.superbwarfare.event.ClientEventHandler",
                "isProne,handleClientTick,hasThermalImagingGoggles,hasThermalImagingGoggles$lambda$0,hasThermalImagingGoggles$lambda$2",
                "ffd26667aa275d38bf9bfc60a93cd5e34598fb852d87327cdd83ff7b12752a08")),
        Map.entry("EmiSearchOpt",new Hook("emiSearchPool","emi",
                "dev.emi.emi.search.EmiSearch",
                "search",
                "2fa919a5e53d768d835240e2e745a6269ab0319fbc675e8c0680ae4b945f3e1c")));

    // Retain the original Flywheel redirect and its control when the new flag is off.
    static void numbered(ClassNode node) {
        for (var method:node.methods) for (var n:method.instructions)
            if (n instanceof MethodInsnNode call && call.getOpcode()==INVOKESTATIC
                    && call.owner.equals("dev/spiral/opt/FrameVisibility") && call.name.equals("translated")
                    && call.desc.equals("(Lorg/joml/Matrix4fc;)Lorg/joml/FrustumIntersection;")) {
                call.name="numbered";
                if (HotCaches.COUNT) System.out.println("OPT applied frameGeneration");
            }
    }

    // Indices count real instructions only, after matching the whole method,
    // including descriptors, branches, constants and lambda bootstrap arguments.
    static boolean apply(String name, ClassNode node) {
        var hook=HOOKS.get(name);
        if (hook==null || !node.name.equals(hook.owner.replace('.','/'))) return false;
        var methods=hook.select(node);
        if (methods.isEmpty()) return false;
        for (var method:methods)
            if (method.tryCatchBlocks.size()!=(name.equals("EmiSearchOpt") ? 2 : 0)) return false;
        try {
            if (!hook.hash.equals(CurioKeyPatch.fingerprint(methods.toArray(MethodNode[]::new)))) return false;
        } catch (java.security.NoSuchAlgorithmException | RuntimeException invalid) { return false; }
        var m=methods.getFirst();
        var code=ops(m);
        switch (name) {
            case "CuriosRendererAccessor" -> {
                // Mixin generates the static accessor. No change to getRenderer itself.
                return node.fields.stream().anyMatch(f -> f.name.equals("RENDERERS")
                        && f.desc.equals("Ljava/util/Map;") && (f.access & ACC_STATIC)!=0);
            }
            case "CuriosLayerOpt" -> {
                var body=m.instructions;
                body.clear();
                body.add(new VarInsnNode(ALOAD,0));
                body.add(new FieldInsnNode(GETFIELD,node.name,"renderLayerParent",
                        "Lnet/minecraft/client/renderer/entity/RenderLayerParent;"));
                for (int i=1;i<=10;i++) body.add(new VarInsnNode(i==3 ? ILOAD : i>=5 ? FLOAD : ALOAD,i));
                body.add(call("CuriosRender","render","(Lnet/minecraft/client/renderer/entity/RenderLayerParent;"+m.desc.substring(1)));
                body.add(new InsnNode(RETURN));
                m.localVariables=null;
            }
            case "MtrClientLookupMixin" -> {
                for (var lookup:methods.subList(0,2)) {
                    var body=lookup.instructions;
                    body.clear();
                    body.add(new VarInsnNode(ALOAD,0));
                    boolean station=lookup==m;
                    if (!station) {
                        body.add(new VarInsnNode(ILOAD,1));
                        body.add(new VarInsnNode(ALOAD,2));
                    }
                    body.add(call("MtrLookup",lookup.name,lookup.desc));
                    body.add(new InsnNode(station ? ARETURN : RETURN));
                    lookup.localVariables=null;
                }
            }
            case "MtrRenderVehiclesMixin" -> {
                // Consume all three doubles and the original level in one scoped call.
                replace(m,133,143,call("ConnectionLight","sample","(DDDLnet/minecraft/client/multiplayer/ClientLevel;)I"));
                m.instructions.insertBefore(ops(m).get(133),new VarInsnNode(ALOAD,25));
                m.maxStack++;
            }
            case "CreateKineticRendererMixin" -> replace(m,7,10,call("KineticRandom","types",
                    "(Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/neoforged/neoforge/client/ChunkRenderTypeSet;"));
            case "IrisShadowOpt" -> {
                // Keep the fresh first list. Only render-buffer field accessors intervene.
                for (int i=43;i<=46;i++) m.instructions.remove(code.get(i));
            }
            case "IrisPhaseOpt" -> {
                String desc="(Lnet/irisshaders/iris/pipeline/WorldRenderingPhase;)Ljava/lang/String;";
                replace(m,50,56,call("PhaseTable","normal",desc));
                replace(m,37,44,call("PhaseTable","shadow",desc));
            }
            case "SbwClientOpt" -> {
                // Initialize local 2 on the cold branch to preserve the existing verifier frame.
                var guard=new InsnList();
                guard.add(new InsnNode(ACONST_NULL));
                guard.add(new VarInsnNode(ASTORE,2));
                for (int i=27;i<=29;i++) {
                    m.instructions.remove(code.get(i));
                    guard.add(code.get(i));
                }
                m.instructions.insertBefore(code.get(15),guard);
                replace(methods.get(1),40,41,call("Warfare","tick","(Lnet/minecraft/world/entity/player/Player;)V"));
                // Keep MinecraftUtil and CuriosApi calls, including their original null behavior.
                replace(methods.get(2),3,14,call("Warfare","thermal","(Ljava/util/Optional;)Z"));
            }
            case "EmiSearchOpt" -> {
                // Leave private SearchWorker construction, lock and currentWorker publication intact.
                replace(m,12,21,call("EmiDispatch","submit","(Ljava/lang/Runnable;)V"));
                m.instructions.insertBefore(ops(m).get(12),new VarInsnNode(ALOAD,2));
            }
            default -> { return false; }
        }
        return true;
    }

    private static MethodInsnNode call(String owner,String name,String desc) {
        return new MethodInsnNode(INVOKESTATIC,"dev/spiral/opt/"+owner,name,desc,false);
    }
    private static List<AbstractInsnNode> ops(MethodNode m) {
        return Arrays.stream(m.instructions.toArray()).filter(n -> n.getOpcode()>=0).toList();
    }
    private static void replace(MethodNode m,int start,int end,MethodInsnNode call) {
        var code=ops(m);
        m.instructions.insertBefore(code.get(start),call);
        for (int i=start;i<=end;i++) m.instructions.remove(code.get(i));
    }
}
