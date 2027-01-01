package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.EDIT;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.PAD;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.ROW;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.PickerList;

/** One picker for saved servers, pending joins and worlds. Hosts own the binding and navigation. */
public final class PickerPopup extends PopupView {

    public interface Surface extends Canvas {

        void face(Row row, int x, int y, boolean active);

        void editIcon(int x, int y, int color);

        void clip(int x, int y, int width, int height);

        void unclip();

        int textWidth(String text);
    }

    public enum Key {
        TAB,
        UP,
        DOWN,
        PAGE_UP,
        PAGE_DOWN,
        HOME,
        END,
        ENTER
    }

    private static final String SERVER = "wawelauth.gui.server_picker.";
    private static final String COMMON = "wawelauth.gui.common.";

    private static final class Action {

        final String label;
        final Runnable open;

        Action(String label, Runnable open) {
            this.label = label;
            this.open = open;
        }
    }

    private final AccountPicker picker;
    private final String heading, subtitle;
    private final Consumer<Row> choose, manage;
    private final Runnable back, manager;
    private final List<Action> dialogs = new ArrayList<>();
    private final List<Action> signIns = new ArrayList<>();
    private final Scrollbar bar = new Scrollbar();
    private String automatic, localName, status, detail, resolving;
    private Row launcher;
    private boolean automaticSelected;
    private int statusColor;
    private Runnable local, cycle, join, login, register;
    private Supplier<String> assistance;
    private boolean localAvailable;
    private PickerList list;
    private StandalonePickerLayout box;
    private int offset, actionsStart, focused = -1, hovered = -1;
    private boolean keyboard;
    private long hoverStart;
    private String clipped;
    private Control assistanceButton;

    public PickerPopup(AccountPicker picker, String name, Runnable back, Runnable manager, Consumer<Row> choose,
        Consumer<Row> manage) {
        super(picker.target == AccountPicker.Target.JOIN ? SERVER + "join_heading" : SERVER + "heading");
        this.picker = picker;
        heading = picker.target.isWorld() ? name : title;
        subtitle = picker.target.isWorld() ? null : name == null || name.isEmpty() ? tr(COMMON + "server") : name;
        this.back = back;
        this.manager = manager;
        this.choose = choose;
        this.manage = manage;
    }

    public void launcher(Row profile) {
        launcher = profile;
        automatic(tr(SERVER + "launcher", profile.name), picker.selectedId == AccountPicker.LAUNCHER);
    }

    public void automatic(String label, boolean selected) {
        automatic = label;
        automaticSelected = selected;
    }

    public void signIn(String label, Runnable open) {
        signIns.add(new Action(label, open));
    }

    public void status(String label, int color, String tooltip) {
        status = label == null || label.isEmpty() ? null : label;
        statusColor = color;
        detail = tooltip;
    }

    public void local(String provider, boolean available, Runnable open) {
        localName = provider;
        localAvailable = available;
        local = open;
    }

    public void credentials(Runnable login, Runnable register) {
        this.login = login;
        this.register = register;
    }

    /** A target can contribute another dialog without defining its own layout or input handling. */
    public void dialog(String key, Runnable open) {
        dialogs.add(new Action(tr(key), open));
    }

    public void assistance(Supplier<String> labelKey, Runnable cycle) {
        this.assistance = labelKey;
        this.cycle = cycle;
    }

    public void join(Runnable connect) {
        join = connect;
    }

    @Override
    protected void resize() {
        if (list == null) list = new PickerList(picker, automatic != null, signIns.size(), launcher);
        int rows = 1;
        if (local != null) rows++;
        rows += dialogs.size();
        if (assistance != null) rows++;
        if (join != null || picker.target == AccountPicker.Target.JOIN) rows++;
        if (login != null) rows++;
        box = new StandalonePickerLayout(
            width,
            height,
            list.size(),
            subtitle != null,
            status != null,
            rows,
            CONTROL_HEIGHT);
        list.resize(box.rows);
        bar.layout(box.left + box.listWidth, box.top, box.area, box.area, list.size() * ROW);
        offset = list.first() * ROW;
        hovered = -1;
    }

