package dev.ut.client.oreui;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * Name-independent field access for the OreUI mixins (session 3,
 * Team U).
 *
 * This project's production refmap is maintained by hand and resolves
 * mixin METHOD targets (the existing mixins all use full-descriptor
 * injection points), but @Shadow / @Accessor FIELD remapping through
 * it could not be made to locate fields in the production
 * (intermediary) environment — every shadow field failed with
 * "was not located in the target class" even though the fields and
 * the mappings exist. Rather than fight that, the OreUI mixins read
 * the handful of vanilla fields they need reflectively, trying both
 * the yarn (dev) name and the intermediary (production) name, which
 * is exact and works identically in both environments.
 */
public final class OreReflect {
    private OreReflect() {
    }

    private static final Map<String, Field> CACHE = new ConcurrentHashMap<>();

    /** Find a field by any of the candidate names, walking superclasses. */
    public static Field find(Class<?> owner, String... names) {
        String key = owner.getName() + "#" + String.join(",", names);
        Field cached = CACHE.get(key);
        if (cached != null) return cached;
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            for (String name : names) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    CACHE.put(key, f);
                    return f;
                } catch (NoSuchFieldException ignored) {
                    // try the next name / superclass
                }
            }
        }
        return null;
    }

    public static int getInt(Object target, Class<?> owner, String... names) {
        Field f = find(owner, names);
        if (f == null) return 0;
        try {
            return f.getInt(target);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static double getDouble(Object target, Class<?> owner, String... names) {
        Field f = find(owner, names);
        if (f == null) return 0.0;
        try {
            return f.getDouble(target);
        } catch (Throwable t) {
            return 0.0;
        }
    }

    public static boolean getBoolean(Object target, Class<?> owner, String... names) {
        Field f = find(owner, names);
        if (f == null) return false;
        try {
            return f.getBoolean(target);
        } catch (Throwable t) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> T getObject(Object target, Class<?> owner, String... names) {
        Field f = find(owner, names);
        if (f == null) return null;
        try {
            return (T) f.get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The panel bounds of a handled screen: {x, y, backgroundWidth,
     * backgroundHeight} read from the HandledScreen fields (yarn names
     * x / y / backgroundWidth / backgroundHeight; intermediary names
     * field_2776 / field_2800 / field_2792 / field_2779 in 1.21.11).
     * Returns null if the fields cannot be read.
     */
    public static int[] handledBounds(Object screen) {
        Field fx = find(AbstractContainerScreen.class, "x", "field_2776");
        Field fy = find(AbstractContainerScreen.class, "y", "field_2800");
        Field fw = find(AbstractContainerScreen.class, "backgroundWidth", "field_2792");
        Field fh = find(AbstractContainerScreen.class, "backgroundHeight", "field_2779");
        if (fx == null || fy == null || fw == null || fh == null) return null;
        try {
            return new int[]{fx.getInt(screen), fy.getInt(screen),
                    fw.getInt(screen), fh.getInt(screen)};
        } catch (Throwable t) {
            return null;
        }
    }
}
