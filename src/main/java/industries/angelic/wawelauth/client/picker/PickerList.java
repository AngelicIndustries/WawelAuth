package industries.angelic.wawelauth.client.picker;

import java.util.ArrayList;
import java.util.List;

/** Keyboard focus and viewport for a picker. Moving focus never changes the saved selection. */
public final class PickerList {

    private final List<AccountPicker.Row> rows;
    private final AccountPicker.Row launcherAccount;
    private final int offset;
    private final int signIns;
    private int first;
    private int focus;
    private int capacity = 1;

    public PickerList(AccountPicker picker) {
        this(picker, picker.target.isWorld(), 0, null);
    }

    public PickerList(AccountPicker picker, boolean automatic, int signIns, AccountPicker.Row launcher) {
        // Preserve the original row objects for selection validation and the edit action.
        rows = new ArrayList<>(picker.rows);
        launcherAccount = matchingAccount(launcher);
        if (launcherAccount != null) rows.remove(launcherAccount);
        offset = automatic ? 1 : 0;
        this.signIns = signIns;
        focus = size() == 0 ? -1 : 0;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id == picker.selectedId) {
                focus = i + offset;
                break;
            }
        }
    }

    private AccountPicker.Row matchingAccount(AccountPicker.Row launcher) {
        if (launcher == null || launcher.uuid == null || launcher.provider == null) return null;
        for (AccountPicker.Row row : rows) {
            if (launcher.uuid.equals(row.uuid) && launcher.provider.equals(row.provider)) return row;
        }
        return null;
    }

    public int size() {
        return offset + rows.size() + signIns;
    }

    public int first() {
        return first;
    }

    public int focus() {
        return focus;
    }

    /** Non-negative only for a provider sign-in action. */
    public int signInIndex(int index) {
        return index - offset - rows.size();
    }

    /** The editable saved account, if any. Activating the leading row still chooses the launcher. */
    public AccountPicker.Row row(int index) {
        if (index < 0 || index >= size()) throw new IndexOutOfBoundsException();
        if (index < offset) return launcherAccount;
        if (signInIndex(index) >= 0) return null;
        return rows.get(index - offset);
    }

    public void resize(int visibleRows) {
        capacity = Math.max(1, visibleRows);
        move(0);
    }

    public void move(int delta) {
        if (size() == 0) return;
        focus = Math.min(size() - 1, Math.max(0, focus + delta));
        if (focus < first) first = focus;
        if (focus >= first + capacity) first = focus - capacity + 1;
        first = Math.min(first, Math.max(0, size() - capacity));
    }

    public void scroll(int delta) {
        if (size() <= capacity) return;
        first = Math.max(0, Math.min(size() - capacity, first + delta));
        focus = Math.max(first, Math.min(first + capacity - 1, focus));
    }
}
