package ee.lastpagans.recruitsrtscamera.client;

import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;

/** Optional client API bridge used only to seed long-lived smoke drift. */
public final class LivingWindClientCompat {
    private static volatile boolean resolved;
    private static Method windX;
    private static Method windZ;

    private LivingWindClientCompat() { }

    public static double windX() {
        resolve();
        return invoke(windX);
    }

    public static double windZ() {
        resolve();
        return invoke(windZ);
    }

    private static void resolve() {
        if (resolved) return;
        synchronized (LivingWindClientCompat.class) {
            if (resolved) return;
            try {
                if (ModList.get().isLoaded("livingwind")) {
                    Class<?> api = Class.forName("com.macatmovie.livingwind.api.ClientWindApi", false,
                            LivingWindClientCompat.class.getClassLoader());
                    windX = api.getMethod("localWindX");
                    windZ = api.getMethod("localWindZ");
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                windX = windZ = null;
            }
            resolved = true;
        }
    }

    private static double invoke(Method method) {
        if (method == null) return 0.0D;
        try {
            Object value = method.invoke(null);
            return value instanceof Number number && Double.isFinite(number.doubleValue())
                    ? number.doubleValue() : 0.0D;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return 0.0D;
        }
    }
}
