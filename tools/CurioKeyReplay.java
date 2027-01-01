import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.datafixers.util.Pair;
import dev.spiral.opt.CurioKeyPatch;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/** Offline only. See CURIO-KEY.md. No game or mod entry point is initialized. */
public final class CurioKeyReplay {
    private static final String CURIO="top/theillusivec4/curios/";
    private static final String CAP=CURIO+"common/capability/CurioInventoryCapability";
    private static final String CORE="net/minecraft/core/component/";
    private static final String ITEM_PATH="net/minecraft/world/item/";
    private static final String PARACHUTE="superbwarfare:parachute";
    private static final String SELF="CurioKeyReplay";
    private static Constructor<? extends Part> part;
    private static Constructor<? extends View> view;
    private static long trace;
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    // Lift the actual TypedDataComponent formatter and DataComponentMap.stream.
    // The type, value, registry and backing storage are controlled test inputs.
    interface Components extends Iterable<Part> {
        int size();
        boolean isEmpty();
        Stream<Part> stream();
    }
    static abstract class View implements Components {
        List<Part> values=new ArrayList<>();
        public int size() { trace=31*trace+1; return values.size(); }
        public Iterator<Part> iterator() { trace=31*trace+2; return values.iterator(); }
    }
    static class Part { Object type, value; }
    record Value(int index, String text) {
        public String toString() {
            trace=31*trace+index+10;
            if (text==null) throw new IllegalStateException("bad component");
            return text;
        }
    }
    interface Registry { String getKey(Object item); }
    static final Registry ITEM=item -> ((Item)item).id;
    static final class Item {
        String id=PARACHUTE;
        View components;
        int defaults;
        Item(int n) throws Exception {
            components=view.newInstance();
            for (int i=0;i<n;i++) {
                Part p=part.newInstance();
                p.type=new Value(2*i,"minecraft:component_"+i);
                p.value=new Value(2*i+1,"value");
                components.values.add(p);
            }
        }
        Stack getDefaultInstance() { defaults++; return new Stack(this); }
    }
    static final class Stack {
        final Item item;
        boolean open;
        Stack(Item item) { this.item=item; }
        boolean isEmpty() { return item==null; }
        Item getItem() { trace=31*trace+3; return item; }
        Components getComponents() { trace=31*trace+4; return item.components; }
        boolean getBoolean(String key) { check("Open".equals(key),"tag"); return open; }
    }
    static Stack getTag(Stack stack) { return stack; }
    static void checkNotNullExpressionValue(Object stack,String message) { Objects.requireNonNull(stack,message); }

    static void components(String neo,String vanilla) throws Exception {
        try (var nf=new JarFile(neo); var mc=new JarFile(vanilla)) {
            var formatter=MtrBytecode.read(mc,CORE+"TypedDataComponent",
                    "7da7c17322b4cb5b4979bddc4e2b7e9cb524be1c7eae25ea16e9c6d80c11dc0f");
            var map=MtrBytecode.read(nf,CORE+"DataComponentMap",
                    "6af876061dd9ce0c7bf4aa9a31c40dc45fdc2aeb61f5dd6fc7324eb4e29fc787");
            var typed=new MtrBytecode("ReplayPart",SELF+"$Part",Map.of(
                    formatter.name,"ReplayPart",CORE+"DataComponentType","java/lang/Object"));
            typed.copy(formatter,"toString()Ljava/lang/String;");
            part=typed.define().asSubclass(Part.class).getConstructor();
            var stream=new MtrBytecode("ReplayView",SELF+"$View",Map.of(map.name,SELF+"$Components"));
            stream.copy(map,"stream()Ljava/util/stream/Stream;");
            stream.copy(map,"isEmpty()Z");
            view=stream.define().asSubclass(View.class).getConstructor();
        }
    }

