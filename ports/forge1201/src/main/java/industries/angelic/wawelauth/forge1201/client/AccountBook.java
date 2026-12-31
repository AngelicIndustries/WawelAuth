package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization.LoginResult;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Changes to accounts and all of their bindings are published together after a successful write. */
final class AccountBook {
    private static final Gson JSON = new Gson();
    private record Address(String host, int port) {}
    private record Entry(TrustedProvider provider, LoginResult session, List<Address> servers) {}
    private record Saved(List<Entry> accounts) {}

    private static final class State {
        final Map<Long, ClientAccount> accounts = new LinkedHashMap<>();
        final Map<ServerAddress, ClientAccount> bindings = new LinkedHashMap<>();
        final Set<ClientAccount> remembered = new HashSet<>();

        State copy() {
            var copy = new State();
            copy.accounts.putAll(accounts);
            copy.bindings.putAll(bindings);
            copy.remembered.addAll(remembered);
            return copy;
        }

        long id(ClientAccount account) {
            for (var entry : accounts.entrySet()) {
                var old = entry.getValue();
                if (old.provider.apiRoot().equals(account.provider.apiRoot())
                    && old.identity().getProfileId().equals(account.identity().getProfileId())) return entry.getKey();
            }
            return 0;
        }
    }

    private final SessionFile file;
    private State state = new State();
    private long sequence;

    AccountBook(SessionFile file) {
        this.file = file;
    }

    static AccountBook load(SessionFile file, List<TrustedProvider> configured) throws IOException, GeneralSecurityException {
        var book = new AccountBook(file);
        String data = file.read();
        if (data == null) return book;
        var state = book.state;
        for (var saved : JSON.fromJson(data, Saved.class).accounts()) {
            // Keep an unavailable binding so a removed provider never silently switches to the launcher.
            // ClientAccount checks the current allowlist again before contacting any issuer.
            var provider = configured.stream().filter(p -> p.apiRoot().equals(saved.provider.apiRoot()))
                .findFirst().orElse(saved.provider);
            var account = ClientAccount.authorized(provider, saved.session);
            if (state.id(account) != 0) throw new IOException("Duplicate saved account");
            state.accounts.put(++book.sequence, account);
            state.remembered.add(account);
            for (var address : saved.servers) {
                if (state.bindings.put(new ServerAddress(address.host, address.port), account) != null)
                    throw new IOException("Duplicate server binding");
            }
        }
        return book;
    }

    private void publish(State next, ClientAccount rotating, LoginResult renewed) {
        if (!state.remembered.isEmpty() || !next.remembered.isEmpty()) {
            var saved = new ArrayList<Entry>();
            for (var account : next.accounts.values()) {
                if (!next.remembered.contains(account)) continue;
                List<Address> servers = next.bindings.entrySet().stream().filter(e -> e.getValue() == account)
                    .map(Map.Entry::getKey).map(a -> new Address(a.getHost(), a.getPort())).toList();
                saved.add(new Entry(account.provider, account == rotating ? renewed : account.session(), servers));
            }
            try {
                file.write(saved.isEmpty() ? null : JSON.toJson(new Saved(saved)));
            } catch (IOException | GeneralSecurityException | RuntimeException failure) {
                throw new IllegalStateException("Could not save sign-ins. Check files or restart.");
            }
        }
        if (rotating != null) rotating.replace(renewed);
        state = next;
    }

    synchronized long save(ClientAccount account, boolean remember, ServerAddress address) {
        var next = state.copy();
        long id = next.id(account);
        if (id == 0) id = ++sequence;
        var old = next.accounts.put(id, account);
        if (old != null) {
            next.remembered.remove(old);
            next.bindings.replaceAll((server, current) -> current == old ? account : current);
        }
        if (remember) next.remembered.add(account);
        next.bindings.put(address, account);
        publish(next, null, null);
        return id;
    }

    synchronized void rotate(ClientAccount account, LoginResult renewed) throws IOException {
        if (!remembered(account)) throw new IOException("Account changed during renewal");
        publish(state, account, renewed);
    }

    synchronized boolean remembered(ClientAccount account) {
        return state.remembered.contains(account);
    }

    synchronized ClientAccount get(long id) {
        return state.accounts.get(id);
    }

    synchronized List<ClientAccount> accounts() {
        return List.copyOf(state.accounts.values());
    }

    synchronized ClientAccount selected(ServerAddress address) {
        return state.bindings.get(address);
    }

    synchronized void select(ServerAddress address, ClientAccount account) {
        if (selected(address) == account) return;
        var next = state.copy();
        if (account == null) next.bindings.remove(address);
        else next.bindings.put(address, account);
        publish(next, null, null);
    }

    synchronized void forget(ClientAccount account) {
        var next = state.copy();
        next.bindings.values().removeIf(bound -> bound == account);
        next.remembered.remove(account);
        next.accounts.values().remove(account);
        publish(next, null, null);
    }
}
