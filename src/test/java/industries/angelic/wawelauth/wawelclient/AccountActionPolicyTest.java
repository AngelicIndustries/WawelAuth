package industries.angelic.wawelauth.wawelclient;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelcore.config.ClientConfig;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.ping.AccountActionMetadata;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;

public class AccountActionPolicyTest {

    private static final String ROOT = "https://example.org/WA";

    @Test
    public void pickerReadsAllThreeRegistrationPoliciesWithoutAnExistingProvider() {
        ServerConfig config = new ServerConfig();
        config.setPublicBaseUrl(ROOT);
        for (RegistrationPolicy policy : RegistrationPolicy.values()) {
            config.getRegistration()
                .setPolicy(policy);
            ServerCapabilities server = ServerCapabilities
                .fromPayload(WawelPingPayload.buildServerPayload(config, "AQID"), 1L);
            AccountActions actions = AccountActionPolicy.forServer(server, null);
            Assert.assertEquals(policy != RegistrationPolicy.CLOSED, actions.canRegister());
            Assert.assertEquals(policy == RegistrationPolicy.INVITE_ONLY, actions.requiresInvite());
            Assert.assertTrue(actions.canChangePassword());
            Assert.assertTrue(actions.canDeleteAccount());
        }
    }

    @Test
    public void legacyPingRequiresLiveLocalAuthAndRespectsClientRestrictions() {
        ServerConfig config = new ServerConfig();
        config.setPublicBaseUrl(ROOT);
        JsonObject ping = WawelPingPayload.buildServerPayload(config, "AQID");
        ping.remove("accountActions");
        ServerCapabilities server = ServerCapabilities.fromPayload(ping, 1L);
        Assert.assertSame(AccountActions.LEGACY, AccountActionPolicy.forServer(server, null));
        ClientProvider disabled = provider();
        disabled.setName("ely.by");
        Assert.assertSame(AccountActions.DISABLED, AccountActionPolicy.forServer(server, disabled));
        Assert.assertFalse(
            AccountActionPolicy.forServer(ServerCapabilities.persistedLocalAuth(ROOT, "fp", null), null)
                .canRegister());
        ping.remove(WawelPingPayload.KEY_LOCAL_AUTH_PUBLIC_KEY_FINGERPRINT);
        Assert.assertFalse(
            AccountActionPolicy.forServer(ServerCapabilities.fromPayload(ping, 1L), null)
                .canRegister());
    }

    @Test
    public void legacyImplementationAndManagedLocalProvidersStillWork() {
        ClientProvider provider = provider();
        Assert.assertSame(
            AccountActions.LEGACY,
            AccountActionPolicy.fromMetadata(provider, json("{meta:{implementationName:' Wawel Auth '}}")));
        JsonObject web = json("{meta:{links:{register:'https://example.org/register'}}}");
        Assert.assertSame(AccountActions.UNSUPPORTED, AccountActionPolicy.fromMetadata(provider, web));
        provider.setManualEntry(false);
        Assert.assertSame(AccountActions.LEGACY, AccountActionPolicy.fromMetadata(provider, new JsonObject()));
        Assert.assertFalse(
            AccountActionPolicy
                .fromMetadata(provider, json("{meta:{wawelauth:{accountActions:{version:1,registration:'CLOSED'}}}}"))
                .canRegister());
    }

    @Test
    public void partialProvidersNeedOnlyDeclareTheirOwnActions() {
        AccountActions actions = AccountActionPolicy
            .fromMetadata(provider(), json("{meta:{wawelauth:{accountActions:{version:1,deleteAccount:true}}}}"));
        Assert.assertFalse(actions.canRegister());
        Assert.assertFalse(actions.canChangePassword());
        Assert.assertTrue(actions.canDeleteAccount());
        Assert.assertTrue(actions.canManageCredentials());
    }

