package industries.angelic.wawelauth.wawelclient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.util.Session;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import industries.angelic.wawelauth.client.picker.AccountChoice;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;

public class SessionBridgeTest {

    @Test
    public void advertisedServerWithoutMojangExcludesMojangFromConnectionTrust() {
        InMemoryProviderDao providerDao = new InMemoryProviderDao();
        ClientProvider mojang = provider("Mojang", "https://authserver.mojang.com");
        ClientProvider alpha = provider("Alpha", "https://alpha.example/authserver");
        providerDao.create(mojang);
        providerDao.create(alpha);

        SessionBridge bridge = new SessionBridge(
            null,
            providerDao,
            new InMemoryAccountDao(),
            null,
            launcherSession("launcher-token"));

        List<ClientProvider> trusted = bridge
            .buildConnectionTrustedProviders(alpha, advertisedCapabilities("https://alpha.example/authserver"));

        Assert.assertTrue(containsProvider(trusted, "Alpha"));
        Assert.assertFalse(containsProvider(trusted, "Mojang"));
    }

    @Test
    public void unsignedProfilesDoNotPopulateSignedCacheEntries() {
        UUID profileId = UUID.fromString("aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb");
        GameProfile unsignedProfile = profileWithTextures(profileId, null);

        java.util.Map<String, GameProfile> cache = new java.util.HashMap<>();
        SessionBridge.putFetchedProfileInCache(
            cache,
            "provider:alpha|" + profileId + "|U",
            "provider:alpha|" + profileId + "|S",
            unsignedProfile,
            false);

        Assert.assertSame(unsignedProfile, cache.get("provider:alpha|" + profileId + "|U"));
        Assert.assertNull(cache.get("provider:alpha|" + profileId + "|S"));
    }

    @Test
    public void signedProfilesCanSatisfyUnsignedCacheEntries() {
        UUID profileId = UUID.fromString("cccccccc-1111-2222-3333-dddddddddddd");
        GameProfile signedProfile = profileWithTextures(profileId, "sig");

        java.util.Map<String, GameProfile> cache = new java.util.HashMap<>();
        SessionBridge.putFetchedProfileInCache(
            cache,
            "provider:alpha|" + profileId + "|S",
            "provider:alpha|" + profileId + "|U",
            signedProfile,
            true);

        Assert.assertSame(signedProfile, cache.get("provider:alpha|" + profileId + "|S"));
        Assert.assertSame(signedProfile, cache.get("provider:alpha|" + profileId + "|U"));
    }

    @Test
    public void promptAndPreviewAgreeOnAmbiguousAndExpiredMatches() {
        Accounts accounts = new Accounts();
        ServerCapabilities alpha = advertisedCapabilities(ALPHA_AUTH);
        Assert.assertEquals(AccountChoice.Source.ASK, accounts.bridge.chooseAccount(-1, alpha).source);
        Assert.assertNull(accounts.bridge.peekAccountForUnboundServer(alpha));
        accounts.accountDao.findById(accounts.beta)
            .setStatus(AccountStatus.EXPIRED);
        accounts.bridge.setDefaultAccountId(accounts.beta);
        ServerCapabilities beta = advertisedCapabilities(BETA_AUTH);
        Assert.assertTrue(accounts.bridge.hasAcceptedAccount(beta));
        Assert.assertEquals(AccountChoice.Source.ASK, accounts.bridge.chooseAccount(-1, beta).source);
        Assert.assertNull(accounts.bridge.peekAccountForUnboundServer(beta));
        Assert.assertEquals(AccountChoice.Source.BOUND, accounts.bridge.chooseAccount(accounts.beta, beta).source);
        Assert.assertEquals(AccountChoice.Source.NONE, accounts.bridge.chooseAccount(-1, null).source);
    }

