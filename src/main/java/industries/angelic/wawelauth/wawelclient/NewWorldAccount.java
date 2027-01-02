package industries.angelic.wawelauth.wawelclient;

import java.io.File;

/** Wait for the actual launch directory. Other mods can rename it after Create is pressed. */
public final class NewWorldAccount {

    private static WorldChoice choice = new WorldChoice(null);
    private static boolean creating;

    private NewWorldAccount() {}

    public static WorldChoice choice() {
        return choice;
    }

    public static void reset() {
        choice = new WorldChoice(null);
        creating = false;
    }

    public static void creating() {
        creating = true;
    }

    public static void bindIfCreating(File directory, AccountManager manager) {
        if (!creating) return;
        choice.created(directory, manager);
        reset();
    }
}
