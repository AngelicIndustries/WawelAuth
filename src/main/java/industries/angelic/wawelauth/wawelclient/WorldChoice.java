package industries.angelic.wawelauth.wawelclient;

import java.io.File;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** One existing save or one creation form. A cancelled form has no effect on the next world. */
public final class WorldChoice {

    private final File directory;
    private Row pending;

    public WorldChoice(File directory) {
        this.directory = directory;
    }

    /** Null until Minecraft assigns a save folder to the creation screen. */
    public File directory() {
        return directory;
    }

    public Row current(AccountManager manager) {
        if (directory != null) return AccountSelection.row(WorldAuthSettings.account(directory, manager), null);
        if (pending == null) return null;
        Row row = AccountSelection.row(manager.getAccount(pending.id), null);
        return pending.sameIdentity(row) ? row : null;
    }

    private long selected(AccountManager manager) {
        Row row = current(manager);
        return row == null ? -1 : row.id;
    }

    public AccountPicker open(AccountManager manager) {
        AccountPicker.Target target = directory == null ? AccountPicker.Target.NEW_WORLD : AccountPicker.Target.WORLD;
        return AccountSelection.allAccounts(manager, target, selected(manager));
    }

    public boolean select(AccountManager manager, AccountPicker picker, Row row) {
        ClientAccount account = row == null ? null : manager.getAccount(row.id);
        if (picker.select(row, AccountSelection.row(account, null), selected(manager), false)
            != AccountPicker.Effect.SAVE) return false;
        if (directory == null) {
            pending = row;
            return true;
        }
        WorldAuthSettings.setAccount(directory, account);
        return row == null ? !WorldAuthSettings.hasAccount(directory) : row.sameIdentity(current(manager));
    }

    public void clear(AccountManager manager) {
        select(manager, open(manager), null);
    }

    public void created(File world, AccountManager manager) {
        if (pending == null) return;
        ClientAccount account = manager.getAccount(pending.id);
        if (pending.sameIdentity(AccountSelection.row(account, null))) WorldAuthSettings.setAccount(world, account);
        pending = null;
    }
}
