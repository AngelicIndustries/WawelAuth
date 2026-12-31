package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;

/** The UI owns the account list. Each connector takes one snapshot for its own connection. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientAccounts {
    // ConnectScreen can install the handshake listener before Netty calls channelActive.
    public interface AccountConnection {
        void wawelauth$bind(ClientAccount account);
        ClientAccount wawelauth$account();
        void wawelauth$assign(User user);
        User wawelauth$user();
    }

    private static volatile AccountBook book = new AccountBook(null);
    private static volatile boolean unavailable;
    private static final Set<ServerAddress> explicitLauncher = new HashSet<>();

    private ClientAccounts() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        try {
            var file = new SessionFile(FMLPaths.GAMEDIR.get(), Path.of(System.getProperty("user.home")));
            List<TrustedProvider> providers;
            try {
                providers = TrustedProvider.configured();
            } catch (IOException | RuntimeException invalid) {
                providers = List.of();
            }
            book = AccountBook.load(file, providers);
        } catch (IOException | GeneralSecurityException | RuntimeException invalid) {
            // Do not overwrite an unreadable store or include any of its contents in a log.
            unavailable = true;
            LogUtils.getLogger().warn("Cannot open Wawel Auth saved sign-ins. Saving disabled.");
        }
    }

    static boolean unavailable() {
        return unavailable;
    }

    static boolean remembered(ClientAccount account) {
        return book.remembered(account);
    }

    static List<ClientAccount> accounts() {
        return book.accounts();
    }

    static void select(ServerData server, ClientAccount account) {
        var address = ServerAddress.parseString(server.ip);
        book.select(address, account);
        if (unavailable && account == null) explicitLauncher.add(address);
    }

    static ClientAccount selected(ServerData server) {
        if (server == null || server.isLan()) return null;
        return book.selected(ServerAddress.parseString(server.ip));
    }

    static void forget(ClientAccount account) {
        book.forget(account);
    }

    public static void join(ClientAccount account, String hash) throws AuthenticationException, IOException {
        account.join(hash, book);
    }

    public static boolean confirmLauncher(Screen parent, Minecraft game, ServerAddress address, ServerData server,
                                           boolean quickPlay) {
        if (!unavailable || server == null || server.isLan() || selected(server) != null
            || explicitLauncher.contains(ServerAddress.parseString(server.ip))) return false;
        game.setScreen(new LauncherWarning(parent, () -> {
            select(server, null);
            ConnectScreen.startConnecting(parent, game, address, server, quickPlay);
        }));
        return true;
    }

    public static ClientAccount attach(AccountConnection connection, ServerData server) {
        ClientAccount selected = selected(server);
        connection.wawelauth$bind(selected);
        return selected;
    }

    public static AccountConnection playing(Minecraft minecraft) {
        var listener = minecraft.getConnection();
        return listener == null ? null : (AccountConnection) listener.getConnection();
    }

    static LoginFlow login(TrustedProvider provider, LoginFlow.View view, PickerScreen parent, DeviceLogin browser) {
        var service = new ProviderService(provider, browser, parent.address(), parent.remember());
        return new LoginFlow(provider.apiRoot(), service, Minecraft.getInstance(), view,
            id -> parent.choose(book.get(id)));
    }

    private record ProviderService(TrustedProvider provider, DeviceLogin browser, ServerAddress address,
                                   boolean remember) implements LoginFlow.Service {
        private LoginStep pending(ClientAccount account) {
            // LoginFlow saves only if this form is still open on the UI thread.
            return LoginStep.ready(() -> CompletableFuture.completedFuture(book.save(account, remember, address)));
        }

        public EnumSet<LoginMethod> loginMethods(String key) {
            return EnumSet.of(provider.browser() == null ? LoginMethod.PASSWORD : LoginMethod.OAUTH);
        }

        public CompletableFuture<LoginStep> beginPassword(String key, String username, String password,
                                                           Consumer<String> progress) {
            return CompletableFuture.supplyAsync(() -> ClientAccount.login(provider, username, password), Util.ioPool())
                .thenApply(this::pending);
        }

        public CompletableFuture<LoginStep> beginOAuth(String key, String hint, Consumer<String> progress,
                                                        Consumer<String> code) {
            return browser.start(code, Util.ioPool()).thenApply(this::pending);
        }

        public CompletableFuture<Long> authenticate(String key, String username, String password) {
            throw new UnsupportedOperationException();
        }

        public CompletableFuture<Long> microsoft(String key, Consumer<String> progress) {
            throw new UnsupportedOperationException();
        }

        public CompletableFuture<Long> oauth(String key, String hint, Consumer<String> progress, Consumer<String> code) {
            throw new UnsupportedOperationException();
        }
    }
}
