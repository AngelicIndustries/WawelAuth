package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/** Protocol operations run under the account lock. Only AccountManager writes the resulting state. */
abstract class AccountSession {

    abstract void validate(ClientProvider provider, ClientAccount account)
        throws IOException, YggdrasilRequestException;

    abstract void refresh(ClientProvider provider, ClientAccount account) throws IOException, YggdrasilRequestException;

    abstract String refreshUnavailableReason(ClientAccount account);

    boolean isRejection(Exception failure) {
        return failure instanceof YggdrasilRequestException
            && isAuthFailureStatus(((YggdrasilRequestException) failure).getHttpStatus());
    }

    static boolean isAuthFailureStatus(int status) {
        return status == 400 || status == 401 || status == 403;
    }

    final void validateOrRefresh(ClientProvider provider, ClientAccount account) {
        long now = System.currentTimeMillis();
        account.setLastRefreshAttemptAt(now);
        try {
            validate(provider, account);
            success(account, AccountStatus.VALID, now);
            return;
        } catch (IOException | YggdrasilRequestException failure) {
            if (!isRejection(failure)) {
                failed(account, AccountStatus.UNVERIFIED, failure.getMessage());
                return;
            }
        }

        // Imported launcher sessions can be validated, but only their owner may renew them.
        String unavailable = refreshUnavailableReason(account);
        if (unavailable != null) {
            failed(account, AccountStatus.EXPIRED, unavailable);
            return;
        }
        try {
            refresh(provider, account);
            success(account, AccountStatus.REFRESHED, now);
        } catch (IOException | YggdrasilRequestException failure) {
            failed(
                account,
                isRejection(failure) ? AccountStatus.EXPIRED : AccountStatus.UNVERIFIED,
                failure.getMessage());
        }
    }

    private static void success(ClientAccount account, AccountStatus status, long now) {
        account.setStatus(status);
        account.setLastValidatedAt(now);
        account.setConsecutiveFailures(0);
        account.setLastError(null);
        if (status == AccountStatus.REFRESHED) account.setTokenIssuedAt(now);
        ClientPlatform.debug("Account " + account.getId() + " on " + account.getProviderName() + ": " + status);
    }

    static void failed(ClientAccount account, AccountStatus status, String error) {
        long now = System.currentTimeMillis();
        account.setStatus(status);
        account.setLastError(error);
        account.setLastErrorAt(now);
        account.setLastRefreshAttemptAt(now);
        if (status == AccountStatus.UNVERIFIED) {
            account.setConsecutiveFailures(account.getConsecutiveFailures() + 1);
        }
        ClientPlatform.debug("Account " + account.getId() + " on " + account.getProviderName() + ": " + status);
    }
}
