package industries.angelic.wawelauth.wawelclient;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.ping.AccountActionMetadata;

/** Applies client restrictions before discovery and again when executing an account operation. */
public final class AccountActionPolicy {

    private AccountActionPolicy() {}

    static AccountActions beforeProbe(ClientProvider provider) {
        if (provider == null || provider.getName() == null
            || provider.getName()
                .trim()
                .isEmpty()
            || provider.getType() == ProviderType.BUILTIN
            || BuiltinProviders.isMojangProvider(provider.getName())
            || BuiltinProviders.isOfflineProvider(provider.getName())) return AccountActions.UNSUPPORTED;
        return ClientPlatform.restrictions()
            .isCredentialsDisabled(provider.getName(), provider.getApiRoot()) ? AccountActions.DISABLED
                : AccountActions.PENDING;
    }

    /**
     * A ping can describe the local provider before the user has added it. Do not create a provider to render a row.
     */
    public static AccountActions forServer(ServerCapabilities server, ClientProvider existing) {
        if (server == null || !server.isLocalAuthSupported()) return AccountActions.UNSUPPORTED;
        if (existing != null) {
            AccountActions restriction = beforeProbe(existing);
            if (restriction != AccountActions.PENDING) return restriction;
        }
        if (ClientPlatform.restrictions()
            .isCredentialsDisabled(null, server.getLocalAuthApiRoot())) return AccountActions.DISABLED;
        return server.getLocalAccountActions();
    }

    /** Profile rights govern both operations. Local upload and reset restrictions are independent. */
    public static TextureUploadSupport uploads(ClientProvider provider, TextureUploadSupport rights) {
        if (provider == null || rights == null) return TextureUploadSupport.NONE;
        String name = provider.getName();
        if (BuiltinProviders.isOfflineProvider(name)) return rights;
        return TextureUploadSupport.of(
            rights.skin() && !ClientPlatform.restrictions()
                .isSkinUploadDisabled(name, provider.getApiRoot()),
            rights.cape() && !ClientPlatform.restrictions()
                .isCapeUploadDisabled(name, provider.getApiRoot()));
    }

    public static TextureUploadSupport resets(ClientProvider provider, TextureUploadSupport rights) {
        if (provider == null || rights == null) return TextureUploadSupport.NONE;
        String name = provider.getName();
        if (BuiltinProviders.isOfflineProvider(name)) return rights;
        return ClientPlatform.restrictions()
            .isTextureResetDisabled(name, provider.getApiRoot()) ? TextureUploadSupport.NONE : rights;
    }

    static AccountActions fromMetadata(ClientProvider provider, JsonObject root) {
        JsonObject meta = object(root, "meta");
        JsonObject extension = object(meta, "wawelauth");
        JsonElement implementation = meta != null ? meta.get("implementationName") : null;
        boolean legacy = implementation != null && implementation.isJsonPrimitive()
            && WawelCore.NAME.equalsIgnoreCase(
                implementation.getAsString()
                    .trim());
        // Managed local providers predate the extension. An arbitrary ALI URL layout alone proves nothing.
        if (!provider.isManualEntry() && provider.getType() == ProviderType.CUSTOM
            && LocalAuthProviderResolver.isLocalAuthProvider(provider)) legacy = true;
        AccountActions actions = AccountActionMetadata.decode(
            extension != null ? extension.get(AccountActionMetadata.KEY) : null,
            legacy ? AccountActions.LEGACY : AccountActions.UNSUPPORTED);
        JsonElement version = extension == null ? null : extension.get("factorVersion");
        return version != null && version.isJsonPrimitive()
            && "1".equals(version.getAsString())
            && FactorClient.issuer(provider) != null ? actions.withFactors() : actions;
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement value = parent != null ? parent.get(key) : null;
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }
}