    @Test
    public void malformedAndFutureVersionsDoNotEnableLegacyOperations() {
        for (String raw : new String[] { "null", "[]", "{}", "{version:2,changePassword:true}",
            "{version:1.5,deleteAccount:true}",
            "{version:1,registration:'OTHER',changePassword:'true',deleteAccount:[true]}" }) {
            AccountActions actions = AccountActionMetadata.decode(new JsonParser().parse(raw), AccountActions.LEGACY);
            Assert.assertFalse(raw, actions.canRegister());
            Assert.assertFalse(raw, actions.canManageCredentials());
        }
    }

    @Test
    public void oneRequestPerSelectionAndLateCompletionCannotReplaceAnEditedEndpoint() {
        ClientProvider provider = provider();
        AccountActionQuery query = new AccountActionQuery();
        CompletableFuture<AccountActions> slow = new CompletableFuture<>();
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 10; i++) {
            query.update(provider, name -> {
                calls.incrementAndGet();
                return slow;
            });
            Assert.assertSame(AccountActions.PENDING, query.current(provider));
        }
        Assert.assertEquals(1, calls.get());
        provider.setApiRoot("https://example.org/wa");
        query.update(provider, name -> CompletableFuture.completedFuture(AccountActions.UNSUPPORTED));
        slow.complete(AccountActions.LEGACY);
        Assert.assertSame(AccountActions.UNSUPPORTED, query.current(provider));
        provider.setPublicKeyFingerprint("other");
        Assert.assertSame(AccountActions.PENDING, query.current(provider));
    }

    @Test
    public void textureRestrictionsAreIndependentAndLocalFilesAreExempt() {
        ClientProvider provider = provider();
        String[] skin = ClientConfig.disableSkinUpload;
        String[] reset = ClientConfig.disableTextureReset;
        try {
            ClientConfig.disableSkinUpload = new String[] { "example.org" };
            ClientConfig.invalidatePatternCache();
            Assert.assertSame(TextureUploadSupport.NONE, AccountActionPolicy.uploads(provider, null));
            Assert.assertSame(
                TextureUploadSupport.CAPE_ONLY,
                AccountActionPolicy.uploads(provider, TextureUploadSupport.ALL));
            Assert.assertSame(
                TextureUploadSupport.SKIN_ONLY,
                AccountActionPolicy.resets(provider, TextureUploadSupport.SKIN_ONLY));
            ClientConfig.disableTextureReset = new String[] { "example.org" };
            ClientConfig.invalidatePatternCache();
            Assert
                .assertSame(TextureUploadSupport.NONE, AccountActionPolicy.resets(provider, TextureUploadSupport.ALL));
            Assert.assertSame(
                TextureUploadSupport.CAPE_ONLY,
                AccountActionPolicy.uploads(provider, TextureUploadSupport.CAPE_ONLY));
            provider.setName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
            Assert
                .assertSame(TextureUploadSupport.ALL, AccountActionPolicy.uploads(provider, TextureUploadSupport.ALL));
            Assert.assertSame(TextureUploadSupport.ALL, AccountActionPolicy.resets(provider, TextureUploadSupport.ALL));
        } finally {
            ClientConfig.disableSkinUpload = skin;
            ClientConfig.disableTextureReset = reset;
            ClientConfig.invalidatePatternCache();
        }
    }

    @Test
    public void builtinsNeverProbeForAccountManagement() {
        ClientProvider provider = provider();
        provider.setName(BuiltinProviders.MOJANG_PROVIDER_NAME);
        Assert.assertSame(AccountActions.UNSUPPORTED, AccountActionPolicy.beforeProbe(provider));
        provider.setName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
        Assert.assertSame(AccountActions.UNSUPPORTED, AccountActionPolicy.beforeProbe(provider));
    }

    private static ClientProvider provider() {
        ClientProvider provider = new ClientProvider();
        provider.setName("Example");
        provider.setType(ProviderType.CUSTOM);
        provider.setApiRoot(ROOT);
        provider.setAuthServerUrl(ROOT + "/authserver");
        provider.setSessionServerUrl(ROOT + "/sessionserver");
        provider.setPublicKeyFingerprint("abc");
        return provider;
    }

    private static JsonObject json(String input) {
        return new JsonParser().parse(input)
            .getAsJsonObject();
    }
}
