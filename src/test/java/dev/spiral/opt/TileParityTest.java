package dev.spiral.opt;

import java.awt.Color;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.ClassNode;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

/** Run archived MTR code unchanged except for the GL-facing drawing sink. */
public class TileParityTest {
    record Span(int x,int y,int width,int argb) {}
    public static final class Drawing {
        private final AsyncMapLight.Draw out;
        private int x,y,w;
        private Color color;
        public Drawing(AsyncMapLight.Draw out) { this.out=out; }
        public Drawing setVerticesWH(double x,double y,double w,double h) {
            assertEquals(1,h,0);
            this.x=(int)x; this.y=(int)y; this.w=(int)w;
            return this;
        }
        public Drawing setVertices(double x,double y,double w,double h) {
            return setVerticesWH(x,y,w,h);
        }
        public Drawing setColor(Color c) { color=c; return this; }
        public Drawing setColor(int c) { return setColor(new Color(c,true)); }
        public void draw() { out.run(x,y,w,color); }
    }

    @Test public void archivedDrawOrder() throws Exception {
        var node = new ClassNode();
        try (var jar = new JarFile(System.getProperty("flight.mtr"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry("org/mtr/map/MapTileResource.class")))
                .accept(node,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        var source = node.methods.stream().filter(m->m.name.equals("lambda$dataUpdated$0")).findFirst().orElseThrow();
        var remap = new SimpleRemapper(Map.of("org/mtr/tool/Drawing",Type.getInternalName(Drawing.class),
            "com/mojang/blaze3d/vertex/VertexConsumer",Type.getInternalName(AsyncMapLight.Draw.class)));
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(V21,ACC_PUBLIC,"dev/spiral/opt/ArchivedTile",null,"java/lang/Object",null);
        source.accept(new MethodRemapper(writer.visitMethod(ACC_PUBLIC|ACC_STATIC,"render",
            remap.mapMethodDesc(source.desc),null,null),remap));
        writer.visitEnd();
        var render = MethodHandles.lookup().defineClass(writer.toByteArray())
            .getMethod("render",byte[].class,boolean[].class,AsyncMapLight.Draw.class);
        var queue = new AsyncMapLight(2,Runnable::run);
        var random = new Random(19);
        for (int i=0; i<32; i++) {
            byte[] input = new byte[i*100];
            random.nextBytes(input);
            if (i==1) Arrays.fill(input,(byte)0);
            var actual = new ArrayList<Span>();
            AsyncMapLight.Draw draw = (x,y,w,c)->actual.add(new Span(x,y,w,c.getRGB()));
            var empty = new boolean[]{true};
            render.invoke(null,input,empty,draw);
            if (empty[0]) assertEquals(List.of(new Span(0,0,1,0)),actual);
            // The dummy transparent draw belongs to the client adapter.
            var expected = empty[0] ? List.of() : List.copyOf(actual);
            actual.clear();
            StructuralMicro.stock(input,draw);
            assertEquals(expected,actual);
            actual.clear();
            queue.offerTile(input);
            queue.tile(input).draw(draw);
            assertEquals(expected,actual);
        }
    }
}
