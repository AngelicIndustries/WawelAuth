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
    public static final int PAUSE_SIZE = 20;
    public static final int PAUSE_TOP = 6;
    public static final int PAUSE_INSET = (PAUSE_SIZE - SIZE) / 2;

    public static int pauseLeft(int slot) {
        return 6 + (PAUSE_SIZE + 4) * slot;
    }

    public int color(boolean hovered) {
        if (this == REMOVE) return hovered ? PopupPalette.DANGER : 0xFFD84444;
        return hovered ? PopupPalette.TEXT_PRIMARY : PopupPalette.TEXT_BUTTON_IDLE;
    }

    AccountActionIcon(int index) {
        u = index * SIZE;
    }

}
