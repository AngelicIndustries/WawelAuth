package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;

/** Credential-free identity captured by a connection. Always re-read the account before use. */
public final class AccountSelection {

    public final long id;
    public final UUID profile;
    public final String name;
    private final TrustedProvider provider;

    public AccountSelection(long id, UUID profile, String name, TrustedProvider provider) {
        this.id = id;
        this.profile = profile;
        this.name = name;
        this.provider = java.util.Objects.requireNonNull(provider);
    }

    private AccountSelection(ClientAccount offline) {
        id = offline.getId();
        profile = offline.getProfileUuid();
        name = offline.getProfileName();
        provider = null;
    }

    public boolean offline() {
        return provider == null;
    }

    public String providerName() {
        return offline() ? BuiltinProviders.OFFLINE_PROVIDER_NAME : provider.name();
    }

    public String issuer() {
        return offline() ? "offline" : provider.issuer();
    }

    public String auth() {
        return offline() ? "" : provider.auth();
    }

    private static AccountSelection resolve(AccountStore store, ClientAccount row) {
        if (row == null || row.getProfileUuid() == null
            || row.getProfileName() == null
            || !row.getProfileName()
                .matches("[A-Za-z0-9_]{1,16}"))
            return null;
        if (BuiltinProviders.isOfflineProvider(row.getProviderName())) {
            return UuidUtil.offlinePlayerUuid(row.getProfileName())
                .equals(row.getProfileUuid()) ? new AccountSelection(row) : null;
        }
        TrustedProvider provider = TrustedProvider
            .from(store.registry.applyRuntimeOverrides(store.registry.getProvider(row.getProviderName())));
        return provider == null ? null
            : new AccountSelection(row.getId(), row.getProfileUuid(), row.getProfileName(), provider);
    }

    public static AccountSelection resolve(AccountStore store, long id) {
        return resolve(store, store.manager.getAccount(id));
    }

    public static AccountSelection restore(AccountStore store, long id, String address, String originalAddress,
        String profile, String issuer, String auth) {
        if (store == null || !originalAddress.equals(address)) return null;
        AccountSelection choice = resolve(store, id);
        return choice != null && profile.equals(choice.profile.toString())
            && issuer.equals(choice.issuer())
            && auth.equals(choice.auth()) ? choice : null;
    }

    public static AccountPicker.Row row(ClientAccount account, AccountStatus cached) {
        if (account == null) return null;
        return new AccountPicker.Row(
            account.getId(),
            account.getProviderName(),
            ProviderDisplayName.displayName(account.getProviderName()),
            account.getProfileUuid(),
            account.getProfileName(),
            cached != null ? cached : account.getStatus());
    }

    /** World pickers include offline accounts and accounts needing reauthentication. */
    public static AccountPicker allAccounts(AccountManager manager, AccountPicker.Target target, long selected) {
        List<AccountPicker.Row> rows = new ArrayList<>();
        if (manager != null) for (ClientAccount account : manager.listAccounts()) {
            if (!target.isWorld() || account.getProfileUuid() != null && account.getProfileName() != null)
                rows.add(row(account, manager.getAccountStatus(account.getId())));
        }
        return new AccountPicker(target, selected, rows);
    }

    public static AccountPicker picker(AccountStore store, AccountPicker.Target target, long selected,
        List<TrustedProvider> accepted) {
        List<AccountPicker.Row> rows = new ArrayList<>();
        if (store != null) for (ClientAccount account : store.manager.listAccounts()) {
            if (account.getProfileUuid() == null || account.getProfileName() == null) continue;
            if (account.getId() != selected && accepted.stream()
                .noneMatch(
                    p -> p.name()
                        .equals(account.getProviderName())))
                continue;
            rows.add(row(account, store.manager.getAccountStatus(account.getId())));
        }
        return new AccountPicker(target, selected, rows);
    }

    public static AccountSelection choose(AccountStore store, AccountPicker picker, AccountPicker.Row selected,
        long current, boolean fromLogin) {
        ClientAccount account = store.manager.getAccount(selected.id);
        AccountPicker.Effect effect = picker.select(selected, row(account, null), current, fromLogin);
        if (!effect.saves()) return null;
        return resolve(store, account);
    }

    public void join(AccountStore store, String serverId) throws IOException {
        if (offline()) throw new IOException("Offline profiles cannot sign in to an online server");
        for (int attempt = 0; attempt < 2; attempt++) {
            ClientAccount row = store.manager.getAccount(id);
            if (row == null || !profile.equals(row.getProfileUuid()) || !name.equals(row.getProfileName()))
                throw new IOException("Account changed");
            ClientProvider destination = store.registry
                .applyRuntimeOverrides(store.registry.getProvider(row.getProviderName()));
            if (!provider.sameEndpoints(TrustedProvider.from(destination))) throw new IOException("Provider changed");
            try {
                String token = store.manager.getUsableAccessToken(row);
                if (token == null || token.isEmpty()) throw new IOException("Sign in again");
                store.http.joinServer(destination, profile, token, serverId);
                return;
            } catch (YggdrasilRequestException e) {
                if (attempt != 0 || e.getHttpStatus() != 403) throw new IOException("Provider rejected join");
                AccountStatus status = store.manager.refreshAccount(id)
                    .join();
                if (status != AccountStatus.REFRESHED && status != AccountStatus.VALID)
                    throw new IOException("Sign in again");
            }
        }
    }
}
