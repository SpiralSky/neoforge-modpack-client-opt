package dev.spiral.opt;

import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import java.lang.invoke.MethodHandles;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class FogArgumentsTest {
    public record Pack(Object queue,Object section,int directions,int frame) {
        static int calls;
        public static Pack of(Object q,Object s,int d,int f) {
            calls++;
            return new Pack(q,s,d,f);
        }
        public Object $0() { return queue; }
        public Object $1() { return section; }
        public int $2() { return directions; }
        public int $3() { return frame; }
    }
    public static class Visitor {
        public static final ThreadLocal<Object> EXPANDED_CYLINDRICAL_ORIGIN=new ThreadLocal<>();
        static Pack received;
        static boolean expanded;
        public static void visitNeighbors(Object q,Object s,int d,int f) {
            received=new Pack(q,s,expanded ? d|3 : d,f);
        }
        public static void mark(Pack pack) { expanded=true; }
    }

    @Test public void expandedTraversalKeepsHandlerAndOperands() throws Exception {
        String name="dev/spiral/opt/CullerFixture";
        String owner=Type.getInternalName(Visitor.class);
        String args="org/spongepowered/asm/synthetic/args/Args$5";
        String params="(Ljava/lang/Object;Ljava/lang/Object;II)";
        String handler="modifyArgs$test$sodiumExtra$allowExpandedCylindricalVerticalTraversal";
        var node=new ClassNode();
        node.visit(V21,ACC_PUBLIC,name,null,owner,null);
        var h=node.visitMethod(ACC_STATIC,handler,"(L"+args+";)V",null,null);
        h.visitFieldInsn(GETSTATIC,name,"EXPANDED_CYLINDRICAL_ORIGIN","Ljava/lang/ThreadLocal;");
        h.visitMethodInsn(INVOKEVIRTUAL,"java/lang/ThreadLocal","get","()Ljava/lang/Object;",false);
        var done=new Label();
        h.visitJumpInsn(IFNULL,done);
        h.visitVarInsn(ALOAD,0);
        h.visitMethodInsn(INVOKESTATIC,owner,"mark","(L"+args+";)V",false);
        h.visitLabel(done);
        h.visitInsn(RETURN);
        var m=node.visitMethod(ACC_PUBLIC|ACC_STATIC,"processQueue",params+"V",null,null);
        for (int i=0;i<4;i++) m.visitVarInsn(i<2 ? ALOAD : ILOAD,i);
        m.visitMethodInsn(INVOKESTATIC,args,"of",params+"L"+args+";",false);
        m.visitInsn(DUP);
        m.visitMethodInsn(INVOKESTATIC,name,handler,"(L"+args+";)V",false);
        for (int i=0;i<4;i++) {
            if (i<3) m.visitInsn(DUP);
            m.visitMethodInsn(INVOKEVIRTUAL,args,"$"+i,i<2 ? "()Ljava/lang/Object;" : "()I",false);
            if (i<3) m.visitInsn(SWAP);
        }
        m.visitMethodInsn(INVOKESTATIC,name,"visitNeighbors",params+"V",false);
        m.visitInsn(RETURN);
        assertTrue(FlightPatch.fog(node));
        var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(new ClassRemapper(writer,new SimpleRemapper(args,Type.getInternalName(Pack.class))));
        var run=MethodHandles.lookup().defineClass(writer.toByteArray())
            .getMethod("processQueue",Object.class,Object.class,int.class,int.class);
        try {
            for (boolean expanded:new boolean[]{false,true,false}) {
                Visitor.expanded=false;
                Pack.calls=0;
                if (expanded) Visitor.EXPANDED_CYLINDRICAL_ORIGIN.set(new Object());
                else Visitor.EXPANDED_CYLINDRICAL_ORIGIN.remove();
                run.invoke(null,"queue","section",8,17);
                assertEquals(new Pack("queue","section",expanded ? 11 : 8,17),Visitor.received);
                assertEquals(expanded ? 1 : 0,Pack.calls);
            }
        } finally {
            Visitor.EXPANDED_CYLINDRICAL_ORIGIN.remove();
        }
    }
}
