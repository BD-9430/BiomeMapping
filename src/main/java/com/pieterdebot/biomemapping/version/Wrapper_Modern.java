package com.pieterdebot.biomemapping.version;

import com.pieterdebot.biomemapping.Biome;
import com.pieterdebot.biomemapping.utils.NMSUtils;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;

public class Wrapper_Modern implements VersionWrapper {

    @Override
    public boolean biomeSupported(Biome biome) {
        if (biome == null) {
            return false;
        }
        return Registry.BIOME.get(NamespacedKey.minecraft(resolveKey(biome))) != null;
    }

    @Override
    public void replaceBiomes(Biome oldBiome, Biome newBiome) throws Exception {
        if (oldBiome == null || newBiome == null) {
            throw new IllegalArgumentException("Biomes must not be null");
        }
        Object server = NMSUtils.getServer(Bukkit.getServer());
        if (server == null) {
            throw new IllegalStateException("Could not access MinecraftServer instance");
        }
        Object registryAccess = invokeNoArg(server, "registryAccess", "ba", "aZ", "aX");
        if (registryAccess == null) {
            throw new IllegalStateException("Could not access RegistryAccess");
        }
        Object biomeRegistry = resolveBiomeRegistry(registryAccess);
        if (biomeRegistry == null) {
            throw new IllegalStateException("Could not access biome registry");
        }
        Object oldKey = createResourceKey(resolveKey(oldBiome));
        Object newKey = createResourceKey(resolveKey(newBiome));
        Object oldHolder = resolveHolder(biomeRegistry, oldKey);
        Object newHolder = resolveHolder(biomeRegistry, newKey);
        if (oldHolder == null || newHolder == null) {
            throw new IllegalStateException("Biome holder not found for " + oldBiome + " or " + newBiome);
        }
        Object newValue = invokeNoArg(newHolder, "value", "a");
        if (newValue == null) {
            throw new IllegalStateException("Could not resolve biome value for " + newBiome);
        }
        Field valueField = findValueField(oldHolder.getClass(), newValue.getClass());
        if (valueField == null) {
            throw new IllegalStateException("Could not locate Holder.Reference value field");
        }
        valueField.setAccessible(true);
        valueField.set(oldHolder, newValue);
    }

    private static Object resolveBiomeRegistry(Object registryAccess) throws Exception {
        Class<?> registriesClass = Class.forName("net.minecraft.core.registries.Registries");
        Object biomeRegistryKey = findBiomeRegistryKey(registriesClass);
        if (biomeRegistryKey == null) {
            return null;
        }
        for (String methodName : new String[]{"lookupOrThrow", "registryOrThrow"}) {
            try {
                Method m = findOneArgMethod(registryAccess.getClass(), methodName);
                if (m != null) {
                    return m.invoke(registryAccess, biomeRegistryKey);
                }
            } catch (Exception ignored) {
            }
        }
        for (Method m : registryAccess.getClass().getMethods()) {
            if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getName().endsWith("ResourceKey")) {
                try {
                    Object res = m.invoke(registryAccess, biomeRegistryKey);
                    if (res != null && res.getClass().getName().contains("Registry")) {
                        return res;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static Object findBiomeRegistryKey(Class<?> registriesClass) {
        try {
            return registriesClass.getField("BIOME").get(null);
        } catch (ReflectiveOperationException ignored) {
        }
        for (Field f : registriesClass.getFields()) {
            if (f.getType().getName().endsWith("ResourceKey") && f.getName().equalsIgnoreCase("biome")) {
                try {
                    return f.get(null);
                } catch (IllegalAccessException ignored) {
                }
            }
        }
        return null;
    }

    private static Object createResourceKey(String path) throws Exception {
        Class<?> resourceKeyClass = Class.forName("net.minecraft.resources.ResourceKey");
        Class<?> registriesClass = Class.forName("net.minecraft.core.registries.Registries");
        Object biomeRegistryKey = findBiomeRegistryKey(registriesClass);
        Object location = createLocation("minecraft", path);
        for (Method m : resourceKeyClass.getMethods()) {
            if (m.getParameterCount() == 2 && m.getParameterTypes()[0].equals(resourceKeyClass)
                    && m.getParameterTypes()[1].isAssignableFrom(location.getClass())
                    && m.getReturnType().equals(resourceKeyClass)) {
                return m.invoke(null, biomeRegistryKey, location);
            }
        }
        throw new IllegalStateException("Could not create ResourceKey for " + path);
    }

    private static Object createLocation(String namespace, String path) throws Exception {
        for (String className : new String[]{
                "net.minecraft.resources.Identifier",
                "net.minecraft.resources.ResourceLocation"
        }) {
            try {
                Class<?> locClass = Class.forName(className);
                try {
                    Method m = locClass.getMethod("fromNamespaceAndPath", String.class, String.class);
                    return m.invoke(null, namespace, path);
                } catch (NoSuchMethodException ignored) {
                }
                Constructor<?> c = locClass.getConstructor(String.class, String.class);
                return c.newInstance(namespace, path);
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new IllegalStateException("Could not locate Identifier or ResourceLocation class");
    }

    private static Object resolveHolder(Object registry, Object resourceKey) {
        for (String methodName : new String[]{"get", "getHolder", "getOrThrow"}) {
            Method m = findOneArgMethod(registry.getClass(), methodName);
            if (m != null) {
                try {
                    Object res = m.invoke(registry, resourceKey);
                    if (res instanceof Optional) {
                        res = ((Optional<?>) res).orElse(null);
                    }
                    if (res != null && res.getClass().getName().contains("Holder")) {
                        return res;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static Field findValueField(Class<?> holderClass, Class<?> valueClass) {
        Class<?> current = holderClass;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                if (!f.getType().equals(Object.class)
                        && (f.getType().isAssignableFrom(valueClass) || valueClass.isAssignableFrom(f.getType()))) {
                    return f;
                }
            }
            for (Field f : current.getDeclaredFields()) {
                if (f.getType().equals(Object.class) && !f.getName().toLowerCase(Locale.ROOT).contains("key")) {
                    return f;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Method findOneArgMethod(Class<?> clazz, String name) {
        for (Method m : clazz.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1) {
                return m;
            }
        }
        return null;
    }

    private static Object invokeNoArg(Object target, String... names) {
        for (String name : names) {
            try {
                Method m = target.getClass().getMethod(name);
                if (m.getParameterCount() == 0) {
                    return m.invoke(target);
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static String resolveKey(Biome biome) {
        switch (biome) {
            case SNOWY_TUNDRA:
                return "snowy_plains";
            case MOUNTAINS:
                return "windswept_hills";
            case GRAVELLY_MOUNTAINS:
                return "windswept_gravelly_hills";
            case WOODED_MOUNTAINS:
                return "windswept_forest";
            case SHATTERED_SAVANNA:
                return "windswept_savanna";
            case WOODED_BADLANDS_PLATEAU:
                return "wooded_badlands";
            case GIANT_TREE_TAIGA:
                return "old_growth_pine_taiga";
            case GIANT_SPRUCE_TAIGA:
                return "old_growth_spruce_taiga";
            case TALL_BIRCH_FOREST:
                return "old_growth_birch_forest";
            case JUNGLE_EDGE:
                return "sparse_jungle";
            case STONE_SHORE:
                return "stony_shore";
            case STORY_PEAKS:
                return "stony_peaks";
            default:
                return biome.name().toLowerCase(Locale.ROOT);
        }
    }
}
