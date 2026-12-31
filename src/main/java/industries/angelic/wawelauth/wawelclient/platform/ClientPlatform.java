package industries.angelic.wawelauth.wawelclient.platform;

import java.util.function.Consumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.ClientRestrictions;

/** The host installs language and logging hooks before opening the account store. */
public final class ClientPlatform {

    @FunctionalInterface
    public interface Translation {

        String translate(String key, Object... args);
    }

    private static volatile Translation translation = (key, args) -> key;
    private static volatile Consumer<String> logger = WawelCore.LOG::debug;
    private static final ClientRestrictions DEFAULTS = ClientRestrictions.defaults();
    private static volatile Supplier<ClientRestrictions> settings = () -> DEFAULTS;

    private ClientPlatform() {}

    public static void install(Translation language, Consumer<String> debug) {
        translation = language;
        logger = debug;
    }

    public static void configure(Supplier<ClientRestrictions> preferences) {
        settings = preferences;
    }

    public static String tr(String key, Object... args) {
        return translation.translate(key, args);
    }

    public static void debug(String message) {
        logger.accept(message);
    }

    public static ClientRestrictions restrictions() {
        return settings.get();
    }
}
