package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilHttpClient;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;
import industries.angelic.wawelauth.wawelclient.storage.ClientProviderDAO;
import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.ping.AccountActionMetadata;

public class AccountManagerTest {

    private static final String AUTH = "https://alpha.example/authserver";

    private final RecordingHttpClient http = new RecordingHttpClient();
    private final InMemoryAccountDao accounts = new InMemoryAccountDao();
    private final SingleProviderDao providers = new SingleProviderDao();
    private final AccountManager manager = new AccountManager(accounts, providers, http);

    @After
    public void shutdown() {
        manager.shutdown();
    }

    @Test
    public void launcherSessionIsNotRefreshed() throws Exception {
        long id = accounts.create(account(null));

        AccountStatus status = manager.refreshAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(AccountStatus.EXPIRED, status);
        Assert.assertEquals(Arrays.asList(AUTH + "/validate"), http.urls);
        Assert.assertEquals(
            "launcher-token",
            accounts.findById(id)
                .getAccessToken());
    }

    @Test
    public void ownSessionIsRefreshed() throws Exception {
        long id = accounts.create(account("own-client"));

        AccountStatus status = manager.refreshAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(AccountStatus.REFRESHED, status);
        Assert.assertEquals(Arrays.asList(AUTH + "/validate", AUTH + "/refresh"), http.urls);
        Assert.assertEquals(
            "refreshed-token",
            accounts.findById(id)
                .getAccessToken());
    }

    @Test
    public void removingLauncherSessionKeepsItValid() throws Exception {
        long id = accounts.create(account(null));

        manager.removeAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertTrue(http.urls.isEmpty());
        Assert.assertNull(accounts.findById(id));
    }

    @Test
    public void removingOwnSessionInvalidatesIt() throws Exception {
        long id = accounts.create(account("own-client"));

        manager.removeAccount(id)
            .get(5, TimeUnit.SECONDS);

        Assert.assertEquals(Arrays.asList(AUTH + "/invalidate"), http.urls);
    }

    @Test
    public void closedRegistrationStillAllowsPasswordChanges() throws Exception {
        long id = accounts.create(account("own-client"));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.actions.addProperty("deleteAccount", false);

        Assert.assertFalse(
            manager.probeSupportsWawelRegister("Alpha")
                .get(5, TimeUnit.SECONDS));
        rejected(manager.register("Alpha", "Profile", "test", null));
        rejected(manager.deleteWawelAuthAccount(id, "test"));
        Assert.assertTrue(http.urls.isEmpty());
        manager.changePassword(id, "test", "changed")
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(
            Arrays.asList(AUTH + "/validate", AUTH + "/refresh", "https://alpha.example/api/wawelauth/change-password"),
            http.urls);
    }

