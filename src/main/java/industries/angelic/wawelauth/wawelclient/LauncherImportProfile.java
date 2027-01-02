package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.util.Objects;
import java.util.UUID;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.storage.ClientAccountDAO;

/** A public profile is an offer to the player, never proof of account ownership. */
public class LauncherImportProfile {

    private final String providerName;
    private final UUID profileUuid;
    private final String username;

    public LauncherImportProfile(String providerName, UUID profileUuid, String username) {
        this.providerName = Objects.requireNonNull(providerName);
        this.profileUuid = Objects.requireNonNull(profileUuid);
        this.username = Objects.requireNonNull(username);
    }

    public String getProviderName() {
        return providerName;
    }

    public UUID getProfileUuid() {
        return profileUuid;
    }

    public String getUsername() {
        return username;
    }

    public boolean matches(ClientAccount account) {
        return account != null && providerName.equals(account.getProviderName())
            && profileUuid.equals(account.getProfileUuid());
    }

    ClientAccount existing(ClientAccountDAO accounts) {
        return accounts.findByProviderAndProfile(providerName, profileUuid);
    }

    public ClientAccount existing(AccountStore store) {
        return existing(store.accounts);
    }

    public TrustedProvider destination(AccountStore store) {
        ClientProvider provider = store.registry.getProvider(providerName);
        return TrustedProvider.from(store.registry.applyRuntimeOverrides(provider));
    }

    /** A completed sign-in may be for another browser profile, or its target may have changed. */
    public AccountSelection selection(AccountStore store, TrustedProvider offered, long id) {
        TrustedProvider current = destination(store);
        if (offered == null || !providerName.equals(offered.name())
            || !offered.sameEndpoints(current)
            || !Objects.equals(offered.localFingerprint(), current.localFingerprint())) return null;
        ClientAccount account = store.manager.getAccount(id);
        if (!matches(account) || account.getStatus() == AccountStatus.EXPIRED) return null;
        AccountSelection selection = AccountSelection.resolve(store, account);
        return selection != null && providerName.equals(selection.providerName())
            && profileUuid.equals(selection.profile)
            && offered.issuer()
                .equals(selection.issuer())
            && offered.auth()
                .equals(selection.auth()) ? selection : null;
    }

    public boolean suppressed(File directory) {
        return LauncherImportSuppression.isSuppressed(directory, providerName, profileUuid);
    }

    public void suppress(File directory) {
        LauncherImportSuppression.suppress(directory, providerName, profileUuid);
    }
}