    @Override
    protected void layout() {
        for (int i = list.first(); i < list.size() && i * ROW < offset + box.area; i++) {
            add(new Entry(i, false));
            if (list.row(i) != null) add(new Entry(i, true));
        }
        add(new Control(box.left + box.width - 12, box.header, 12, 12, tr(COMMON + "close"), Style.NORMAL, back) {

            @Override
            public void draw(Canvas c, boolean hover) {
                if (hover) c.fill(x, y, x + width, y + height, BUTTON_HOVER);
                int color = hover ? TEXT_PRIMARY : TEXT_BUTTON_IDLE;
                for (int i = 0; i < 7; i++) {
                    c.fill(x + 2 + i, y + 2 + i, x + 3 + i, y + 3 + i, color);
                    c.fill(x + 8 - i, y + 2 + i, x + 9 - i, y + 3 + i, color);
                }
            }
        });
        actionsStart = controls.size();
        int y = box.actions;
        action(y, tr(COMMON + "manage_accounts"), manager);
        if (local != null) action(y += box.stride, tr(SERVER + "manage_local_auth"), localAvailable ? local : null);
        for (Action dialog : dialogs) action(y += box.stride, dialog.label, dialog.open);
        if (assistance != null) {
            action(y += box.stride, tr(assistance.get()), () -> {
                cycle.run();
                refresh();
            });
            assistanceButton = controls.get(controls.size() - 1);
        }
        if (join != null) pair(y += box.stride, tr("gui.done"), back, tr("selectServer.select"), join, false);
        else if (picker.target == AccountPicker.Target.JOIN) action(y += box.stride, tr("gui.cancel"), back);
        if (login != null) pair(
            y + box.stride,
            credentialLabel("login"),
            credential("login", login),
            credentialLabel("register"),
            credential("register", register),
            true);
    }

    private String credentialLabel(String key) {
        return tr(key.equals(resolving) ? "wawelauth.gui.local_auth.status.resolving" : COMMON + key);
    }

    private Runnable credential(String key, Runnable open) {
        if (!localAvailable || resolving != null || open == null) return null;
        return () -> {
            resolving = key;
            refresh();
            open.run();
        };
    }

    private void action(int y, String label, Runnable run) {
        button(box.left, y, box.width, label, run == null ? Style.DISABLED : Style.NORMAL, run);
    }

    private void pair(int y, String a, Runnable first, String b, Runnable second, boolean primaryFirst) {
        int half = (box.width - FORM_GAP) / 2;
        button(
            box.left,
            y,
            half,
            a,
            first == null ? Style.DISABLED : primaryFirst ? Style.PRIMARY : Style.NORMAL,
            first);
        button(
            box.left + half + FORM_GAP,
            y,
            box.width - half - FORM_GAP,
            b,
            second == null ? Style.DISABLED : primaryFirst ? Style.NORMAL : Style.PRIMARY,
            second);
    }

    private String label(int i) {
        if (list.signInIndex(i) >= 0) return signIns.get(list.signInIndex(i)).label;
        Row row = list.row(i);
        if (i == 0 && automatic != null) return automatic;
        return (row.isLocalTo(localName) ? "§d§o" : "") + (row.name == null ? "?" : row.name);
    }

    private void activate(int index, boolean edit) {
        if (!picker.isOpen() || index < 0) return;
        Row row = list.row(index);
        if (edit) {
            if (row != null) manage.accept(row);
        } else if (list.signInIndex(index) >= 0) signIns.get(list.signInIndex(index)).open.run();
        else choose.accept(index == 0 && launcher != null ? null : row);
    }

    private final class Entry extends Control {

        private final int index, start;
        private final boolean edit;

        Entry(int index, boolean edit) {
            super(
                box.left + (edit ? box.listWidth - EDIT : 0),
                box.top + Math.max(0, index * ROW - offset),
                edit ? EDIT : box.listWidth - (list.row(index) == null ? 0 : EDIT + 1),
                Math.min(box.area, (index + 1) * ROW - offset) - Math.max(0, index * ROW - offset),
                edit ? tr(SERVER + "manage_account") : label(index),
                Style.NORMAL,
                () -> activate(index, edit));
            this.index = index;
            this.edit = edit;
            start = box.top + index * ROW - offset;
        }

        @Override
        public void draw(Canvas canvas, boolean hover) {
            Surface c = (Surface) canvas;
            if (height < ROW) c.clip(x, y, width, height);
            try {
                if (edit) {
                    c.fill(x, start, x + width, start + ROW, hover ? BUTTON_HOVER : BUTTON_IDLE);
                    c.editIcon(x + 1, start, hover ? TEXT_PRIMARY : TEXT_SECONDARY);
                } else paint(c, hover || box.contains(mouseX, mouseY) && mouseY >= y && mouseY < y + height);
            } finally {
                if (height < ROW) c.unclip();
            }
        }

