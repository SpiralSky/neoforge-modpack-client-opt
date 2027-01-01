package dev.spiral.opt;

import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Pinned 26.6.0. Keep the original local definitions and both framebuffer binds. */
final class MinimapFboPatch {
    static final String SHA = "d3398221b2262abfe2d394b588122e5b3fd2e4d8c4bf66a5fd357352fcf51b2e";
    static final String RENDERER = "xaero/common/minimap/render/MinimapFBORenderer";
    private static final String BRIDGE = "dev/spiral/opt/MinimapFboBridge";
    private static final String FIELD = "opt$fbo";
    private static final String SESSION = "Lxaero/hud/minimap/module/MinimapSession;";
    private static final String FBO = "Lxaero/common/graphics/ImprovedFramebuffer;";
    private static final String HUD = "Lxaero/common/HudMod;";

    private static MethodNode method(ClassNode c, String name, String desc) {
        return c.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc))
                .findFirst().orElseThrow(() -> new IllegalStateException(name));
    }

    private static InsnList bridge() {
        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, RENDERER, FIELD, "L"+BRIDGE+";"));
        return code;
    }

    private static InsnList call(String name) {
        var code = bridge();
        code.add(new MethodInsnNode(INVOKEVIRTUAL, BRIDGE, name, "()V", false));
        return code;
    }

    static void apply(ClassNode c) {
        if (!RENDERER.equals(c.name) || c.fields.stream().anyMatch(f -> f.name.equals(FIELD)))
            throw new IllegalArgumentException(c.name);
        var render = method(c, "renderChunksToFBO", "("+SESSION+"Lnet/minecraft/client/gui/GuiGraphics;"
                +"Lxaero/common/minimap/MinimapProcessor;Lnet/minecraft/world/phys/Vec3;"
                +"Lnet/minecraft/resources/ResourceKey;DIFIZZIDDZLxaero/common/graphics/CustomVertexConsumers;)V");
        var ctor = c.methods.stream().filter(m -> m.name.equals("<init>")).findFirst().orElseThrow();
        var load = method(c, "loadFrameBuffer", "(Lxaero/common/minimap/MinimapProcessor;)V");
        var delete = method(c, "deleteFramebuffers", "()V");
        patch(render);
        c.fields.add(new FieldNode(ACC_PRIVATE | ACC_FINAL, FIELD, "L"+BRIDGE+";", null, null));
        var init = new InsnList();
        init.add(new VarInsnNode(ALOAD, 0));
        init.add(new TypeInsnNode(NEW, BRIDGE));
        init.add(new InsnNode(DUP));
        init.add(new MethodInsnNode(INVOKESPECIAL, BRIDGE, "<init>", "()V", false));
        init.add(new FieldInsnNode(PUTFIELD, RENDERER, FIELD, "L"+BRIDGE+";"));
        ctor.instructions.insertBefore(next(ctor.instructions.getFirst(), RETURN, null), init);
        load.instructions.insert(call("invalidate"));
        delete.instructions.insert(call("invalidate"));
    }

    private static AbstractInsnNode next(AbstractInsnNode n, int opcode, String name) {
        for (; n != null; n = n.getNext())
            if (n.getOpcode() == opcode && (name == null || n instanceof MethodInsnNode m && m.name.equals(name)))
                return n;
        throw new IllegalStateException("Missing FBO anchor " + name);
    }

    private static void patch(MethodNode m) {
        var code = m.instructions;
        var flush = next(code.getFirst(), INVOKEVIRTUAL, "flush");
        var batch = next(flush, INVOKESTATIC, "triggerBatchingBuffersFlush");
        var bind = next(batch, INVOKEVIRTUAL, "bindAsMainTarget");
        var clear = next(bind, INVOKESTATIC, "glClear");
        var light = next(clear, INVOKESTATIC, "setupForFlatItems");
        var color = next(light, INVOKESTATIC, "_clearColor");
        var second = next(color, INVOKESTATIC, "_clear");
        var ortho = next(second, INVOKEVIRTUAL, "defaultOrtho");
        var push = next(ortho, INVOKEVIRTUAL, "pushMatrix");
        var buffers = next(push, INVOKEVIRTUAL, "getBetterPVPRenderTypeBuffers").getNext();
        if (!(buffers instanceof VarInsnNode v && v.getOpcode() == ASTORE && v.var == 47))
            throw new IllegalStateException("Unexpected buffer local");
        var end = next(buffers, INVOKEVIRTUAL, "endBatch");
        var unbind = next(end, INVOKEVIRTUAL, "unbindWrite");
        if (!(end.getPrevious() instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == 47))
            throw new IllegalStateException("Unexpected batch end");

        int hit = m.maxLocals++;
        var guard = bridge();
        guard.add(new VarInsnNode(ALOAD, 0));
        guard.add(new VarInsnNode(ALOAD, 0));
        guard.add(new FieldInsnNode(GETFIELD, RENDERER, "modMain", HUD));
        guard.add(new VarInsnNode(ALOAD, 0));
        guard.add(new FieldInsnNode(GETFIELD, RENDERER, "scalingFramebuffer", FBO));
        guard.add(new VarInsnNode(ALOAD, 1));
        guard.add(new VarInsnNode(ILOAD, 8));
        guard.add(new VarInsnNode(ILOAD, 11));
        guard.add(new VarInsnNode(ILOAD, 18));
        guard.add(new VarInsnNode(DLOAD, 29));
        guard.add(new VarInsnNode(ILOAD, 31));
        guard.add(new VarInsnNode(ILOAD, 32));
        guard.add(new MethodInsnNode(INVOKEVIRTUAL, BRIDGE, "tryReuse",
                "(L"+RENDERER+";"+HUD+FBO+SESSION+"IZZDII)Z", false));
        guard.add(new VarInsnNode(ISTORE, hit));
        var afterClear = new LabelNode();
        guard.add(new VarInsnNode(ILOAD, hit));
        guard.add(new JumpInsnNode(IFNE, afterClear));
        code.insert(bind, guard);
        code.insert(clear, afterClear);

        var afterSecond = new LabelNode();
        var skip = new InsnList();
        skip.add(new VarInsnNode(ILOAD, hit));
        skip.add(new JumpInsnNode(IFNE, afterSecond));
        code.insert(color, skip);
        code.insert(second, afterSecond);

        // Both paths execute 250–375 unchanged. Mirror drawMinimap's final disableBlend,
        // then rejoin at 1414 for the shared batch drain, unbind and rotation pass.
        var draw = new LabelNode();
        var drain = new LabelNode();
        var branch = new InsnList();
        branch.add(new VarInsnNode(ILOAD, hit));
        branch.add(new JumpInsnNode(IFEQ, draw));
        branch.add(new MethodInsnNode(INVOKESTATIC, "com/mojang/blaze3d/systems/RenderSystem",
                "disableBlend", "()V", false));
        branch.add(new JumpInsnNode(GOTO, drain));
        branch.add(draw);
        code.insert(buffers, branch);
        code.insertBefore(load, drain);
        code.insert(unbind, call("remember"));
        m.maxStack = Math.max(m.maxStack, 12);
    }
}
