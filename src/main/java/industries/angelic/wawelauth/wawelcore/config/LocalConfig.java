package industries.angelic.wawelauth.wawelcore.config;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Local bootstrap configuration, always stored in the local Minecraft config
 * directory (config/wawelauth/local.json).
 * <p>
 * This config decides where the rest of WawelAuth's JSON configs live and
 * controls global debug logging.
 */
public class LocalConfig {

    /**
     * Enable verbose WawelAuth debug logging.
     */
    private boolean debugMode = false;

    /**
     * When true on client side, use OS shared config directory for data configs
     * (client.json, server.json, etc). Instance-specific rendering config stays local.
     */
    private boolean useOsConfigDir = true;

    // Ports without a native rules file store only explicit overrides here. Legacy keeps GTNHLib's settings.
    private Map<String, String[]> providerRules;

    public String[] patterns(String key, String[] defaults) {
        String[] value = providerRules == null ? null : providerRules.get(key);
        return value == null ? defaults : value.clone();
    }

    public void setPatterns(String key, String[] value) {
        if (providerRules == null) providerRules = new LinkedHashMap<>();
        if (value == null) providerRules.remove(key);
        else providerRules.put(key, value.clone());
        if (providerRules.isEmpty()) providerRules = null;
    }

    public boolean isDebugMode() {
        return debugMode;
    }

    public void setDebugMode(boolean debugMode) {
        this.debugMode = debugMode;
    }

    public boolean isUseOsConfigDir() {
        return useOsConfigDir;
    }

    public void setUseOsConfigDir(boolean useOsConfigDir) {
        this.useOsConfigDir = useOsConfigDir;
    }
}
