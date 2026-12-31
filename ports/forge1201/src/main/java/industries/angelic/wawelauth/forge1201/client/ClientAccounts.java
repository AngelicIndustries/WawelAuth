package industries.angelic.wawelauth.forge1201.client;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.auth.LoginStep;
import industries.angelic.wawelauth.wawelclient.LoginMethod;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** The UI owns the account list. Each connector takes one snapshot for its own connection. */
public final class ClientAccounts {
    // ConnectScreen can install the handshake listener before Netty calls channelActive.
    public interface AccountConnection {
        void wawelauth$bind(ClientAccount account);
        ClientAccount wawelauth$account();
        void wawelauth$assign(User user);
        User wawelauth$user();
    }

    private static final Map<ServerAddress, ClientAccount> bindings = new ConcurrentHashMap<>();
    private static final Map<Long, ClientAccount> accounts = new LinkedHashMap<>();
    private static long sequence;

    private ClientAccounts() {}

    static List<ClientAccount> accounts() {
        return List.copyOf(accounts.values());
    }

    static void select(ServerData server, ClientAccount account) {
        var address = ServerAddress.parseString(server.ip);
        if (account == null) bindings.remove(address);
        else bindings.put(address, account);
    }

    static ClientAccount selected(ServerData server) {
        if (server == null || server.isLan()) return null;
        return bindings.get(ServerAddress.parseString(server.ip));
    }

    static void forget(ClientAccount account) {
        bindings.values().removeIf(bound -> bound == account);
        accounts.values().remove(account);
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

    static LoginFlow login(TrustedProvider provider, LoginFlow.View view, Consumer<ClientAccount> success) {
        return login(provider, view, success, null);
    }

    static LoginFlow login(TrustedProvider provider, LoginFlow.View view, Consumer<ClientAccount> success,
                           DeviceLogin browser) {
        return new LoginFlow(provider.apiRoot(), new ProviderService(provider, browser), Minecraft.getInstance(), view,
            id -> success.accept(accounts.get(id)));
    }

    private static LoginStep pending(ClientAccount account) {
        // LoginFlow calls save on the UI thread only if the screen is still open.
        return LoginStep.ready(() -> {
            for (var entry : accounts.entrySet()) {
                var existing = entry.getValue();
                if (existing.provider.equals(account.provider)
                    && existing.identity().getProfileId().equals(account.identity().getProfileId())) {
                    entry.setValue(account);
                    bindings.replaceAll((address, current) -> current == existing ? account : current);
                    return CompletableFuture.completedFuture(entry.getKey());
                }
            }
            accounts.put(++sequence, account);
            return CompletableFuture.completedFuture(sequence);
        });
    }

    private record ProviderService(TrustedProvider provider, DeviceLogin browser) implements LoginFlow.Service {
        public EnumSet<LoginMethod> loginMethods(String key) {
            return EnumSet.of(provider.browser() == null ? LoginMethod.PASSWORD : LoginMethod.OAUTH);
        }

        public CompletableFuture<LoginStep> beginPassword(String key, String username, String password,
                                                           Consumer<String> progress) {
            return CompletableFuture.supplyAsync(() -> ClientAccount.login(provider, username, password), Util.ioPool())
                .thenApply(ClientAccounts::pending);
        }

        public CompletableFuture<LoginStep> beginOAuth(String key, String hint, Consumer<String> progress,
                                                        Consumer<String> code) {
            return browser.start(code, Util.ioPool()).thenApply(ClientAccounts::pending);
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
