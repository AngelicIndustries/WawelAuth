package industries.angelic.wawelauth.client.auth;

/** Local checks common to both account managers. The provider decides password policy. */
public final class PasswordChange {

    private PasswordChange() {}

    public static String error(String current, String next, String confirmation) {
        if (current == null || current.isEmpty()) return "wawelauth.gui.credentials.error.current_required";
        if (next == null || next.isEmpty()) return "wawelauth.gui.credentials.error.new_required";
        if (!next.equals(confirmation)) return "wawelauth.gui.credentials.error.mismatch";
        if (next.equals(current)) return "wawelauth.gui.credentials.error.same_password";
        return null;
    }
}
