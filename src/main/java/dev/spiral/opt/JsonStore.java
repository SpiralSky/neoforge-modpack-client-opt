package dev.spiral.opt;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import static java.nio.charset.StandardCharsets.UTF_16BE;

/** One bounded snapshot per reload. No mutable Gson objects survive their caller. */
public final class JsonStore {
    private static final int MAGIC = 0x674a5301, LIMIT = 32 << 20, ENTRY = 256 << 10;
    private static volatile JsonStore active;
    private static final Path FILE = Path.of("cache/iliekguns67/resources.bin");
    private final Path file;
    private final Map<String, byte[]> records = new ConcurrentHashMap<>();
    private final Map<String,String> strings = new ConcurrentHashMap<>();
    private int bytes;
    private volatile boolean dirty;

    public static boolean enabled() { return active != null; }
    public static JsonStore begin() {
        return active = new JsonStore(FILE);
    }

    public void finish(boolean success) {
        if (active != this) return;
        active = null;
        strings.clear();
        if (success && dirty) Thread.startVirtualThread(this::save);
        else records.clear();
    }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    JsonStore(Path file) {
        this.file = file;
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != MAGIC) return;
            int count = in.readInt();
            if (count < 0 || count > 65536) return;
            for (int i=0; i<count; i++) {
                byte[] key = new byte[32], check = new byte[32];
                in.readFully(key);
                int size = in.readInt();
                if (size <= 0 || size > ENTRY || bytes + size > LIMIT) break;
                in.readFully(check);
                byte[] data = new byte[size];
                in.readFully(data);
                if (Arrays.equals(check, checksum(key,data))) {
                    records.put(HexFormat.of().formatHex(key),data);
                    bytes += size;
                }
            }
        } catch (IOException | SecurityException ignored) { /* absent or incomplete snapshot */ }
    }

    private static byte[] checksum(byte[] key, byte[] data) {
        var hash = sha();
        hash.update(key);
        return hash.digest(data);
    }

    void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(),"resources",".tmp");
            try {
                try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                    out.writeInt(MAGIC);
                    out.writeInt(records.size());
                    for (var entry : records.entrySet()) {
                        byte[] key = HexFormat.of().parseHex(entry.getKey()), data = entry.getValue();
                        out.write(key);
                        out.writeInt(data.length);
                        out.write(checksum(key,data));
                        out.write(data);
                    }
                }
                Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(tmp); }
        } catch (IOException | SecurityException e) { Profile.count("jsonWriteError"); }
        finally { records.clear(); }
    }

    public static JsonObject parse(Reader reader, Function<Reader,JsonObject> original) {
        var store = active;
        return store == null || Thread.currentThread().getName().equals("Server thread")
            ? original.apply(reader) : store.read(reader,original);
    }

    JsonObject read(Reader reader, Function<Reader,JsonObject> parse) {
        StringBuilder writer = new StringBuilder();
        try {
            char[] chunk = new char[1024];
            int n;
            while ((n = reader.read(chunk)) >= 0) {
                writer.append(chunk,0,n);
                if (writer.length() > ENTRY) {
                    var prefix = new StringReader(writer.toString());
                    return parse.apply(new FilterReader(reader) {
                        @Override public int read(char[] dst, int offset, int len) throws IOException {
                            int count = prefix.read(dst,offset,len);
                            return count < 0 ? super.read(dst,offset,len) : count;
                        }
                        @Override public int read() throws IOException {
                            int c = prefix.read();
                            return c < 0 ? super.read() : c;
                        }
                    });
                }
            }
        } catch (IOException e) { throw new JsonIOException(e); }
        String source = writer.toString();
        String key = HexFormat.of().formatHex(sha().digest(source.getBytes(UTF_16BE)));
        byte[] data = records.get(key);
        if (data != null) {
            try {
                var in = new DataInputStream(new ByteArrayInputStream(data));
                JsonObject result = decode(in,0).getAsJsonObject();
                if (in.available() == 0) {
                    Profile.count("jsonHit");
                    return result;
                }
            } catch (IOException | RuntimeException ignored) { /* parse original */ }
        }
        JsonObject result = parse.apply(new StringReader(source));
        try {
            var buffer = new ByteArrayOutputStream();
            encode(new DataOutputStream(buffer),result,0);
            synchronized (this) {
                if (buffer.size() <= ENTRY && bytes + buffer.size() <= LIMIT && records.size() < 65536) {
                    records.put(key,buffer.toByteArray());
                    bytes += buffer.size();
                    dirty = true;
                }
            }
        } catch (IOException ignored) { /* large string or nesting */ }
        Profile.count("jsonMiss");
        return result;
    }

    private String pool(String s) {
        return s.length() > 128 || strings.size() >= 32768 ? s : strings.computeIfAbsent(s,k -> k);
    }

    private static void encode(DataOutputStream out, JsonElement value, int depth) throws IOException {
        if (depth > 96) throw new IOException();
        if (value.isJsonObject()) {
            out.writeByte(1);
            out.writeInt(value.getAsJsonObject().size());
            for (var field : value.getAsJsonObject().entrySet()) {
                out.writeUTF(field.getKey());
                encode(out,field.getValue(),depth+1);
            }
        } else if (value.isJsonArray()) {
            out.writeByte(2);
            out.writeInt(value.getAsJsonArray().size());
            for (var item : value.getAsJsonArray()) encode(out,item,depth+1);
        } else if (value.isJsonNull()) out.writeByte(3);
        else if (value.getAsJsonPrimitive().isBoolean()) out.writeByte(value.getAsBoolean()?4:5);
        else {
            out.writeByte(value.getAsJsonPrimitive().isNumber()?6:7);
            out.writeUTF(value.getAsString());
        }
    }

    private JsonElement decode(DataInputStream in, int depth) throws IOException {
        if (depth > 96) throw new IOException();
        return switch (in.readUnsignedByte()) {
            case 1 -> {
                JsonObject object = new JsonObject();
                for (int n=in.readInt(); n>0; n--) object.add(pool(in.readUTF()),decode(in,depth+1));
                yield object;
            }
            case 2 -> {
                JsonArray array = new JsonArray();
                for (int n=in.readInt(); n>0; n--) array.add(decode(in,depth+1));
                yield array;
            }
            case 3 -> JsonNull.INSTANCE;
            case 4 -> new JsonPrimitive(true);
            case 5 -> new JsonPrimitive(false);
            case 6 -> new JsonPrimitive(new JsonPrimitive(in.readUTF()).getAsNumber());
            case 7 -> new JsonPrimitive(pool(in.readUTF()));
            default -> throw new IOException();
        };
    }
}
