package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** Shared account manager painting. Hosts provide native drawing primitives and player rendering. */
public abstract class ManagerView extends PopupPalette implements PreviewButton.Surface {

    protected abstract void gradient(int x, int y, int right, int bottom, int start, int end);

    protected abstract int measure(String value);

    protected abstract String truncate(String value, int width);

    protected abstract void text(String value, int x, int y, float scale, int color);

    protected abstract void action(AccountActionIcon icon, int x, int y, int color);

    protected abstract AccountStatus status(ClientAccount account);

    protected abstract void face(ClientAccount account, int x, int y, int size);

    /** Returns whether the selected account is still fetching textures. */
    protected abstract boolean preview(int x, int y, int width, int height, int mouseX, int mouseY);

    private String tooltip, message;
    private long messageUntil, copiedUntil;
    private int copiedId = -1;

    public final void clearCopyHint() {
        copiedId = -1;
    }

    public final void copied(int id) {
        copiedId = id;
        copiedUntil = System.nanoTime() + 1_600_000_000L;
    }

    public final void message(String value) {
        message = value;
        messageUntil = System.nanoTime() + 6_000_000_000L;
    }

    public final String tooltip() {
        return tooltip;
    }

    private String copyHint(int id) {
        return tr(COMMON + (id == copiedId && System.nanoTime() < copiedUntil ? "copied" : "click_to_copy"));
    }

    private String fit(String value, int width) {
        if (measure(value) <= width) return value;
        int room = width - measure("...");
        if (room <= 0) return truncate("...", width);
        String prefix = truncate(value, room);
        if (prefix.endsWith("\u00a7")) prefix = prefix.substring(0, prefix.length() - 1);
        return prefix + "...";
    }

    private void sidebar(int x, int y, int rows, String key) {
        text(fit(tr(MANAGER + key), SIDE), x, y - 11, 1, THEME_LIGHTER);
        gradient(x, y, x + SIDE, y + rows * ROW, STRIP_TOP, STRIP_BOTTOM);
    }

    public final void draw(ManagerPanel panel, int width, int height, boolean panorama, int mx, int my,
        String version) {
        tooltip = null;
        if (panorama) {
            gradient(0, 0, width, height, 0x80FFFFFF, 0x00FFFFFF);
            gradient(0, 0, width, height, 0x00000000, 0x80000000);
        }
        gradient(0, 0, width, height, STRIP_TOP, STRIP_BOTTOM);
        sidebar(panel.left, panel.providersY, PROVIDER_ROWS, "providers");
        sidebar(panel.left, panel.accountsY, ACCOUNT_ROWS, "accounts");
        panel.providersBar.draw(this, panel.providerOffset);
        panel.accountsBar.draw(this, panel.accountOffset);
        int left = panel.detailsX, span = panel.right - left;
        fill(left, panel.providersY, panel.right, panel.previewBottom, 0x50000000);
        ClientAccount row = panel.account();
        if (row != null && preview(left, panel.providersY, span, PREVIEW_HEIGHT, mx, my)) panel.drawSpinner(this);
        icon("textures/gui/logo_2_outline.png", panel.logoX(), panel.logoY(), 24, 24, TEXT_PRIMARY);
        if (panel.overLogo(mx, my)) tooltip = version;
        text(
            fit(row == null ? tr(COMMON + "no_account_selected") : panel.name(), span),
            left,
            panel.previewBottom + 8,
            1,
            TEXT_PRIMARY);
        if (row == null) return;
        if (row.getProfileUuid() == null)
            text(tr(MANAGER + "no_profile_bound"), left, panel.accountsY + 1, .8f, TEXT_SECONDARY);
        if (!panel.offline()) {
            AccountStatus state = status(row);
            text(
                tr(MANAGER + "status_line", StatusColors.getLabel(state)),
                left,
                panel.accountsY + 11,
                .8f,
                StatusColors.getColor(state));
        }
        if (message != null && System.nanoTime() < messageUntil) {
            int y = panel.bottom - 30;
            text(fit(message, span), left, y, 1, THEME_LIGHTER);
            if (mx >= left && mx < panel.right && my >= y && my < y + 10) tooltip = message;
        }
    }

