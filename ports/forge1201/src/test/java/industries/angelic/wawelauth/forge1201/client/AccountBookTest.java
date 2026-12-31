package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.Http;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class AccountBookTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private Path game, home;
    private final UUID id = UUID.randomUUID();
    private final TrustedProvider one = new TrustedProvider("One", "https://one.example");
    private final TrustedProvider two = new TrustedProvider("Two", "https://two.example");
    private final ServerAddress a = new ServerAddress("localhost", 25565);
    private final ServerAddress b = new ServerAddress("localhost", 25566);
    private AccountBook book;

    @Before
    public void setup() throws Exception {
        game = temp.newFolder("game").toPath();
        home = temp.newFolder("home").toPath();
        book = reopen();
    }

    private AccountBook reopen() throws Exception {
        return AccountBook.load(new SessionFile(game, home), List.of(one, two));
    }

    private ClientAccount player(TrustedProvider provider) {
        return ClientAccount.authorized(provider, new LoginResult("Test", id, "fixture", "renew", "client"));
    }

    @Test
    public void temporaryLoginsDoNotCreateFilesOrRestoreAnOldBinding() throws Exception {
        book.save(player(one), false, a);
        assertTrue(reopen().accounts().isEmpty());
        assertEquals(0, game.toFile().list().length);
        assertEquals(0, home.toFile().list().length);
        book.save(player(two), true, a);
        book.save(player(one), false, a);
        var fresh = reopen();
        assertEquals(1, fresh.accounts().size());
        assertNull(fresh.selected(a));
    }

    @Test
    public void issuerAndUuidOwnAllBindingsEvenAfterRelabeling() throws Exception {
        var first = player(one);
        book.save(first, true, a);
        book.select(b, first);
        book.save(player(two), true, new ServerAddress("other", 25565));
        var renamed = new TrustedProvider("New label", one.apiRoot());
        book = AccountBook.load(new SessionFile(game, home), List.of(renamed, two));
        assertEquals(2, book.accounts().size());
        assertEquals(renamed, book.selected(a).provider);
        assertSame(book.selected(a), book.selected(b));
        var replacement = player(renamed);
        book.save(replacement, true, b);
        assertSame(replacement, book.selected(a));
        book.select(a, null);
        var fresh = reopen();
        assertNull(fresh.selected(a));
        assertNotNull(fresh.selected(b));
        fresh.forget(fresh.selected(b));
        assertNull(reopen().selected(b));
        assertEquals(1, reopen().accounts().size());
    }

    @Test
    public void staleGameCannotOverwriteChangesOrResurrectForgottenAccount() throws Exception {
        var player = player(one);
        book.save(player, true, a);
        var stale = reopen();
        book.forget(player);
        assertThrows(IllegalStateException.class, () -> stale.select(b, stale.selected(a)));
        assertNull(stale.selected(b));
        assertTrue(reopen().accounts().isEmpty());
        assertThrows(IOException.class, () -> book.rotate(player, player.session()));
    }

    @Test
    public void copiedOrDamagedFileCannotBeLoadedOrOverwritten() throws Exception {
        book.save(player(one), true, a);
        Path copy = temp.newFolder("copy").toPath();
        var saved = game.resolve(".wawelauth-sessions");
        Files.copy(saved, copy.resolve(saved.getFileName()));
        assertThrows(GeneralSecurityException.class, () -> new SessionFile(copy, home).read());
        byte[] data = Files.readAllBytes(saved);
        data[data.length - 1] ^= 1;
        Files.write(saved, data);
        assertThrows(GeneralSecurityException.class, this::reopen);
        assertThrows(IllegalStateException.class, () -> book.select(a, null));
        assertArrayEquals(data, Files.readAllBytes(saved));
    }

    @Test
    public void onlyExpiredRememberedSessionsRenewOnceAndKeepRotatedCredentials() throws Exception {
        var ely = new TrustedProvider("Ely.by", "https://account.ely.by/api/authlib-injector");
        var account = player(ely);
        book.save(account, true, a);
        var calls = new ArrayList<String>();
        account.join(token -> {
            calls.add(token);
            if (token.equals("fixture")) throw new InvalidCredentialsException();
        }, book, (url, mime, body, bearer) -> {
            var result = new JsonObject();
            if (url.endsWith("/token")) {
                assertTrue(body.contains("refresh_token=renew"));
                result.addProperty("access_token", "fresh");
                result.addProperty("refresh_token", "rotated");
            } else {
                assertEquals("fresh", bearer);
                result.addProperty("username", "Test");
                result.addProperty("uuid", id.toString());
            }
            return result;
        });
        assertEquals(List.of("fixture", "fresh"), calls);
        var restored = reopen().selected(a);
        assertEquals("rotated", restored.session().getRefreshToken());
        assertEquals("fresh", restored.session().getAccessToken());
        assertEquals("", restored.identity().getAccessToken());
    }

    @Test
    public void littleSkinRenewsOnlyTheRememberedCharacterAndRetainsItsGrant() throws Exception {
        var little = new TrustedProvider("LittleSkin", "https://littleskin.cn/api/yggdrasil");
        var player = player(little);
        book.save(player, true, b);
        var requests = new ArrayList<String>();
        player.join(token -> {
            if (token.equals("fixture")) throw new InvalidCredentialsException();
            assertEquals("game", token);
        }, book, (url, mime, body, bearer) -> {
            requests.add(url);
            var result = new JsonObject();
            if (url.endsWith("/token")) {
                assertTrue(body.contains("refresh_token=renew"));
                result.addProperty("access_token", "grant");
            } else {
                assertTrue(body.contains(id.toString().replace("-", "")));
                assertEquals("grant", bearer);
                result.addProperty("accessToken", "game");
            }
            return result;
        });
        assertEquals(List.of("https://open.littleskin.cn/oauth/token", little.apiRoot() + "/authserver/oauth"), requests);
        var saved = reopen().selected(b).session();
        assertEquals("game", saved.getAccessToken());
        assertEquals("renew", saved.getRefreshToken());
        assertEquals(id, saved.getProfileUuid());
    }

    @Test
    public void savingRequiresAKeyOutsideTheGameDirectory() throws Exception {
        var nested = AccountBook.load(new SessionFile(game, game), List.of(one));
        assertThrows(IllegalStateException.class, () -> nested.save(player(one), true, b));
        assertNull(nested.selected(b));
        assertEquals(0, game.toFile().list().length);
    }

    @Test
    public void missingProviderRetainsBindingWithoutChangingIssuer() throws Exception {
        book.save(player(one), true, b);
        var other = new TrustedProvider(one.name(), "https://different.example");
        var restored = AccountBook.load(new SessionFile(game, home), List.of(other));
        assertEquals(one, restored.selected(b).provider);
        assertEquals(one.apiRoot() + "/sessionserver", restored.selected(b).issuer());
    }

    @Test
    public void rejectWrongProfileAndNeverRenewOnOutageOrTemporaryLogin() throws Exception {
        var account = player(one);
        book.save(account, true, a);
        var attempts = new AtomicInteger();
        var result = new JsonObject();
        var profile = new JsonObject();
        profile.addProperty("id", UUID.randomUUID().toString());
        profile.addProperty("name", "Test");
        result.add("selectedProfile", profile);
        result.addProperty("clientToken", "client");
        result.addProperty("accessToken", "other");
        Http http = (url, mime, body, bearer) -> {
            attempts.incrementAndGet();
            return result;
        };
        assertThrows(AuthenticationUnavailableException.class,
            () -> account.join(token -> { throw new AuthenticationUnavailableException(); }, book, http));
        assertThrows(InvalidCredentialsException.class,
            () -> player(two).join(token -> { throw new InvalidCredentialsException(); }, book, http));
        assertEquals(0, attempts.get());
        assertThrows(IOException.class,
            () -> account.join(token -> { throw new InvalidCredentialsException(); }, book, http));
        assertEquals(1, attempts.get());
        assertEquals("fixture", reopen().selected(a).session().getAccessToken());
        profile.addProperty("id", id.toString());
        assertThrows(InvalidCredentialsException.class,
            () -> account.join(token -> { throw new InvalidCredentialsException(); }, book, http));
        assertEquals(2, attempts.get());
    }
}
