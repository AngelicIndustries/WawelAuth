package industries.angelic.wawelauth.wawelclient;

import java.util.UUID;
import java.util.regex.Pattern;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;

final class OfflineAccount {

    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    private OfflineAccount() {}

    static ClientAccount create(String username) {
        String name = StringUtil.trimToNull(username);
        if (name == null) throw new IllegalArgumentException("Username is required.");
        if (!NAME.matcher(name)
            .matches()) {
            throw new IllegalArgumentException("Offline account names must use 1-16 letters, digits, or underscores.");
        }
        UUID profile = UuidUtil.offlinePlayerUuid(name);
        ClientAccount account = new ClientAccount();
        account.setProviderName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
        account.setUserUuid(UuidUtil.toUnsigned(profile));
        account.setProfileUuid(profile);
        account.setProfileName(name);
        account.setAccessToken("offline:" + account.getUserUuid());
        markUnauthed(account);
        return account;
    }

    static void markUnauthed(ClientAccount account) {
        account.setStatus(AccountStatus.UNAUTHED);
        account.setLastError(null);
        account.setLastErrorAt(0L);
        account.setLastRefreshAttemptAt(0L);
        account.setConsecutiveFailures(0);
    }
}
