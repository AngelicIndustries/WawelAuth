package industries.angelic.wawelauth.wawelcore.data;

import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;

/** Account operations available at one provider. Registration policy is independent of existing accounts. */
public final class AccountActions {

    public enum Status {
        READY,
        PENDING,
        FAILED,
        DISABLED,
        UNSUPPORTED
    }

    public static final AccountActions PENDING = new AccountActions(Status.PENDING);
    public static final AccountActions FAILED = new AccountActions(Status.FAILED);
    public static final AccountActions DISABLED = new AccountActions(Status.DISABLED);
    public static final AccountActions UNSUPPORTED = new AccountActions(Status.UNSUPPORTED);

    /** Older WA servers accept an optional invitation and enforce registration policy on submit. */
    public static final AccountActions LEGACY = new AccountActions(Status.READY, RegistrationPolicy.OPEN, true, true);

    private final Status status;
    private final RegistrationPolicy registration;
    private final boolean changePassword;
    private final boolean deleteAccount;
    private final boolean factors;

    private AccountActions(Status status) {
        this(status, RegistrationPolicy.CLOSED, false, false);
    }

    private AccountActions(Status status, RegistrationPolicy registration, boolean changePassword,
        boolean deleteAccount) {
        this(status, registration, changePassword, deleteAccount, false);
    }

    private AccountActions(Status status, RegistrationPolicy registration, boolean changePassword,
        boolean deleteAccount, boolean factors) {
        this.factors = factors;
        this.status = status;
        this.registration = registration;
        this.changePassword = changePassword;
        this.deleteAccount = deleteAccount;
    }

    public static AccountActions available(RegistrationPolicy registration, boolean changePassword,
        boolean deleteAccount) {
        return new AccountActions(
            Status.READY,
            registration != null ? registration : RegistrationPolicy.CLOSED,
            changePassword,
            deleteAccount);
    }

    public Status status() {
        return status;
    }

    public boolean canRegister() {
        return registration != RegistrationPolicy.CLOSED;
    }

    public boolean requiresInvite() {
        return registration == RegistrationPolicy.INVITE_ONLY;
    }

    public boolean canChangePassword() {
        return changePassword;
    }

    public boolean canDeleteAccount() {
        return deleteAccount;
    }

    public AccountActions withFactors() {
        return status == Status.READY ? new AccountActions(status, registration, changePassword, deleteAccount, true)
            : this;
    }

    public boolean canManageFactors() {
        return factors;
    }

    public boolean canManageCredentials() {
        return changePassword || deleteAccount || factors;
    }
}
