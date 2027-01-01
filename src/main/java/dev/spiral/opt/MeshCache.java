package dev.spiral.opt;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;

public final class MeshCache {
    public record Mesh(String name, FloatBuffer data) {}
    private static final int MAX = 16 << 20;
    private final Path file;
    private final byte[] key;

    private static MessageDigest hash() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }

    public MeshCache(Path dir, String roster, String path, InputStream resource) throws IOException {
        byte[] id = hash().digest(path.getBytes(UTF_8));
        file = dir.resolve(HexFormat.of().formatHex(id) + ".bin");
        MessageDigest md = hash();
        md.update(id);
        md.update(("obj-v1\n" + roster + "\n").getBytes(UTF_8));
        resource.transferTo(new DigestOutputStream(OutputStream.nullOutputStream(), md));
        key = md.digest();
    }

    public List<Mesh> read() throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) > MAX) return null;
        byte[] bytes;
        try (var stream = Files.newInputStream(file)) { bytes = stream.readNBytes(MAX + 1); }
        if (bytes.length < 68 || bytes.length > MAX) return null;
        var md = hash();
        md.update(bytes, 32, bytes.length - 32);
        if (!Arrays.equals(md.digest(), Arrays.copyOf(bytes, 32))) return null;
        var in = new DataInputStream(new ByteArrayInputStream(bytes, 32, bytes.length - 32));
        if (!Arrays.equals(key, in.readNBytes(32))) return null;
        int count = in.readInt();
        if (count < 1 || count > 65536) return null;
        List<Mesh> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String name = in.readUTF();
            int n = in.readInt();
            if (n < 0 || n > in.available()/4) return null;
            FloatBuffer data = FloatBuffer.allocate(n);
            for (int j = 0; j < n; j++) data.put(Float.intBitsToFloat(in.readInt()));
            result.add(new Mesh(name, data.flip()));
        }
        return in.available() == 0 ? result : null;
    }

    public void write(List<Mesh> meshes) throws IOException {
        if (meshes.isEmpty() || meshes.size() > 65536) return;
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.write(key);
        out.writeInt(meshes.size());
        for (Mesh mesh : meshes) {
            FloatBuffer data = mesh.data().duplicate();
            if (data.position() != 0 || data.limit() != data.capacity()) return;
            out.writeUTF(mesh.name());
            out.writeInt(data.remaining());
            if (bytes.size() + 4L * data.remaining() + 32 > MAX) return;
            while (data.hasRemaining()) out.writeInt(Float.floatToRawIntBits(data.get()));
        }
        byte[] payload = bytes.toByteArray();
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "mesh", ".tmp");
        try {
            try (var stream = Files.newOutputStream(tmp)) {
                stream.write(hash().digest(payload));
                stream.write(payload);
            }
            Files.move(tmp, file, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
}