    @Test
    public void explicitBindingWinsOverDefaultWithoutChangingFutureSuggestions() {
        Accounts accounts = new Accounts();
        accounts.bridge.setDefaultAccountId(accounts.alphaFirst);
        ServerCapabilities alpha = advertisedCapabilities(ALPHA_AUTH);
        Assert.assertEquals(accounts.alphaSecond, accounts.bridge.chooseAccount(accounts.alphaSecond, alpha).accountId);
        Assert.assertEquals(accounts.alphaFirst, accounts.bridge.peekAccountForUnboundServer(alpha).account.getId());
        Assert.assertEquals(-1L, accounts.bridge.findSingleMatchingAccountId(alpha));
    }

    @Test
    public void unboundServerTakesTheDefaultAccountItAcceptsOverOtherMatches() {
        Accounts accounts = new Accounts();
        accounts.bridge.setDefaultAccountId(accounts.alphaFirst);

        Assert.assertEquals(
            accounts.alphaFirst,
            accounts.bridge.findAccountForUnboundServer(advertisedCapabilities(ALPHA_AUTH)));
    }

    @Test
    public void unboundServerFallsBackToTheOnlyAcceptedAccount() {
        Accounts accounts = new Accounts();
        accounts.bridge.setDefaultAccountId(accounts.alphaFirst);

        Assert.assertEquals(
            accounts.beta,
            accounts.bridge.findAccountForUnboundServer(advertisedCapabilities(BETA_AUTH)));
    }

    @Test
    public void serverWithoutWawelAuthTakesTheDefaultAccount() {
        Accounts accounts = new Accounts();
        accounts.bridge.setDefaultAccountId(accounts.beta);

        Assert.assertEquals(accounts.beta, accounts.bridge.findAccountForUnboundServer(null));
    }

    @Test
    public void serverWithoutWawelAuthHasNoAccountWithoutADefault() {
        Accounts accounts = new Accounts();

        Assert.assertEquals(-1L, accounts.bridge.findAccountForUnboundServer(null));
    }

    @Test
    public void expiredDefaultAccountIsSkipped() {
        Accounts accounts = new Accounts();
        accounts.accountDao.findById(accounts.alphaFirst)
            .setStatus(AccountStatus.EXPIRED);
        accounts.bridge.setDefaultAccountId(accounts.alphaFirst);

        Assert.assertEquals(
            accounts.alphaSecond,
            accounts.bridge.findAccountForUnboundServer(advertisedCapabilities(ALPHA_AUTH)));
    }

    @Test
    public void serverListShowsTheDefaultAccountAsSuch() {
        Accounts accounts = new Accounts();
        accounts.bridge.setDefaultAccountId(accounts.beta);

        SessionBridge.AutomaticAccount automatic = accounts.bridge.peekAccountForUnboundServer(null);

        Assert.assertEquals(accounts.beta, automatic.account.getId());
        Assert.assertTrue(automatic.isDefault);
    }

    @Test
    public void serverListFollowsANewDefaultAccountRightAway() {
        Accounts accounts = new Accounts();
        ServerCapabilities capabilities = advertisedCapabilities(BETA_AUTH);
        Assert.assertFalse(accounts.bridge.peekAccountForUnboundServer(capabilities).isDefault);

        accounts.bridge.setDefaultAccountId(accounts.beta);

        Assert.assertTrue(accounts.bridge.peekAccountForUnboundServer(capabilities).isDefault);
    }

    @Test
    public void serverAdvertisingAnotherPathOnAProvidersHostAcceptsItsAccounts() {
        // As a server whose fallback names Drasl's account address while the provider uses its authlib-injector one.
        InMemoryProviderDao providerDao = new InMemoryProviderDao();
        providerDao.create(provider("Alpha", ALPHA_AUTH));
        providerDao.create(provider("Drasl", "https://drasl.example/authlib-injector/authserver"));
        InMemoryAccountDao accountDao = new InMemoryAccountDao();
        accountDao.create(account("Alpha", UUID.randomUUID()));
        long drasl = accountDao.create(account("Drasl", UUID.randomUUID()));
        SessionBridge bridge = new SessionBridge(null, providerDao, accountDao, null, launcherSession("token"));

        Assert.assertEquals(
            drasl,
            bridge.findAccountForUnboundServer(advertisedCapabilities("https://drasl.example/account")));
    }