    public final void control(ManagerPanel panel, Control item, boolean hover) {
        int id = item.id, x = item.x, y = item.y, w = item.width, h = item.height;
        boolean over = item.enabled && hover;
        String title = item.title;
        if (over) tooltip = id == SET_SKIN || id == SET_CAPE ? title + "\n\u00a77" + tr("wawelauth.gui.drop.image_hint")
            : title;
        if (id == UUID) {
            String uuid = measure(title) * .8f <= w ? title : title.substring(0, 8) + "..." + title.substring(24);
            text(uuid, x, y + 1, .8f, over ? THEME_LIGHTER : TEXT_SECONDARY);
            if (over) tooltip = copyHint(id);
        } else if (id >= ACCOUNT || id >= PROVIDER && id < SETTINGS) {
            row(panel, item, over);
        } else if (id >= SETTINGS) {
            if (over) fill(x, y, x + w, y + h, BUTTON_HOVER);
            icon(
                "textures/gui/gears-sodium.png",
                x + 2,
                y + 2,
                10,
                10,
                !item.enabled ? 0xFF777777 : over ? TEXT_PRIMARY : TEXT_BUTTON_IDLE);
        } else if (id == TOGGLE_CAPE) {
            PreviewButton.draw(this, item.image, x, y, over);
        } else {
            fill(x, y, x + w, y + h, id == DONE ? over ? SELECTED_HOVER : SELECTED : over ? BUTTON_HOVER : BUTTON_IDLE);
            int color = over ? TEXT_PRIMARY : id == DONE ? 0xFFE4F7F2 : TEXT_BUTTON_IDLE;
            if (item.icon != null) {
                action(item.icon, x + 2, y + 2, id == REMOVE ? (over ? DANGER : 0xFFD84444) : color);
                if (over && id == FINGERPRINT) tooltip = title + "\n"
                    + panel.provider()
                        .getPublicKeyFingerprint()
                    + "\n\u00a77"
                    + copyHint(id);
            } else if (id == MENU) {
                icon(item.image, x + 2, y + 2, w - 4, h - 4, color);
            } else if (item.image != null) {
                icon(item.image, x + 8, y + 4, 8, 16, over ? TEXT_PRIMARY : 0xFFB8B8B8);
                if (id >= RESET_SKIN) icon(item.image, x + 8, y + 4, 8, 16, over ? 0xAAFF5555 : 0x99D84444);
            } else {
                float scale = id == LOCAL ? .8f : 1;
                String label = fit(title, (int) ((w - 8) / scale));
                text(
                    label,
                    x + (int) ((w - measure(label) * scale) / 2),
                    y + (int) ((h - 8 * scale) / 2),
                    scale,
                    color);
                if (over && label.equals(title)) tooltip = null;
            }
        }
    }

    private void row(ManagerPanel panel, Control item, boolean over) {
        int id = item.id, x = item.x, y = item.y, w = item.width, h = item.height;
        boolean account = id >= ACCOUNT;
        boolean selected = account ? panel.accountAt(id) == panel.account() : panel.providerAt(id) == panel.provider();
        fill(x, y, x + w, y + h, selected ? 0x78000000 : over ? 0xE0000000 : 0x30000000);
        if (selected) fill(x + w - 3, y, x + w, y + h, ACCENT);
        int color = selected || over ? THEME_LIGHTER : TEXT_SECONDARY;
        if (account) {
            ClientAccount row = panel.accountAt(id);
            AccountStatus state = status(row);
            face(row, x + 2, y + 3, 8);
            fill(x + 13, y + 3, x + 21, y + 11, 0xB0000000);
            fill(x + 14, y + 4, x + 20, y + 10, StatusColors.getColor(state));
            text(fit(item.title, w - 27), x + 24, y + 3, 1, color);
            if (over) tooltip = item.title + "\n" + StatusColors.getLabel(state);
            return;
        }
        boolean builtin = BuiltinProviders.isBuiltinProvider(
            panel.providerAt(id)
                .getName());
        String label = fit(item.title, Math.min(84, w - (builtin ? 15 : 5)));
        int start = x + (w - measure(label) - (builtin ? 13 : 0)) / 2;
        text(label, start, y + 3, 1, color);
        if (builtin) {
            int mark = start + measure(label) + 5;
            fill(mark, y + 6, mark + 1, y + 8, color);
            fill(mark + 1, y + 7, mark + 2, y + 9, color);
            fill(mark + 2, y + 6, mark + 3, y + 8, color);
            fill(mark + 3, y + 5, mark + 4, y + 7, color);
        }
    }

    public final void menu(ManagerMenu menu, int mx, int my) {
        int x = menu.x, y = menu.y, w = menu.width, h = menu.height;
        int selected = menu.selected(mx, my);
        fill(x, y, x + w, y + h, BORDER);
        fill(x + 1, y + 1, x + w - 1, y + h - 1, SURFACE);
        int pad = ManagerMenu.PAD, size = ManagerMenu.ICON;
        int divider = menu.top(ManagerMenu.SAVE_START) - (ManagerMenu.DIVIDER + 1) / 2;
        fill(x + pad + 2, divider, x + w - pad - 2, divider + 1, 0x40FFFFFF);
        for (int i = 0; i < menu.entries.length; i++) {
            ManagerMenu.Entry entry = menu.entries[i];
            int top = menu.top(i);
            boolean enabled = entry.action != null;
            if (enabled && i == selected) fill(x + pad, top, x + w - pad, top + ManagerMenu.ROW, ManagerMenu.HOVER);
            int ix = x + pad + 4, iy = top + (ManagerMenu.ROW - size) / 2;
            icon(entry.icon, ix, iy, size, size, TEXT_BUTTON_IDLE);
            if (!enabled) fill(ix, iy, ix + size, iy + size, 0x99000000);
            text(
                fit(entry.label, w - ManagerMenu.LABEL - 2 * pad),
                x + pad + ManagerMenu.LABEL,
                top + (ManagerMenu.ROW - 8) / 2,
                1,
                enabled ? TEXT_PRIMARY : TEXT_SECONDARY);
        }
    }
}