    // The archived capability owns all branching, slot selection and cache decisions.
    interface Slots {
        int getSlots();
        Stack getStackInSlot(int i);
    }
    interface Group {
        Slots getStacks();
        ArrayList<Boolean> getActiveStates();
        ArrayList<Boolean> getRenders();
    }
    record Context(String name,Inventory entity,int index,boolean cosmetic,boolean visible) {}
    record Result(Context context,Stack stack) {}
    static abstract class Inventory extends Ticker implements Group, Slots {
        final Inventory livingEntity=this, curioInventory=this;
        final Cache<String,Pair<Long,Optional<Result>>> firstCurioCache=CacheBuilder.newBuilder()
                .maximumSize(100).expireAfterWrite(1,TimeUnit.SECONDS).ticker(this).recordStats().build();
        final ArrayList<Boolean> active=new ArrayList<>(List.of(false,true,true,true));
        final ArrayList<Boolean> renders=new ArrayList<>(List.of(true,true,false,true));
        final Stack[] slots=new Stack[4];
        int scans;
        long tick, nanos;
        Inventory level() { return this; }
        long getGameTime() { return tick; }
        public long read() { return nanos; }
        Map<String,Group> getCurios() { scans++; return Map.of("back",this); }
        public Slots getStacks() { return this; }
        public ArrayList<Boolean> getActiveStates() { return active; }
        public ArrayList<Boolean> getRenders() { return renders; }
        public Stack getStackInSlot(int i) { return slots[i]; }
        public int getSlots() { return slots.length; }
        abstract Optional<Result> findFirstCurio(Item item);
    }

    record Arm(MethodHandle key,MethodHandle open,Inventory inventory) {
        String keyOf(Stack s) throws Throwable { return (String)key.invokeExact(s); }
        boolean open(Result result) throws Throwable { return (Boolean)open.invokeExact(result); }
    }