    @Test
    public void modernPingSelectsTheExactIssuerEvenWhenTheAuthUrlIsSharedOrMissing() {
        InMemoryProviderDao providers = new InMemoryProviderDao();
        InMemoryAccountDao accounts = new InMemoryAccountDao();
        ClientProvider upper = provider("Upper", ALPHA_AUTH);
        upper.setSessionServerUrl("https://alpha.example/Studio/session");
        ClientProvider lower = provider("Lower", ALPHA_AUTH);
        lower.setSessionServerUrl("https://alpha.example/studio/session");
        providers.create(upper);
        providers.create(lower);
        long expected = accounts.create(account("Upper", UUID.randomUUID()));
        long other = accounts.create(account("Lower", UUID.randomUUID()));
        SessionBridge bridge = new SessionBridge(null, providers, accounts, null, launcherSession("token"));
        bridge.setDefaultAccountId(other);
        for (String auth : new String[] { null, ALPHA_AUTH }) {
            JsonObject payload = new JsonObject();
            JsonArray descriptors = new JsonArray();
            descriptors.add(advertised(auth, "https://ALPHA.example/Studio/session/", null));
            payload.add("acceptedProviderDescriptors", descriptors);
            JsonArray urls = new JsonArray();
            if (auth != null) urls.add(new JsonPrimitive(auth));
            payload.add("acceptedAuthServerUrls", urls);
            ServerCapabilities caps = ServerCapabilities.fromPayload(payload, 1L);
            Assert.assertEquals(expected, bridge.findAccountForUnboundServer(caps));
            Assert.assertEquals(other, bridge.chooseAccount(other, caps).accountId);
        }
    }

    @Test
    public void advertisedProvidersWeAlreadyHaveAreNotAddedAgain() {
        ClientProvider mojang = provider("Mojang", "https://authserver.mojang.com");
        mojang.setSessionServerUrl("https://sessionserver.mojang.com");
        mojang.setSkinDomains("[\"textures.minecraft.net\"]");
        ClientProvider alpha = provider("Alpha", ALPHA_AUTH);
        alpha.setSessionServerUrl(ALPHA_SESSION);
        alpha.setPublicKeyBase64("alphaKey");
        alpha.setSkinDomains("[\"alpha.example\"]");

        List<ClientProvider> trusted = trusted(
            new ClientProvider[] { mojang, alpha },
            advertised(
                "https://authserver.mojang.com",
                "https://sessionserver.mojang.com",
                null,
                ".minecraft.net",
                "api.minecraftservices.com"),
            advertised(ALPHA_AUTH, ALPHA_SESSION + "/", "alphaKey", "alpha.example", "textures.minecraft.net"),
            advertised(BETA_AUTH, "https://beta.example/sessionserver", null, "beta.example"));

        Assert.assertEquals(3, trusted.size());
        Assert.assertSame(mojang, trusted.get(0));
        Assert.assertSame(alpha, trusted.get(1));
        Assert.assertNull(
            trusted.get(2)
                .getName());
        Assert.assertEquals(
            "https://beta.example/sessionserver",
            trusted.get(2)
                .getLabel());
    }

    @Test
    public void advertisedProviderWithMoreToTrustThanOursIsKept() {
        ClientProvider alpha = provider("Alpha", ALPHA_AUTH);
        alpha.setSessionServerUrl(ALPHA_SESSION);
        alpha.setPublicKeyBase64("alphaKey");
        alpha.setSkinDomains("[\"alpha.example\"]");
        ClientProvider[] own = { alpha };

        Assert.assertEquals(
            2,
            trusted(own, advertised(ALPHA_AUTH, ALPHA_SESSION, "alphaKey", "alpha.example", "cdn.example")).size());
        Assert.assertEquals(2, trusted(own, advertised(ALPHA_AUTH, ALPHA_SESSION, "otherKey", "alpha.example")).size());
        Assert.assertEquals(
            2,
            trusted(own, advertised(ALPHA_AUTH, "https://alpha.example/other", "alphaKey", "alpha.example")).size());
    }

