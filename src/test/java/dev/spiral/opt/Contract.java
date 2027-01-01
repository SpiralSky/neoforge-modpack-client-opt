package dev.spiral.opt;

import java.io.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import com.google.gson.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

public final class Contract {
    static MeshCache cache(Path dir, String roster, int value) throws IOException {
        return new MeshCache(dir, roster, "/test.obj", new ByteArrayInputStream(new byte[]{(byte)value}));
    }

    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void mesh() throws Exception {
        Path dir = temp.getRoot().toPath();
        MeshCache cache = cache(dir,"a",1);
        assert cache.read() == null;
        FloatBuffer buffer = FloatBuffer.wrap(new float[]{1,-0f,Float.intBitsToFloat(0x7fc00001)});
        cache.write(List.of(new MeshCache.Mesh("first",buffer), new MeshCache.Mesh("二",buffer)));
        assert buffer.position() == 0;
        var result = cache.read();
        assert result.size() == 2 && result.get(1).name().equals("二");
        for (int i=0;i<3;i++)
            assert Float.floatToRawIntBits(result.getFirst().data().get(i)) == Float.floatToRawIntBits(buffer.get(i));
        result.getFirst().data().put(0,9);
        assert cache.read().getFirst().data().get(0) == 1;
        assert cache(dir,"b",1).read() == null && cache(dir,"a",2).read() == null;
        Path file;
        try (var files = Files.list(dir)) { file = files.findFirst().orElseThrow(); }
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length-1] ^= 1;
        Files.write(file,bytes);
        assert cache.read() == null;
        Files.write(file,new byte[2]);
        assert cache.read() == null;
    }

    @Test public void settings() throws Exception {
        Path dir = temp.getRoot().toPath();
        var config = dir.resolve("config.properties");
        Settings normal = Settings.load(config);
        assert !normal.cull() && !normal.profile() && !normal.cache() && !normal.json();
        var drops = new Settings(false,false,true);
        assert !drops.skipDrop(1024,false) && drops.skipDrop(1025,false) && !drops.skipDrop(1025,true);
        Files.writeString(config,"enabled=false\nprofile=true\nmtsCache=true\ncullDistantDrops=true\n");
        assert Settings.load(config).equals(new Settings(false,false,false));
        assert normal.compiled() && normal.defer() && !normal.adaptive();
        Files.writeString(config, "enabled=false\n" + Settings.DEFAULTS.substring(Settings.DEFAULTS.indexOf("profile")).replace("false","true"));
        assert Settings.load(config).equals(new Settings(false,false,false));
    }

    static JsonObject parse(Reader r) { return JsonParser.parseReader(r).getAsJsonObject(); }
    static JsonObject fail(Reader r) { throw new AssertionError("missed cache"); }

    @Test public void jsonRoundTrip() {
        Path dir = temp.getRoot().toPath();
        Path file = dir.resolve("roundtrip");
        var store = new JsonStore(file);
        String source = """
            {"parent":"create:block/二","a":[1e-6,-0,12345678901234567890,null,true,false,{},[]],"b":"create:block/二"}
            """;
        var original = store.read(new StringReader(source),Contract::parse);
        store.save();
        var warm = new JsonStore(file);
        var hit = warm.read(new StringReader(source),Contract::fail);
        assert hit.toString().equals(original.toString());
        assert hit.get("parent").getAsString() == hit.get("b").getAsString();
        hit.remove("a");
        assert warm.read(new StringReader(source),Contract::fail).has("a");
    }

    @Test public void jsonFallback() throws Exception {
        Path dir = temp.getRoot().toPath();
        Path file = dir.resolve("fallback");
        var store = new JsonStore(file);
        store.read(new StringReader("{}"),Contract::parse);
        store.save();
        var warm = new JsonStore(file);
        assert warm.read(new StringReader("{\"new\":2}"),Contract::parse).has("new");
        String oversized = " ".repeat(300000) + "{\"large\":1}";
        assert warm.read(new StringReader(oversized),Contract::parse).has("large");
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length-1] ^= 1;
        Files.write(file,bytes);
        int[] calls = {0};
        new JsonStore(file).read(new StringReader("{}"),r -> { calls[0]++; return parse(r); });
        assert calls[0] == 1;
        Files.write(file,new byte[2]);
        assert new JsonStore(file).read(new StringReader("{}"),Contract::parse).size() == 0;
        try {
            warm.read(new StringReader("{"),Contract::parse);
            throw new AssertionError("accepted malformed JSON");
        } catch (JsonSyntaxException expected) {}
    }

    @Test public void reloadLifecycle() {
        var first = JsonStore.begin();
        var second = JsonStore.begin();
        first.finish(false);
        assert JsonStore.enabled();
        second.finish(false);
        assert !JsonStore.enabled();
    }

    @Test public void drawReuse() {
        var registry = new DrawRegistry<String>(s -> s, String::length, String[]::new);
        for (var id : List.of("mtr","tacz","create","ae2","mekanism")) {
            var list = List.of(id,id);
            var draw = registry.compile(list);
            assert draw != null && draw == registry.compile(list);
            assert Arrays.asList(draw.geometry()).equals(list) && draw.tints()[1] == id.length();
            registry.clear();
            assert registry.compile(list) != draw;
        }
    }

    @Test public void drawFallback() {
        var registry = new DrawRegistry<String>(s -> s, s -> {
            if (s.equals("mtr")) throw new IllegalArgumentException();
            return -1;
        }, String[]::new);
        assert registry.compile(List.of("mtr")) == null;
        assert registry.compile(List.of("unknown")) == null;
        assert registry.compile(List.of("ae2","create")) == null;
        assert registry.compile(new ArrayList<>(List.of("ae2"))) == null;
        assert registry.compile(List.of("ae2")) != null;
    }

    @Test public void saturatedDrawsPreserveHotCommands() {
        var registry = new DrawRegistry<String>(s -> s,String::length,String[]::new);
        var hot = List.of("create");
        var batch = registry.compile(hot);
        for (int i=0;i<1023;i++) assert registry.compile(List.of("ae2")) != null;
        assert registry.compile(List.of("tacz")) == null;
        assert registry.compile(hot) == batch;
        registry.clear();
        assert registry.compile(List.of("tacz")) != null;
    }

    @Test public void pressure() {
        Budget b = new Budget();
        assert !Occlusion.hidden(new Object());
        assert !b.skip(1024,48,true) && b.skip(1025,48,true);
        for (int i=0;i<29;i++) b.frame(43_500_000);
        assert !b.skip(2305,48,false);
        b.frame(43_500_000);
        assert b.skip(2305,48,false) && !b.skip(2304,48,false);
        for (int i=0;i<30;i++) b.frame(8_000_000);
        assert !b.skip(2305,48,false);
    }
}
