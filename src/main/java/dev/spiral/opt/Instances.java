package dev.spiral.opt;

import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;
import org.lwjgl.opengl.GL;

public final class Instances {
    static long small,unsupported,sorted,entityPasses,itemPasses;

    // Nine divisor attributes contain four complete 36-byte NEW_ENTITY vertices.
    // Keep vanilla attributes active for ordinary draws using the same program.
    public static String shader(String source) {
        return GL.getCapabilities().OpenGL44 ? extend(source,variant(source)) : source;
    }
    public static int variant(String source) {
        if (!Retained.ENABLED || !Retained.GPU || !source.contains("in vec3 Position;")
                || ByteOrder.nativeOrder()!=ByteOrder.LITTLE_ENDIAN) return 0;
        String hash;
        try {
            hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ignored) { return 0; }
        boolean item=hash.equals("e4489a322847ed334b0989ff29d8fe3b279110921cdec5ec6a2b3e6b34ca0cbb");
        if (!item && !hash.equals("dca1070a742c07fd94fd56f620cccc0bd820694743f53b30cbedca9c4e34a284"))
            return 0;
        return item ? 2 : 1;
    }
    public static String extend(String source,int variant) {
        if (variant==0 || source.contains("spiralInstanced")) return source;
        boolean item=variant==2;
        var entry=java.util.regex.Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{").matcher(source);
        if (!entry.find()) return source;
        String body=source.substring(entry.end());
        for (String name:new String[]{"Position","Color","UV0","UV1","UV2","Normal"})
            body=body.replaceAll("\\b"+name+"\\b","spiral"+name);
        return source.substring(0,entry.start()).replaceFirst("#version\\s+(?:150|3[012]0)\\b","#version 330")+"""
            layout(location=6) in uvec4 spiralWords[9];
            uniform bool spiralInstanced;
            uint wordAt(int i) { return spiralWords[i/4][i%4]; }
            ivec2 shortsAt(uint u) { return ivec2(int(u<<16)>>16,int(u)>>16); }
            void main() {
                vec3 spiralPosition=Position, spiralNormal=Normal;
                vec4 spiralColor=Color;
                vec2 spiralUV0=UV0;
                ivec2 spiralUV2=UV2;
            """+(item ? "vec2 " : "ivec2 ")+"""
                 spiralUV1=UV1;
                if (spiralInstanced) {
                    int i=gl_VertexID*9;
                    spiralPosition=uintBitsToFloat(uvec3(wordAt(i),wordAt(i+1),wordAt(i+2)));
                    uint c=wordAt(i+3);
                    spiralColor=vec4(uvec4(c,c>>8,c>>16,c>>24)&255u)/255.0;
                    spiralUV0=uintBitsToFloat(uvec2(wordAt(i+4),wordAt(i+5)));
                    spiralUV1=
            """+(item ? "vec2 " : "ivec2 ")+"""
                    (shortsAt(wordAt(i+6)));
                    spiralUV2=shortsAt(wordAt(i+7));
                    uint n=wordAt(i+8);
                    spiralNormal=max(vec3(-1),vec3(ivec3(n<<24,n<<16,n<<8)>>24)/127.0);
                }
            """+body;
    }

    public static String counters() {
        return " instancedDraws="+InstancePages.draws+" instances="+InstancePages.instances+
            " callerNs="+InstancePages.callerNs+" joinNs="+InstancePages.joinNs+
            " workerNs="+InstancePages.workerNs+" prepWallNs="+InstancePages.waitNs+" glSubmitNs="+InstancePages.submitNs+
            " savedDraws="+InstancePages.reused+" busy="+InstancePages.busy+" refused="+InstancePages.refused+
            " small="+small+" shaderFallback="+unsupported+" sortedPasses="+sorted+
            " entityPasses="+entityPasses+" itemPasses="+itemPasses;
    }
}