    @Test
    public void advertisedPathsRemainDistinctOnTheSameHost() {
        JsonObject upper = advertised(
            "https://a.invalid/North/authserver",
            "https://a.invalid/North/sessionserver",
            null);
        JsonObject lower = advertised(
            "https://a.invalid/north/authserver",
            "https://a.invalid/north/sessionserver",
            null);
        Assert.assertEquals(2, trusted(new ClientProvider[0], upper, lower).size());

        ClientProvider own = provider("Upper", "https://a.invalid/North/authserver");
        own.setSessionServerUrl("https://a.invalid/North/sessionserver");
        Assert.assertEquals(2, trusted(new ClientProvider[] { own }, upper, lower).size());
    }

    private static List<ClientProvider> trusted(ClientProvider[] own, JsonObject... advertised) {
        InMemoryProviderDao providerDao = new InMemoryProviderDao();
        for (ClientProvider provider : own) {
            providerDao.create(provider);
        }
        JsonObject payload = new JsonObject();
        JsonArray urls = new JsonArray();
        JsonArray providers = new JsonArray();
        for (JsonObject provider : advertised) {
            urls.add(provider.get("authServerUrl"));
            providers.add(provider);
        }
        payload.add("acceptedAuthServerUrls", urls);
        payload.add("acceptedProviderDescriptors", providers);
        return new SessionBridge(null, providerDao, new InMemoryAccountDao(), null, launcherSession("token"))
            .buildConnectionTrustedProviders(null, ServerCapabilities.fromPayload(payload, System.currentTimeMillis()));
    }

    private static JsonObject advertised(String authUrl, String sessionUrl, String key, String... skinDomains) {
        JsonObject provider = new JsonObject();
        provider.addProperty("name", "from the server");
        provider.addProperty("authServerUrl", authUrl);
        provider.addProperty("sessionServerUrl", sessionUrl);
        if (key != null) {
            provider.addProperty("signaturePublickey", key);
        }
        JsonArray domains = new JsonArray();
        for (String domain : skinDomains) {
            domains.add(new JsonPrimitive(domain));
        }
        provider.add("skinDomains", domains);
        return provider;
    }

    private static final String ALPHA_SESSION = "https://alpha.example/sessionserver";
    private static final String ALPHA_AUTH = "https://alpha.example/authserver";
    private static final String BETA_AUTH = "https://beta.example/authserver";

    /** Two Alpha accounts and one Beta account. */
    private static final class Accounts {

        final InMemoryAccountDao accountDao = new InMemoryAccountDao();
        final SessionBridge bridge;
        final long alphaFirst;
        final long alphaSecond;
        final long beta;

        Accounts() {
            InMemoryProviderDao providerDao = new InMemoryProviderDao();
            providerDao.create(provider("Alpha", ALPHA_AUTH));
            providerDao.create(provider("Beta", BETA_AUTH));
            alphaFirst = accountDao.create(account("Alpha", UUID.randomUUID()));
            alphaSecond = accountDao.create(account("Alpha", UUID.randomUUID()));
            beta = accountDao.create(account("Beta", UUID.randomUUID()));
            bridge = new SessionBridge(null, providerDao, accountDao, null, launcherSession("launcher-token"));
        }
    }

    private static Session launcherSession(String token) {
        return new Session(
            "LauncherUser",
            UUID.randomUUID()
                .toString(),
            token,
            "mojang");
    }

    private static ClientProvider provider(String name) {
        return provider(name, null);
    }

    private static ClientProvider provider(String name, String authServerUrl) {
        ClientProvider provider = new ClientProvider();
        provider.setName(name);
        provider.setAuthServerUrl(authServerUrl);
        return provider;
    }