    static Arm load(String path,String warfare,boolean patch) throws Exception {
        String name=patch ? "PatchedCurios" : "StockCurios";
        try (var jar=new JarFile(path); var sb=new JarFile(warfare)) {
            var key=MtrBytecode.read(jar,CURIO+"Curios",
                    "1c1c00b0a4ef32acf6ebb43ee31ff7bd2c37541a378f42723241761b716dd3d2");
            var cap=MtrBytecode.read(jar,CAP,
                    "ef491aceace03293c6207552a57b878a6c9965e34f8eb1b6356dec9741c21893");
            var tag=MtrBytecode.read(sb,"com/atsuishio/superbwarfare/item/curio/ParachuteItem$Companion",
                    "e831f69fe8a4603e940f7a85211c520c0b31e83f2d65db09e465fbc96cc5162c");
            if (patch) check(CurioKeyPatch.apply(key),"patch skipped");
            var lift=new MtrBytecode(name,SELF+"$Inventory",Map.ofEntries(
                    Map.entry(key.name,name),Map.entry(CAP,name),
                    Map.entry("net/minecraft/core/registries/BuiltInRegistries",SELF),
                    Map.entry("net/minecraft/core/DefaultedRegistry",SELF+"$Registry"),
                    Map.entry("net/minecraft/resources/ResourceLocation","java/lang/String"),
                    Map.entry(ITEM_PATH+"ItemStack",SELF+"$Stack"),Map.entry(ITEM_PATH+"Item",SELF+"$Item"),
                    Map.entry(CORE+"DataComponentMap",SELF+"$Components"),
                    Map.entry(CORE+"TypedDataComponent","ReplayPart"),
                    Map.entry(CURIO+"common/capability/CurioInventory",SELF+"$Inventory"),
                    Map.entry("net/minecraft/world/entity/LivingEntity",SELF+"$Inventory"),
                    Map.entry("net/minecraft/world/level/Level",SELF+"$Inventory"),
                    Map.entry(CURIO+"api/type/inventory/ICurioStacksHandler",SELF+"$Group"),
                    Map.entry(CURIO+"api/type/inventory/IDynamicStackHandler",SELF+"$Slots"),
                    Map.entry("net/minecraft/core/NonNullList","java/util/ArrayList"),
                    Map.entry(CURIO+"api/SlotContext",SELF+"$Context"),Map.entry(CURIO+"api/SlotResult",SELF+"$Result"),
                    Map.entry("kotlin/jvm/internal/Intrinsics",SELF),
                    Map.entry("com/atsuishio/superbwarfare/tools/NBTTool",SELF),
                    Map.entry("net/minecraft/nbt/CompoundTag",SELF+"$Stack")));
            lift.copy(key,"itemCacheKey(L"+ITEM_PATH+"ItemStack;)Ljava/lang/String;");
            lift.copy(key,"lambda$itemCacheKey$3(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            lift.copy(cap,"findFirstCurio(L"+ITEM_PATH+"Item;)Ljava/util/Optional;");
            lift.copy(cap,"lambda$findFirstCurio$0(L"+ITEM_PATH+"Item;L"+ITEM_PATH+"ItemStack;)Z");
            for (String flag:List.of("","Z"))
                lift.copy(cap,"findFirstCurio(Ljava/util/function/Predicate;"+flag+"Ljava/lang/String;)Ljava/util/Optional;");
            String open="isParachuteOpen$lambda$3$lambda$0";
            lift.copy(tag,open+"(L"+CURIO+"api/SlotResult;)Ljava/lang/Boolean;");
            var cls=lift.define().asSubclass(Inventory.class);
            var lookup=MethodHandles.lookup();
            return new Arm(lookup.findStatic(cls,"itemCacheKey",MethodType.methodType(String.class,Stack.class)),
                    lookup.findStatic(cls,open,MethodType.methodType(Boolean.class,Result.class)),
                    cls.getConstructor().newInstance());
        }
    }

    static void equipment(Arm arm) throws Throwable {
        var inv=arm.inventory;
        Item parachute=new Item(8);
        inv.slots[0]=new Stack(parachute); // inactive
        inv.slots[1]=new Stack(new Item(8)); // same key, different item identity
        inv.slots[2]=new Stack(null);
        inv.slots[3]=new Stack(null);
        check(inv.findFirstCurio(parachute).isEmpty(),"false match");
        var equipped=new Stack(parachute);
        inv.slots[2]=equipped;
        inv.slots[3]=new Stack(parachute);
        check(inv.findFirstCurio(parachute).isEmpty() && inv.scans==1,"cached miss");
        inv.tick++;
        var hit=inv.findFirstCurio(parachute);
        var result=hit.orElseThrow();
        check(result.stack==equipped && result.context.index==2 && !result.context.visible
                && !arm.open(result),"first active slot");
        equipped.open=true;
        var again=inv.findFirstCurio(parachute);
        check(hit==again && arm.open(again.orElseThrow()),"same-tick Open");
        equipped.open=false;
        inv.slots[2]=new Stack(null);
        check(!arm.open(inv.findFirstCurio(parachute).orElseThrow()) && inv.scans==2,"same-tick removal");
        inv.firstCurioCache.invalidateAll();
        check(inv.findFirstCurio(parachute).orElseThrow().stack==inv.slots[3],"invalidation");
        inv.active.set(3,false);
        inv.nanos=1_000_000_001L;
        check(inv.findFirstCurio(parachute).isEmpty() && inv.scans==4,"expiry");
        inv.active.set(0,true);
        parachute.components.values.getFirst().value=new Value(1,"changed");
        check(inv.findFirstCurio(parachute).orElseThrow().stack==inv.slots[0],"changed default key");
        check(parachute.defaults==8 && inv.scans==5 && inv.firstCurioCache.stats().hitCount()==4,"cache work");
    }

    static String compare(Arm stock,Arm patched,Stack s) throws Throwable {
        trace=0;
        String original=stock.keyOf(s);
        long expected=trace;
        trace=0;
        String result=patched.keyOf(s);
        check(original.equals(result) && expected==trace,"key or callback mismatch");
        return result;
    }

    static void tests(Arm stock,Arm patched) throws Throwable {
        equipment(stock);
        equipment(patched);
        check(compare(stock,patched,new Stack(new Item(0))).equals(PARACHUTE),"empty map");
        var item=new Item(8);
        var s=new Stack(item);
        String stale=compare(stock,patched,s);
        item.components.values.get(2).value=new Value(5,"雪]🍂");
        String changed=compare(stock,patched,s);
        check(!changed.equals(stale) && changed.contains("minecraft:component_2=>雪]🍂"),"changed value");
        Collections.reverse(item.components.values);
        check(!changed.equals(compare(stock,patched,s)),"order");
        item.id="other:item";
        compare(stock,patched,s);
        item.id=PARACHUTE;
        item.components.values.get(2).value=new Value(5,null);
        long before=0;
        for (var arm:List.of(stock,patched)) {
            trace=0;
            try {
                arm.keyOf(s);
                throw new AssertionError("swallowed callback failure");
            } catch (IllegalStateException ex) {
                check("bad component".equals(ex.getMessage()),"wrong exception");
                if (arm==patched) check(trace==before,"extra callbacks after failure");
                before=trace;
            }
        }
        System.out.println("PASS: archived formatting, callback order, key mutation, cache, slots, tags and expiry");
    }

    private static volatile Object sink;

    private static long measureHits(com.sun.management.ThreadMXBean bean,Arm stock,Arm patched) throws Exception {
        var item=new Item(8);
        var equipped=new Stack(item);
        for (var arm:List.of(stock,patched)) {
            var inv=arm.inventory;
            inv.firstCurioCache.invalidateAll();
            inv.slots[0]=equipped;
            check(inv.findFirstCurio(item).orElseThrow().stack==equipped,"seed hit");
        }
        long[][] bytes=new long[4][9];
        for (int round=-10;round<9;round++) for (int arm=0;arm<4;arm++) {
            var inv=(arm==1 || arm==2 ? patched : stock).inventory;
            int scans=inv.scans, defaults=item.defaults;
            long hits=inv.firstCurioCache.stats().hitCount();
            long start=bean.getCurrentThreadAllocatedBytes();
            for (int j=0;j<1024;j++) sink=inv.findFirstCurio(item);
            long used=bean.getCurrentThreadAllocatedBytes()-start;
            check(inv.scans==scans && item.defaults-defaults==1024
                    && inv.firstCurioCache.stats().hitCount()-hits==1024,"miss or skipped key");
            if (round>=0) bytes[arm][round]=used/1024;
        }
        return summarize("8-component same-tick hit",bytes,true);
    }

    private static long summarize(String name,long[][] bytes,boolean required) {
        for (var arm:bytes) Arrays.sort(arm);
        long a=bytes[0][4], b=bytes[1][4], c=bytes[2][4], d=bytes[3][4];
        System.out.printf("%s, median bytes/call A1 %d C1 %d C2 %d A2 %d%n",name,a,b,c,d);
        if (required) check(b<a && c<d && Math.abs(a-d)*10<a,"allocation veto");
        return (a+d-b-c)/2;
    }

    public static void main(String[] args) throws Throwable {
        components(args[2],args[3]);
        var stock=load(args[0],args[1],false);
        var patched=load(args[0],args[1],true);
        tests(stock,patched);
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        check(bean.isThreadAllocatedMemoryEnabled(),"allocation counter");
        long keyDelta=0;
        for (int n:new int[]{0,1,2,4,6,8,16}) {
            var stack=new Stack(new Item(n));
            if (n==2) { // A fixed-size builder can cost more than stock on short keys.
                for (int i=0;i<n;i++) {
                    var p=stack.item.components.values.get(i);
                    p.type=new Value(2*i,"mc:"+i);
                    p.value=new Value(2*i+1,"1");
                }
            }
            String expected=compare(stock,patched,stack);
            long[][] bytes=new long[4][9];
            for (int round=-10;round<9;round++) for (int arm=0;arm<4;arm++) {
                var key=arm==1 || arm==2 ? patched.key : stock.key;
                long start=bean.getCurrentThreadAllocatedBytes();
                for (int j=0;j<1024;j++) sink=(String)key.invokeExact(stack);
                long used=bean.getCurrentThreadAllocatedBytes()-start;
                check(expected.equals(sink),"measured key");
                if (round>=0) bytes[arm][round]=used/1024;
            }
            long delta=summarize(n+"-component key",bytes,n==2 || n==8);
            if (n==8) keyDelta=delta;
        }
        long hitDelta=measureHits(bean,stock,patched);
        check(Math.abs(hitDelta-keyDelta)*10<=hitDelta,"unexplained hit delta above 10%");
    }
}
