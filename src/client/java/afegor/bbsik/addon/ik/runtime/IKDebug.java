package afegor.bbsik.addon.ik.runtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Temporary debug logging utilities for IK.
 *
 * Enable via either:
 * - per-model config.json: bbsik_ik.debug = true
 * - JVM property: -Dbbsik.debugIk=true
 *
 * Optional filters:
 * -Dbbsik.debugIkModel=<modelId>
 * -Dbbsik.debugIkChain=<locatorName>
 *
 * Full trace mode (very verbose):
 * - per-model config.json: bbsik_ik.debug = true (enables full by default)
 * - or JVM property: -Dbbsik.debugIkFull=true
 */
public final class IKDebug
{
    private IKDebug() {}

    private static final Logger LOGGER = LoggerFactory.getLogger("BBSIK");

    private static final Map<String, Long> LAST_LOG_MS = new ConcurrentHashMap<>();

    public static boolean isEnabled(boolean configDebug)
    {
        return configDebug || Boolean.getBoolean("bbsik.debugIk");
    }

    public static boolean isFullEnabled(boolean configDebug)
    {
        return configDebug || Boolean.getBoolean("bbsik.debugIkFull");
    }

    public static boolean matchesFilters(String modelId, String chainLocator)
    {
        String modelFilter = System.getProperty("bbsik.debugIkModel", "").trim();
        if (!modelFilter.isEmpty() && (modelId == null || !equalsAny(modelId, modelFilter)))
        {
            return false;
        }

        String chainFilter = System.getProperty("bbsik.debugIkChain", "").trim();
        if (!chainFilter.isEmpty() && (chainLocator == null || !equalsAny(chainLocator, chainFilter)))
        {
            return false;
        }

        return true;
    }

    public static void once(boolean enabled, String key, String message)
    {
        if (!enabled)
        {
            return;
        }

        Long prev = LAST_LOG_MS.putIfAbsent("once:" + key, -1L);
        if (prev == null)
        {
            LOGGER.info(message);
        }
    }

    public static void throttle(boolean enabled, String key, long intervalMs, String message)
    {
        if (!enabled)
        {
            return;
        }

        long now = System.currentTimeMillis();
        String k = "throttle:" + key;

        Long last = LAST_LOG_MS.get(k);
        if (last == null || now - last >= intervalMs)
        {
            LAST_LOG_MS.put(k, now);
            LOGGER.info(message);
        }
    }

    public static void throttle(boolean enabled, String key, long intervalMs, Supplier<String> message)
    {
        if (!enabled)
        {
            return;
        }

        long now = System.currentTimeMillis();
        String k = "throttle:" + key;

        Long last = LAST_LOG_MS.get(k);
        if (last == null || now - last >= intervalMs)
        {
            LAST_LOG_MS.put(k, now);
            LOGGER.info(message.get());
        }
    }

    public static void info(boolean enabled, String message)
    {
        if (!enabled)
        {
            return;
        }

        LOGGER.info(message);
    }

    public static void info(boolean enabled, Supplier<String> message)
    {
        if (!enabled)
        {
            return;
        }

        LOGGER.info(message.get());
    }

    public static void errorOnce(boolean enabled, String key, String message, Throwable throwable)
    {
        if (!enabled)
        {
            return;
        }

        Long prev = LAST_LOG_MS.putIfAbsent("once:error:" + key, -1L);
        if (prev == null)
        {
            if (throwable != null)
            {
                LOGGER.error(message, throwable);
            }
            else
            {
                LOGGER.error(message);
            }
        }
    }

    public static void full(boolean enabled, String modelId, String chainLocator, String key, Supplier<String> message)
    {
        if (!enabled)
        {
            return;
        }

        if (!matchesFilters(modelId, chainLocator))
        {
            return;
        }

        LOGGER.info(message.get());
    }

    /**
     * Returns true if the caller should emit a burst of "full" debug output for the given chain now.
     * This is a sampling gate to prevent producing millions of per-iteration lines.
     */
    public static boolean sampleFull(boolean enabled, String modelId, String chainLocator, long intervalMs)
    {
        if (!enabled)
        {
            return false;
        }

        if (!matchesFilters(modelId, chainLocator))
        {
            return false;
        }

        long now = System.currentTimeMillis();
        String k = "samplefull:" + (modelId == null ? "" : modelId) + ":" + (chainLocator == null ? "" : chainLocator);

        Long last = LAST_LOG_MS.get(k);
        if (last == null || now - last >= intervalMs)
        {
            LAST_LOG_MS.put(k, now);
            return true;
        }

        return false;
    }

    public static void fullOnce(boolean enabled, String modelId, String chainLocator, String key, Supplier<String> message)
    {
        if (!enabled)
        {
            return;
        }

        if (!matchesFilters(modelId, chainLocator))
        {
            return;
        }

        Long prev = LAST_LOG_MS.putIfAbsent("once:full:" + key, -1L);
        if (prev == null)
        {
            LOGGER.info(message.get());
        }
    }

    private static boolean equalsAny(String value, String csv)
    {
        if (value == null)
        {
            return false;
        }

        String[] parts = csv.split(",");
        for (String raw : parts)
        {
            String p = raw.trim();
            if (!p.isEmpty() && p.equalsIgnoreCase(value))
            {
                return true;
            }
        }

        return false;
    }
}