    private static ServerCapabilities advertisedCapabilities(String acceptedAuthServerUrl) {
        JsonObject payload = new JsonObject();
        JsonArray urls = new JsonArray();
        urls.add(new JsonPrimitive(acceptedAuthServerUrl));
        payload.add("acceptedAuthServerUrls", urls);
        return ServerCapabilities.fromPayload(payload, System.currentTimeMillis());
    }

    private static boolean containsProvider(List<ClientProvider> providers, String name) {
        for (ClientProvider provider : providers) {
            if (name.equals(provider.getName())) {
                return true;
            }
        }
        return false;
    }

    private static GameProfile profileWithTextures(UUID profileId, String signature) {
        GameProfile profile = new GameProfile(profileId, "Profile");
        profile.getProperties()
            .put("textures", new Property("textures", "value", signature));
        return profile;
    }

    private static ClientAccount account(String providerName, UUID profileId) {
        ClientAccount account = new ClientAccount();
        account.setProviderName(providerName);
        account.setProfileUuid(profileId);
        account.setProfileName("Profile");
        account.setStatus(AccountStatus.VALID);
        return account;
    }

    private static final class InMemoryProviderDao implements ClientProviderDAO {

        private final List<ClientProvider> providers = new ArrayList<>();

        @Override
        public ClientProvider findByName(String name) {
            for (ClientProvider provider : providers) {
                if (provider.getName() != null && provider.getName()
                    .equals(name)) {
                    return provider;
                }
            }
            return null;
        }

        @Override
        public List<ClientProvider> listAll() {
            return new ArrayList<>(providers);
        }

        @Override
        public void create(ClientProvider provider) {
            providers.add(provider);
        }

        @Override
        public void update(ClientProvider provider) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void rename(String oldName, String newName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String name) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long count() {
            return providers.size();
        }
    }

    private static final class InMemoryAccountDao implements ClientAccountDAO {

        private final List<ClientAccount> accounts = new ArrayList<>();
        private long nextId = 1L;

        @Override
        public ClientAccount findById(long id) {
            for (ClientAccount account : accounts) {
                if (account.getId() == id) {
                    return account;
                }
            }
            return null;
        }

        @Override
        public ClientAccount findByProviderAndUser(String providerName, String userUuid) {
            for (ClientAccount account : accounts) {
                if (equals(providerName, account.getProviderName()) && equals(userUuid, account.getUserUuid())) {
                    return account;
                }
            }
            return null;
        }

        @Override
        public ClientAccount findByProviderAndProfile(String providerName, UUID profileUuid) {
            for (ClientAccount account : accounts) {
                if (equals(providerName, account.getProviderName()) && equals(profileUuid, account.getProfileUuid())) {
                    return account;
                }
            }
            return null;
        }

        @Override
        public ClientAccount findUnboundByProviderAndUser(String providerName, String userUuid) {
            for (ClientAccount account : accounts) {
                if (account.getProfileUuid() == null && equals(providerName, account.getProviderName())
                    && equals(userUuid, account.getUserUuid())) {
                    return account;
                }
            }
            return null;
        }

        @Override
        public List<ClientAccount> findByProvider(String providerName) {
            List<ClientAccount> matches = new ArrayList<>();
            for (ClientAccount account : accounts) {
                if (equals(providerName, account.getProviderName())) {
                    matches.add(account);
                }
            }
            return matches;
        }

        @Override
        public List<ClientAccount> listAll() {
            return new ArrayList<>(accounts);
        }

        @Override
        public long create(ClientAccount account) {
            account.setId(nextId++);
            accounts.add(account);
            return account.getId();
        }

        @Override
        public void update(ClientAccount account) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteByProvider(String providerName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long count() {
            return accounts.size();
        }

        private static boolean equals(Object left, Object right) {
            return left == null ? right == null : left.equals(right);
        }
    }
}
