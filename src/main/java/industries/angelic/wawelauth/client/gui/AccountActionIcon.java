package industries.angelic.wawelauth.client.gui;

/** Shared sprite coordinates for the account manager and vanilla pause menu. */
public enum AccountActionIcon {

    LOGIN(0),
    REGISTER(1),
    REAUTH(2),
    CREDENTIALS(3),
    REMOVE(4),
    TRUST(5),
    FINGERPRINT(6);

    public static final String PATH = "gui/account-action-icons";
    public static final int SIZE = 12;
    public static final int SHEET_WIDTH = SIZE * 7;
    public final int u;

    AccountActionIcon(int index) {
        u = index * SIZE;
    }

}
