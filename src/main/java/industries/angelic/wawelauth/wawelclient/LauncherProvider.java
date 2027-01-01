package industries.angelic.wawelauth.wawelclient;

import java.lang.management.ManagementFactory;
import java.net.URI;
import java.util.List;

import industries.angelic.wawelauth.compat.authlibinjector.AuthlibInjectorCompat;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;

/** Launcher display identity from public endpoint hints. Never use these hints to authenticate a player. */
public final class LauncherProvider {

    private LauncherProvider() {}

    public static String forDisplay(List<ClientProvider> providers, String host) {
        boolean injected = AuthlibInjectorCompat.isActive();
        if (host == null) return injected ? null : BuiltinProviders.MOJANG_PROVIDER_NAME;
        // Several providers may share a host, including different paths on the same reverse proxy.
        String session = injected ? null : ProviderEndpoint.key(System.getProperty("minecraft.api.session.host"));
        String match = null;
        for (ClientProvider provider : providers) {
            if (BuiltinProviders.isOfflineProvider(provider.getName())
                || (injected && BuiltinProviders.isMojangProvider(provider.getName()))) continue;
            if (session == null ? !matches(host, provider)
                : !session.equals(ProviderEndpoint.key(provider.getSessionServerUrl()))) continue;
            if (match != null) return null;
            match = provider.getName();
        }
        return match;
    }

    static boolean matches(String backendHost, ClientProvider provider) {
        return hostMatches(backendHost, extractHost(provider.getApiRoot()))
            || hostMatches(backendHost, extractHost(provider.getAuthServerUrl()))
            || hostMatches(backendHost, extractHost(provider.getSessionServerUrl()));
    }

    public static String overrideHost() {
        try {
            for (String arg : ManagementFactory.getRuntimeMXBean()
                .getInputArguments()) {
                if (arg == null) {
                    continue;
                }
                String lower = arg.toLowerCase();
                if (lower.startsWith("-javaagent:")
                    && (lower.contains("authlib-injector") || lower.contains("authlibinjector"))) {
                    int eq = arg.indexOf('=');
                    if (eq >= 0 && eq + 1 < arg.length()) {
                        String host = extractHost(
                            arg.substring(eq + 1)
                                .trim());
                        if (host != null) {
                            return host;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        // The modern authlib's host overrides, plus the camel-case spelling checked before.
        for (String key : new String[] { "minecraft.api.session.host", "minecraft.api.auth.host",
            "minecraft.api.account.host", "minecraft.api.services.host", "minecraft.api.authHost",
            "minecraft.api.accountsHost", "minecraft.api.sessionHost", "minecraft.api.servicesHost" }) {
            String value = System.getProperty(key);
            String host = extractHost(value);
            if (host != null) {
                return host;
            }
        }
        return null;
    }

    /**
     * Whether a provider's host belongs to the launcher's auth backend: the same host, or one under it, as for
     * authlib-injector's short form {@code ely.by} and Ely.by's {@code account.ely.by}.
     */
    private static boolean hostMatches(String backendHost, String providerHost) {
        return providerHost != null && (providerHost.equals(backendHost) || providerHost.endsWith("." + backendHost));
    }

    static String extractHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim()
            .isEmpty()) {
            return null;
        }
        try {
            String url = rawUrl.trim();
            // authlib-injector also takes a bare host, such as ely.by.
            String host = new URI(url.contains("://") ? url : "https://" + url).getHost();
            return host != null ? host.toLowerCase() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
