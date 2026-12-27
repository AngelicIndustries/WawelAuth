package industries.angelic.wawelauth.wawelclient;

import java.util.EnumSet;

/** A provider can offer several ways to sign in. Each saved account uses just one for renewal. */
public enum LoginMethod {

    OFFLINE,
    PASSWORD,
    MICROSOFT,
    OAUTH;

    static LoginMethod forAccount(EnumSet<LoginMethod> methods, boolean hasRefreshToken) {
        if (methods.contains(OFFLINE)) return OFFLINE;
        if (methods.contains(MICROSOFT)) return MICROSOFT;
        if (methods.contains(OAUTH) && hasRefreshToken) return OAUTH;
        return PASSWORD;
    }
}
