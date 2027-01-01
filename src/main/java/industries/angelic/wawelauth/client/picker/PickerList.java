package industries.angelic.wawelauth.client.picker;

/** Keyboard focus and viewport for a picker. Moving focus never changes the saved selection. */
public final class PickerList {

    private final AccountPicker picker;
    private final int offset;
    private final int signIns;
    private int first;
    private int focus;
    private int capacity = 1;

    public PickerList(AccountPicker picker) {
        this(picker, picker.target.isWorld(), 0);
    }

    public PickerList(AccountPicker picker, boolean automatic, int signIns) {
        this.picker = picker;
        offset = automatic ? 1 : 0;
        this.signIns = signIns;
        focus = size() == 0 ? -1 : 0;
        for (int i = 0; i < picker.rows.size(); i++) {
            if (picker.rows.get(i).id == picker.selectedId) {
                focus = i + offset;
                break;
            }
        }
    }

    public int size() {
        return offset + picker.rows.size() + signIns;
    }

    public int first() {
        return first;
    }

    public int focus() {
        return focus;
    }

    /** Non-negative only for a provider sign-in action. */
    public int signInIndex(int index) {
        return index - offset - picker.rows.size();
    }

    /** The optional leading row selects Launcher or clears a world override. Sign-in actions follow the accounts. */
    public AccountPicker.Row row(int index) {
        if (index < 0 || index >= size()) throw new IndexOutOfBoundsException();
        if (index < offset || signInIndex(index) >= 0) return null;
        return picker.rows.get(index - offset);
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
