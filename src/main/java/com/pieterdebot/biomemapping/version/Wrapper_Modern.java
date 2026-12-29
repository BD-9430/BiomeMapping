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
        return resolveBukkitBiome(resolveKey(biome)) != null;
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
        Object registryAccess = invokeNoArg(server, "registryAccess");
        if (registryAccess == null) {
            registryAccess = findRegistryAccess(server);
        }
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
        if (!bindHolderValue(oldHolder, newValue)) {
            throw new IllegalStateException("Could not bind biome value for " + oldBiome);
        }
    }

    private static Object resolveBiomeRegistry(Object registryAccess) throws Exception {
        Class<?> registriesClass = Class.forName("net.minecraft.core.registries.Registries");
        Object biomeRegistryKey = findBiomeRegistryKey(registriesClass);
        if (biomeRegistryKey == null) {
            return null;
        }
        Class<?> resourceKeyClass = Class.forName("net.minecraft.resources.ResourceKey");
        for (String methodName : new String[]{"lookupOrThrow", "registryOrThrow", "lookup", "registry"}) {
            Method method = findOneArgMethod(registryAccess.getClass(), methodName, resourceKeyClass);
            if (method == null) {
                continue;
            }
            try {
                Object result = method.invoke(registryAccess, biomeRegistryKey);
                if (result instanceof Optional) {
                    result = ((Optional<?>) result).orElse(null);
                }
                if (result != null) {
                    return result;
                }
            } catch (Exception ignored) {
            }
        }
        for (Method method : registryAccess.getClass().getMethods()) {
            if (method.getParameterCount() == 1 && method.getParameterTypes()[0].getName().endsWith("ResourceKey")) {
                try {
                    Object result = method.invoke(registryAccess, biomeRegistryKey);
                    if (result instanceof Optional) {
                        result = ((Optional<?>) result).orElse(null);
                    }
                    if (result != null && result.getClass().getName().contains("Registry")) {
                        return result;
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
        for (Field field : registriesClass.getFields()) {
            if (!field.getType().getName().endsWith("ResourceKey")) {
                continue;
            }
            try {
                Object key = field.get(null);
                if (key == null) {
                    continue;
                }
                String rendered = String.valueOf(key).toLowerCase(Locale.ROOT);
                if (field.getName().equalsIgnoreCase("biome")
                        || rendered.contains("worldgen/biome")
                        || rendered.endsWith(":biome")
                        || rendered.contains("minecraft:worldgen/biome")) {
                    return key;
                }
            } catch (IllegalAccessException ignored) {
            }
        }
        return null;
    }

    private static Object createResourceKey(String path) throws Exception {
        Class<?> resourceKeyClass = Class.forName("net.minecraft.resources.ResourceKey");
        Class<?> registriesClass = Class.forName("net.minecraft.core.registries.Registries");
        Object biomeRegistryKey = findBiomeRegistryKey(registriesClass);
        Object location = createLocation("minecraft", path);
        for (Method method : resourceKeyClass.getMethods()) {
            if (method.getParameterCount() == 2
                    && method.getParameterTypes()[0].equals(resourceKeyClass)
                    && method.getParameterTypes()[1].isAssignableFrom(location.getClass())
                    && method.getReturnType().equals(resourceKeyClass)) {
                return method.invoke(null, biomeRegistryKey, location);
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
                    Method method = locClass.getMethod("fromNamespaceAndPath", String.class, String.class);
                    return method.invoke(null, namespace, path);
                } catch (NoSuchMethodException ignored) {
                }
                Constructor<?> constructor = locClass.getConstructor(String.class, String.class);
                return constructor.newInstance(namespace, path);
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new IllegalStateException("Could not locate Identifier or ResourceLocation class");
    }

    private static Object resolveHolder(Object registry, Object resourceKey) {
        Class<?> keyClass = resourceKey.getClass();
        for (String methodName : new String[]{"getHolder", "getHolderOrThrow", "getOrThrow", "get"}) {
            Method method = findOneArgMethod(registry.getClass(), methodName, keyClass);
            if (method == null) {
                method = findOneArgMethod(registry.getClass(), methodName, null);
            }
            if (method == null) {
                continue;
            }
            try {
                Object result = method.invoke(registry, resourceKey);
                if (result instanceof Optional) {
                    result = ((Optional<?>) result).orElse(null);
                }
                if (result != null && result.getClass().getName().contains("Holder")) {
                    return result;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static boolean bindHolderValue(Object holder, Object newValue) {
        for (Method method : holder.getClass().getMethods()) {
            if (method.getParameterCount() != 1) {
                continue;
            }
            if (!method.getName().equals("bindValue")) {
                continue;
            }
            if (!method.getParameterTypes()[0].isInstance(newValue)
                    && !method.getParameterTypes()[0].isAssignableFrom(newValue.getClass())) {
                continue;
            }
            try {
                method.invoke(holder, newValue);
                return true;
            } catch (Exception ignored) {
            }
        }
        Field valueField = findValueField(holder.getClass(), newValue.getClass());
        if (valueField == null) {
            return false;
        }
        try {
            valueField.setAccessible(true);
            valueField.set(holder, newValue);
            return true;
        } catch (IllegalAccessException ignored) {
            return false;
        }
    }

    private static Field findValueField(Class<?> holderClass, Class<?> valueClass) {
        Class<?> current = holderClass;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField("value");
            } catch (NoSuchFieldException ignored) {
            }
            Field uniqueMatch = null;
            int matches = 0;
            for (Field field : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (field.getType().equals(Object.class)
                        || field.getType().isAssignableFrom(valueClass)
                        || valueClass.isAssignableFrom(field.getType())) {
                    uniqueMatch = field;
                    matches++;
                }
            }
            if (matches == 1) {
                return uniqueMatch;
            }
            if (matches > 1) {
                return null;
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Object resolveBukkitBiome(String key) {
        NamespacedKey namespacedKey = NamespacedKey.minecraft(key);
        try {
            Method getRegistry = Bukkit.class.getMethod("getRegistry", Class.class);
            Object registry = getRegistry.invoke(null, Class.forName("org.bukkit.block.Biome"));
            if (registry instanceof Registry) {
                Object biome = ((Registry<?>) registry).get(namespacedKey);
                if (biome != null) {
                    return biome;
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return Registry.BIOME.get(namespacedKey);
    }

    private static Object findRegistryAccess(Object server) {
        for (Method method : server.getClass().getMethods()) {
            if (method.getParameterCount() != 0) {
                continue;
            }
            if (!method.getReturnType().getName().contains("RegistryAccess")) {
                continue;
            }
            try {
                Object result = method.invoke(server);
                if (result != null) {
                    return result;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Method findOneArgMethod(Class<?> clazz, String name, Class<?> parameterType) {
        for (Method method : clazz.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != 1) {
                continue;
            }
            if (parameterType == null || method.getParameterTypes()[0].isAssignableFrom(parameterType)
                    || parameterType.isAssignableFrom(method.getParameterTypes()[0])) {
                return method;
            }
        }
        return null;
    }

    private static Object invokeNoArg(Object target, String... names) {
        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);
                if (method.getParameterCount() == 0) {
                    return method.invoke(target);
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