    @Test
    public void inviteIsRequiredBeforeSendingRegistrationAndPolicyIsRechecked() throws Exception {
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.INVITE_ONLY);
        Assert.assertTrue(
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS)
                .requiresInvite());
        rejected(manager.register("Alpha", "Profile", "test", "  "));
        manager.register("Alpha", "Profile", "test", "invitation")
            .get(5, TimeUnit.SECONDS);
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        rejected(manager.register("Alpha", "Profile", "test", "invitation"));
        Assert.assertEquals(Collections.singletonList("https://alpha.example/api/wawelauth/register"), http.urls);
    }

    @Test
    public void deleteOnlyProviderDoesNotOfferPasswordChanges() throws Exception {
        long id = accounts.create(account("own-client"));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.CLOSED);
        http.actions.addProperty("changePassword", false);
        rejected(manager.changePassword(id, "test", "changed"));
        Assert.assertTrue(http.urls.isEmpty());
        manager.deleteWawelAuthAccount(id, "test")
            .get(5, TimeUnit.SECONDS);
        Assert.assertNull(accounts.findById(id));
        Assert.assertEquals(
            Arrays.asList(AUTH + "/validate", AUTH + "/refresh", "https://alpha.example/api/wawelauth/delete-account"),
            http.urls);
    }

    @Test
    public void disabledProviderIsNeverProbedOrSubmitted() throws Exception {
        providers.provider.setApiRoot("https://ely.by/disabled");
        Assert.assertSame(
            AccountActions.DISABLED,
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS));
        rejected(manager.register("Alpha", "Profile", "test", null));
        Assert.assertEquals(0, http.probes);
        Assert.assertTrue(http.urls.isEmpty());
    }

    @Test
    public void failedDiscoveryCanBeRetried() throws Exception {
        Assert.assertSame(
            AccountActions.FAILED,
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS));
        http.actions = AccountActionMetadata.encode(RegistrationPolicy.OPEN);
        Assert.assertTrue(
            manager.probeAccountActions("Alpha")
                .get(5, TimeUnit.SECONDS)
                .canRegister());
        Assert.assertEquals(2, http.probes);
    }

    @Test
    public void textureActionsRecheckProfileRightsBeforeMutating() throws Exception {
        long id = accounts.create(account("own-client"));
        providers.provider.setSessionServerUrl("https://alpha.example/sessionserver");
        Assert.assertNull(manager.peekUploadSupport(id, "Alpha"));
        Assert.assertSame(
            TextureUploadSupport.SKIN_ONLY,
            manager.peekUploadSupport(id, BuiltinProviders.MOJANG_PROVIDER_NAME));
        Assert.assertSame(
            TextureUploadSupport.ALL,
            manager.peekUploadSupport(id, BuiltinProviders.OFFLINE_PROVIDER_NAME));
        Assert.assertEquals(0, http.probes);
        rejected(manager.deleteTexture(id, TextureType.CAPE));
        rejected(manager.uploadTexture(id, TextureType.CAPE, new File("unused"), false));
        rejected(manager.deleteTextures(id));
        Assert.assertTrue(http.urls.isEmpty());
        Assert.assertSame(TextureUploadSupport.SKIN_ONLY, manager.peekUploadSupport(id, "Alpha"));
        manager.deleteTexture(id, TextureType.SKIN)
            .get(5, TimeUnit.SECONDS);
        Assert.assertEquals(
            Arrays.asList(
                AUTH + "/validate",
                AUTH + "/refresh",
                "https://alpha.example/api/user/profile/aaaaaaaa111122223333bbbbbbbbbbbb/skin"),
            http.urls);
    }

    private static void rejected(CompletableFuture<?> future) throws Exception {
        try {
            future.get(5, TimeUnit.SECONDS);
            Assert.fail("Expected unavailable action");
        } catch (ExecutionException rejected) {
            Assert.assertTrue(rejected.getCause() instanceof IllegalArgumentException);
        }
    }

    private static ClientAccount account(String clientToken) {
        ClientAccount account = new ClientAccount();
        account.setProviderName("Alpha");
        account.setUserUuid("aaaaaaaa111122223333bbbbbbbbbbbb");
        account.setProfileUuid(UUID.fromString("aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb"));
        account.setProfileName("Profile");
        account.setAccessToken("launcher-token");
        account.setClientToken(clientToken);
        account.setStatus(AccountStatus.VALID);
        return account;
    }

    /** Rejects every token on /validate and hands out a new one on /refresh. */
    private static final class RecordingHttpClient extends YggdrasilHttpClient {

        private final List<String> urls = new ArrayList<>();
        private JsonObject actions;
        private int probes;

        @Override
        public JsonObject getJson(ClientProvider provider, String url) throws IOException {
            probes++;
            if (url.contains("/session/minecraft/profile/")) {
                return new JsonParser().parse("{properties:[{name:'uploadableTextures',value:'skin'}]}")
                    .getAsJsonObject();
            }
            if (actions == null) throw new IOException("Fixture unavailable");
            JsonObject root = new JsonObject();
            JsonObject meta = new JsonObject();
            JsonObject extension = new JsonObject();
            extension.add("accountActions", actions);
            meta.add("wawelauth", extension);
            root.add("meta", meta);
            return root;
        }

        @Override
        public JsonObject deleteWithAuth(ClientProvider provider, String url, String token) {
            urls.add(url);
            return null;
        }

        @Override
        public JsonObject postJson(ClientProvider provider, String url, JsonObject body)
            throws YggdrasilRequestException {
            urls.add(url);
            if (url.endsWith("/validate")) {
                throw new YggdrasilRequestException(403, "ForbiddenOperationException", "Invalid token.");
            }
            if (url.endsWith("/refresh")) {
                JsonObject response = new JsonObject();
                response.addProperty("accessToken", "refreshed-token");
                response.addProperty("clientToken", "own-client");
                return response;
            }
            return null;
        }
    }

    private static final class SingleProviderDao implements ClientProviderDAO {

        private final ClientProvider provider = new ClientProvider();

        private SingleProviderDao() {
            provider.setName("Alpha");
            provider.setAuthServerUrl(AUTH);
            provider.setApiRoot("https://alpha.example");
        }

        @Override
        public ClientProvider findByName(String name) {
            return provider.getName()
                .equals(name) ? provider : null;
        }

        @Override
        public List<ClientProvider> listAll() {
            return Collections.singletonList(provider);
        }

        @Override
        public void create(ClientProvider provider) {
            throw new UnsupportedOperationException();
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
            return 1;
        }
    }

    private static final class InMemoryAccountDao implements ClientAccountDAO {

        private final Map<Long, ClientAccount> accounts = new LinkedHashMap<>();
        private long nextId = 1L;

        @Override
        public synchronized ClientAccount findById(long id) {
            return accounts.get(id);
        }

        @Override
        public ClientAccount findByProviderAndUser(String providerName, String userUuid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ClientAccount findByProviderAndProfile(String providerName, UUID profileUuid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ClientAccount findUnboundByProviderAndUser(String providerName, String userUuid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public synchronized List<ClientAccount> findByProvider(String providerName) {
            List<ClientAccount> matches = new ArrayList<>();
            for (ClientAccount account : accounts.values()) {
                if (providerName.equals(account.getProviderName())) matches.add(account);
            }
            return matches;
        }

        @Override
        public synchronized List<ClientAccount> listAll() {
            return new ArrayList<>(accounts.values());
        }

        @Override
        public synchronized long create(ClientAccount account) {
            account.setId(nextId++);
            accounts.put(account.getId(), account);
            return account.getId();
        }

        @Override
        public synchronized void update(ClientAccount account) {
            accounts.put(account.getId(), account);
        }

        @Override
        public synchronized void delete(long id) {
            accounts.remove(id);
        }

        @Override
        public void deleteByProvider(String providerName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public synchronized long count() {
            return accounts.size();
        }
    }
}
