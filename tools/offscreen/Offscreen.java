package dev.spiral.opt;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipFile;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL33C.*;

// Supply only the world admission decision to the packaged Instances class.
// This test is outside all Gradle source sets and never shipped.
final class Retained {
    static boolean ENABLED=true, GPU=true;
    static boolean active() { return true; }
}

public final class Offscreen {
    static native boolean open();
    static String resource(ZipFile jar,String path) throws Exception {
        try (var in=jar.getInputStream(jar.getEntry("assets/minecraft/shaders/"+path))) {
            return new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
    }
    static int compile(int type,String source) {
        int shader=glCreateShader(type);
        glShaderSource(shader,source);
        glCompileShader(shader);
        if (glGetShaderi(shader,GL_COMPILE_STATUS)==0) throw new AssertionError(glGetShaderInfoLog(shader));
        return shader;
    }
    static ByteBuffer pixels() {
        var bytes=ByteBuffer.allocateDirect(64*32*4);
        glReadPixels(0,0,64,32,GL_RGBA,GL_UNSIGNED_BYTE,bytes);
        return bytes;
    }
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        if (!open()) throw new AssertionError("EGL pbuffer unavailable");
        GL.createCapabilities();
        System.out.println(glGetString(GL_RENDERER));
        String source;
        try (var jar=new ZipFile(args[1])) {
            String stock=resource(jar,"core/"+args[2]+".vsh");
            if (!Instances.shader(stock+" ").equals(stock+" ")) throw new AssertionError("custom shader");
            source=Instances.shader(stock);
            if (source.equals(stock)) throw new AssertionError("missing shader extension");
            for (String file:new String[]{"light.glsl","fog.glsl"})
                source=source.replace("#moj_import <"+file+">",resource(jar,"include/"+file).replace("#version 150",""));
        }
        int program=glCreateProgram();
        glAttachShader(program,compile(GL_VERTEX_SHADER,source));
        glAttachShader(program,compile(GL_FRAGMENT_SHADER,"#version 150\nout vec4 result; void main(){ result=vec4(1); }"));
        glLinkProgram(program);
        if (glGetProgrami(program,GL_LINK_STATUS)==0) throw new AssertionError(glGetProgramInfoLog(program));
        glUseProgram(program);
        for (String name:new String[]{"ModelViewMat","ProjMat"})
            glUniformMatrix4fv(glGetUniformLocation(program,name),false,new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1});
        var mesh=ByteBuffer.allocateDirect(8*36).order(ByteOrder.nativeOrder());
        for (int i=0;i<8;i++) {
            mesh.putFloat(i*36,(i<4 ? -.75f : .25f)+(i%4==1 || i%4==2 ? .5f : 0));
            mesh.putFloat(i*36+4,i%4<2 ? -.5f : .5f);
        }
        glBindVertexArray(glGenVertexArrays());
        glBindBuffer(GL_ARRAY_BUFFER,glGenBuffers());
        glBufferData(GL_ARRAY_BUFFER,mesh,GL_STATIC_DRAW);
        int position=glGetAttribLocation(program,"Position");
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position,3,GL_FLOAT,false,36,0L);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,glGenBuffers());
        glBufferData(GL_ELEMENT_ARRAY_BUFFER,new int[]{0,1,2,2,3,0,4,5,6,6,7,4},GL_STATIC_DRAW);
        glViewport(0,0,64,32);
        glClear(GL_COLOR_BUFFER_BIT);
        glDrawElements(GL_TRIANGLES,12,GL_UNSIGNED_INT,0L);
        var expected=pixels();
        glClear(GL_COLOR_BUFFER_BIT);
        int flag=glGetUniformLocation(program,"spiralInstanced");
        int vao=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        for (int i=0;i<260;i++) {
            if (!InstancePages.draw(mesh,null,2,flag,null)) throw new AssertionError("fallback");
            if (i%128==127) glFinish();
        }
        var actual=pixels();
        if (!expected.equals(actual) || actual.get(4*(16*64+16))==0 || actual.get(4*(16*64+48))==0 ||
                actual.get(4*(16*64+32))!=0 || InstancePages.draws!=260 || InstancePages.instances!=520 ||
                glGetUniformi(program,flag)!=0 || glGetInteger(GL_VERTEX_ARRAY_BINDING)!=vao)
            throw new AssertionError("instance output or state");
        var saved=new InstancePages.Saved();
        for (int i=0;i<6;i++) {
            glClear(GL_COLOR_BUFFER_BIT);
            if (!InstancePages.draw(mesh,null,2,flag,saved) || !expected.equals(pixels()))
                throw new AssertionError("retained pixels");
        }
        if (InstancePages.reused!=5) throw new AssertionError("saved command");
        InstancePages.clear();
        if (glGetError()!=GL_NO_ERROR) throw new AssertionError("retirement or GL error");
        System.out.println("PASS 260 indirect draws, identical pixels, VAO and uniform restored, retired, no GL errors");
    }
}