        private void paint(Surface c, boolean hover) {
            Row row = list.row(index);
            boolean selected = (index == 0 && automaticSelected) || (row != null && row.id == picker.selectedId);
            boolean focus = keyboard && focused < 0 && list.focus() == index;
            boolean active = selected || hover || focus;
            c.fill(x, start, x + width, start + ROW, selected ? 0x78000000 : active ? 0xE0000000 : 0x30000000);
            if (selected) c.fill(x + width - 3, start, x + width, start + ROW, c.accent());
            if (focus) c.fill(x, start + ROW - 1, x + width, start + ROW, c.accent());
            int color = active ? THEME_LIGHTER : TEXT_SECONDARY;
            int top = start + 4;
            if (index == 0 && launcher != null) {
                c.face(row == null ? launcher : row, x + 2, top, active);
                c.text(label, x + 14, top, width - 17, color, false);
                return;
            }
            if (row == null) {
                c.text(label, x + 4, top, width - 8, color, false);
                return;
            }
            int left = x + 2;
            if (row.uuid != null) {
                c.face(row, left, top, active);
                left += 10;
            }
            c.fill(left + 1, top, left + 9, top + 8, 0xFF2A2A2A);
            c.fill(left + 2, top + 1, left + 8, top + 7, StatusColors.getColor(row.status));
            c.text(label, left + 12, top, Math.min(153, x + width - left - 15), color, false);
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Surface c = (Surface) canvas;
        panel(c, box.left - PAD, box.header - PAD, box.left + box.width + PAD, box.header - PAD + box.panelHeight);
        clipped = null;
        heading(c, heading, box.header, box.width - 16, 12, THEME_LIGHTER, null);
        if (subtitle != null) heading(c, subtitle, box.header + 12, box.width, 10, TEXT_SECONDARY, null);
        if (status != null) heading(c, status, box.top + box.area + 6, box.width, 10, statusColor, detail);
        bar.draw(c, offset);
    }

    private void heading(Surface c, String text, int y, int width, int h, int color, String hint) {
        c.text(text, box.left, y + (h - 8) / 2, width, color, false);
        if (mouseX >= box.left && mouseX < box.left + width && mouseY >= y && mouseY < y + h) {
            if (hint != null) clipped = hint;
            else if (c.textWidth(text) > width) clipped = text;
        }
    }

    @Override
    public String tooltip(int x, int y) {
        int i = box.contains(x, y) ? (offset + y - box.top) / ROW : -1;
        if (i != hovered) {
            hovered = i;
            hoverStart = System.nanoTime();
        }
        if (clipped != null) return clipped;
        if (x >= box.left + box.width - 12 && x < box.left + box.width && y >= box.header && y < box.header + 12)
            return tr(COMMON + "close");
        if (assistanceButton != null && x >= box.left
            && x < box.left + box.width
            && y >= assistanceButton.y
            && y < assistanceButton.y + CONTROL_HEIGHT) return tr("wawelauth.gui.server_login.tooltip");
        if (i < 0 || i >= list.size()) return null;
        Row row = list.row(i);
        if (row == null) return null;
        if (x >= box.left + box.listWidth - EDIT) return tr(SERVER + "manage_account");
        if (i == 0 && launcher != null) return null;
        String provider = tr(SERVER + "tooltip.provider", row.providerLabel);
        if (x < box.left + (row.uuid == null ? 14 : 24)) return provider + "\n" + StatusColors.getLabel(row.status);
        return System.nanoTime() - hoverStart >= 1000000000L
            ? tr(SERVER + "tooltip.account", row.name == null ? "?" : row.name) + "\n" + provider
            : null;
    }

    public int offset() {
        return offset;
    }

    public int maximum() {
        return Math.max(0, list.size() - box.rows) * ROW;
    }

    public void position(int next) {
        next = Math.max(0, Math.min(next, maximum()));
        if (next == offset) return;
        offset = next;
        list.scroll(offset / ROW - list.first());
        refresh();
    }

    public void mouseInput() {
        keyboard = false;
        focused = -1;
    }

    @Override
    public boolean scroll(int rows) {
        mouseInput();
        position(offset + rows * ROW);
        return true;
    }

    @Override
    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        if (event == Scrollbar.Event.PRESS) mouseInput();
        return bar.handle(event, x, y, offset, this::position);
    }

    public Control focus() {
        if (!keyboard) return null;
        if (focused >= 0) return controls.get(actionsStart + focused);
        for (Control control : controls) {
            if (control instanceof Entry && !((Entry) control).edit && ((Entry) control).index == list.focus())
                return control;
        }
        return null;
    }

    public void key(Key key, boolean shift) {
        if (!picker.isOpen()) return;
        keyboard = true;
        switch (key) {
            case ENTER:
                if (focused < 0) activate(list.focus(), shift);
                else if (focus().press != null) focus().press.run();
                return;
            case TAB:
                int count = controls.size() - actionsStart;
                for (int i = 0; i <= count; i++) {
                    focused += shift ? -1 : 1;
                    if (focused < -1) focused = count - 1;
                    if (focused == count) focused = -1;
                    if (focused < 0 ? list.size() > 0 : focus().press != null) break;
                }
                return;
            case UP:
                list.move(-1);
                break;
            case DOWN:
                list.move(1);
                break;
            case PAGE_UP:
                list.move(-box.rows);
                break;
            case PAGE_DOWN:
                list.move(box.rows);
                break;
            case HOME:
                list.move(-list.size());
                break;
            case END:
                list.move(list.size());
                break;
        }
        focused = -1;
        position(list.first() * ROW);
    }

    @Override
    public void close() {
        back.run();
    }
}
