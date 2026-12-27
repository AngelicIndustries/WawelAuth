package industries.angelic.wawelauth.client.picker;

/** Keyboard focus and viewport for a picker. Moving focus never changes the saved selection. */
public final class PickerList {

    private final AccountPicker picker;
    private final int offset;
    private int first;
    private int focus;
    private int capacity = 1;

    public PickerList(AccountPicker picker) {
        this.picker = picker;
        offset = picker.target.isWorld() ? 1 : 0;
        focus = size() == 0 ? -1 : 0;
        for (int i = 0; i < picker.rows.size(); i++) {
            if (picker.rows.get(i).id == picker.selectedId) {
                focus = i + offset;
                break;
            }
        }
    }

    public int size() {
        return offset + picker.rows.size();
    }

    public int first() {
        return first;
    }

    public int focus() {
        return focus;
    }

    /** Only a world has a leading row for clearing its override. */
    public AccountPicker.Row row(int index) {
        if (index == 0 && offset == 1) return null;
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
