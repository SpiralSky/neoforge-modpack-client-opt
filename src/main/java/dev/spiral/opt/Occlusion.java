package dev.spiral.opt;

import java.lang.invoke.*;

/** Reuse EntityCulling's visibility decision, including its render bypass and grace period. */
public final class Occlusion {
    private record Access(Class<?> type, MethodHandle hidden, MethodHandle forced) {}
    private static final Access ACCESS = resolve();

    private static final MethodHandle SHADOW = shadow();

    private static MethodHandle shadow() {
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState",false,
                                          Occlusion.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(iris,"areShadowsCurrentlyBeingRendered",
                MethodType.methodType(boolean.class));
        } catch (ClassNotFoundException absent) {
            return MethodHandles.constant(boolean.class,false);
        } catch (ReflectiveOperationException | LinkageError | SecurityException incompatible) {
            return null;
        }
    }

    public static boolean shadowPass() {
        try {
            return SHADOW == null || (boolean) SHADOW.invokeExact();
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            return true;
        }
    }

    private static Access resolve() {
        try {
            var type = Class.forName("dev.tr7zw.entityculling.access.Cullable",false,Occlusion.class.getClassLoader());
            var lookup = MethodHandles.publicLookup();
            var signature = MethodType.methodType(boolean.class);
            var erased = MethodType.methodType(boolean.class, Object.class);
            return new Access(type,lookup.findVirtual(type,"isCulled",signature).asType(erased),
                lookup.findVirtual(type,"isForcedVisible",signature).asType(erased));
        } catch (ReflectiveOperationException | LinkageError | SecurityException absent) {
            return null;
        }
    }

    public static boolean hidden(Object target) {
        if (ACCESS == null || !ACCESS.type.isInstance(target)) return false;
        try {
            return (boolean) ACCESS.hidden.invokeExact(target) && !(boolean) ACCESS.forced.invokeExact(target);
        } catch (LinkageError incompatible) {
            return false;
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable incompatible) {
            return false;
        }
    }
}
