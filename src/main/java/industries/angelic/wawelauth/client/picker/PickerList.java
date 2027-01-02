package industries.angelic.wawelauth.client.picker;

import java.util.List;

/** Keyboard focus and viewport for a picker. Moving focus never changes the saved selection. */
public final class PickerList {

    private final List<AccountPicker.Row> rows;
    private final int offset;
    private int first;
    private int focus;
    private int capacity = 1;

    public PickerList(AccountPicker picker) {
        rows = picker.rows;
        offset = picker.target.isWorld() ? 1 : 0;
        focus = size() == 0 ? -1 : 0;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id == picker.selectedId) {
                focus = i + offset;
                break;
            }
        }
    }

    public int size() {
        return offset + rows.size();
    }

    public int first() {
        return first;
    }

    public int focus() {
        return focus;
    }

    /** Only a world picker has a leading fallback row. */
    public AccountPicker.Row row(int index) {
        if (index < 0 || index >= size()) throw new IndexOutOfBoundsException();
        if (index < offset) return null;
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
