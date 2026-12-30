package net.cit2ai.avatar;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Optional WorldGuard checks through reflection so the plugin stays loadable
 * when WorldGuard is absent.
 */
public final class WorldGuardGuard {
    private final Logger logger;
    private final boolean present;
    private Object regionQuery;
    private Object entryFlag;
    private Method testState;
    private boolean warned;

    public WorldGuardGuard(Logger logger) {
        this.logger = logger;
        this.present = Bukkit.getPluginManager().getPlugin("WorldGuard") != null;
        if (present) {
            try {
                hook();
            } catch (ReflectiveOperationException ex) {
                logger.warning("WorldGuard is installed but cit2ai could not hook region checks: " + ex.getMessage());
            }
        }
    }

    public boolean allowed(Location location) {
        if (location == null || !present) {
            return true;
        }
        if (regionQuery == null || testState == null || entryFlag == null) {
            if (!warned) {
                warned = true;
                logger.warning("WorldGuard is installed but region checks are unavailable; refusing avatar movement.");
            }
            return false;
        }
        try {
            Object adapted = adapt(location);
            Object flags = java.lang.reflect.Array.newInstance(entryFlag.getClass(), 1);
            java.lang.reflect.Array.set(flags, 0, entryFlag);
            Object result = testState.invoke(regionQuery, adapted, null, flags);
            return !(result instanceof Boolean allowed) || allowed;
        } catch (ReflectiveOperationException ex) {
            if (!warned) {
                warned = true;
                logger.warning("WorldGuard entry check failed; refusing the move: " + ex.getMessage());
            }
            return false;
        }
    }

    private void hook() throws ReflectiveOperationException {
        Class<?> worldGuard = Class.forName("com.sk89q.worldguard.WorldGuard");
        Object instance = worldGuard.getMethod("getInstance").invoke(null);
        Object platform = instance.getClass().getMethod("getPlatform").invoke(instance);
        Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
        this.regionQuery = container.getClass().getMethod("createQuery").invoke(container);
        Class<?> flags = Class.forName("com.sk89q.worldguard.protection.flags.Flags");
        this.entryFlag = flags.getField("ENTRY").get(null);
        Class<?> locationClass = Class.forName("com.sk89q.worldedit.util.Location");
        Class<?> association = Class.forName("com.sk89q.worldguard.LocalPlayer");
        this.testState = findTestState(regionQuery.getClass(), locationClass, association);
    }

    private static Method findTestState(Class<?> queryClass, Class<?> locationClass, Class<?> association) throws NoSuchMethodException {
        for (Method method : queryClass.getMethods()) {
            if (!method.getName().equals("testState") || method.getParameterCount() != 3) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params[0].isAssignableFrom(locationClass) || params[0].getName().contains("Location")) {
                return method;
            }
        }
        throw new NoSuchMethodException("RegionQuery.testState");
    }

    private static Object adapt(Location location) throws ReflectiveOperationException {
        Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
        return adapter.getMethod("adapt", Location.class).invoke(null, location);
    }

    public boolean present() {
        return present;
    }

    public static boolean worldGuardLoaded() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("WorldGuard");
        return plugin != null && plugin.isEnabled();
    }
}
