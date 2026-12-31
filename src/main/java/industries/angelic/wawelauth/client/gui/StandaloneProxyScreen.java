package industries.angelic.wawelauth.client.gui;

import java.util.concurrent.CompletableFuture;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry.ProbeOutcome;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;

/** One proxy editor for the account manager and the server picker. */
@SideOnly(Side.CLIENT)
final class StandaloneProxyScreen extends GuiScreen {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    private static final String KEY = ProxyEditorTarget.MANAGER;
    private static final int ENABLE = 0, TYPE = 1, TEST = 2, APPLY = 3, RESET = 4, DONE = 5;
    private static final int GAP = PopupFrame.FORM_GAP;
    private static final int ROW = PopupFrame.CONTROL_HEIGHT;
    private static final int PAD = PopupFrame.FORM_PADDING;

    private final ProxyEditorTarget target;
    private final Runnable onClose;
    private final String unavailable;
    private ProxyEditor saved;
    private boolean enabled;
    private ProviderProxyType type;
    private StandaloneField host, port, username;
    private VanillaSecretField password;
    private StandaloneField[] fields;
    private GuiButton enable, protocol, test, apply, reset, done;
    private int left, top, contentWidth, statuses, footer;
    private ProxyEditorTarget.Result result;
    private CompletableFuture<ProxyEditorTarget.Result> pending;
    private boolean obsolete;
    private String tooltip;

    static GuiScreen server(ServerData server, Runnable onClose) {
        if (!(server instanceof IServerDataExt))
            return new StandaloneProxyScreen(null, "wawelauth.gui.common.no_server_selected", onClose);
        return new StandaloneProxyScreen(ProxyEditorTarget.server(server), null, onClose);
    }

    static GuiScreen provider(String name, Runnable onClose) {
        WawelClient client = WawelClient.instance();
        if (client == null || name == null)
            return new StandaloneProxyScreen(null, KEY + "provider_not_available", onClose);
        ClientProvider subject = client.getProviderRegistry()
            .getProvider(name);
        if (subject == null) return new StandaloneProxyScreen(null, KEY + "provider_gone", onClose);
        ProxyEditorTarget target = ProxyEditorTarget.provider(client.getProviderRegistry(), subject);
        return new StandaloneProxyScreen(target, null, onClose);
    }

    private StandaloneProxyScreen(ProxyEditorTarget target, String unavailable, Runnable onClose) {
        this.target = target;
        this.unavailable = unavailable;
        this.onClose = onClose;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        contentWidth = Math.min(target == null ? 210 : 282, width - 2 * PAD);
        left = (width - contentWidth) / 2;
        if (target == null) {
            top = (height - 14 - GAP - ROW) / 2;
            footer = top + 14 + GAP;
            button(DONE, left, footer, contentWidth, "wawelauth.gui.common.close", ButtonStyle.NORMAL);
            return;
        }

        Keyboard.enableRepeatEvents(true);
        int header = 14 + target.subjectLines.length * 10 + GAP;
        // Provider proxies keep a warning row for HTTP credentials, even when it's empty.
        int body = 4 * ROW + 3 * GAP + (target.provider ? 16 : GAP);
        int statusHeight = 12 + 3 + 12;
        top = (height - header - body - statusHeight - GAP - ROW) / 2;
        int y = top + header;
        int half = (contentWidth - GAP) / 2;
        enable = button(ENABLE, left, y, half, KEY + "proxy_enabled", ButtonStyle.NORMAL);
        protocol = button(
            TYPE,
            left + half + GAP,
            y,
            contentWidth - half - GAP,
            KEY + "proxy_type_http",
            ButtonStyle.NORMAL);
        if (fields == null) {
            host = new StandaloneField(fontRendererObj, GuiText.tr(KEY + "proxy_address"));
            port = new StandaloneField(fontRendererObj, GuiText.tr(KEY + "proxy_port"));
            username = new StandaloneField(fontRendererObj, GuiText.tr(KEY + "proxy_username"));
            password = new VanillaSecretField(fontRendererObj, GuiText.tr(KEY + "proxy_password"));
            host.setMaxStringLength(255);
            port.setMaxStringLength(5);
            username.setMaxStringLength(128);
            fields = new StandaloneField[] { host, port, username, password };
        }
        int portWidth = 64;
        host.place(left, y + ROW + GAP, contentWidth - GAP - portWidth);
        port.place(left + contentWidth - portWidth, y + ROW + GAP, portWidth);
        username.place(left, y + 2 * (ROW + GAP), contentWidth);
        password.place(left, y + 3 * (ROW + GAP), contentWidth);
        if (saved == null) {
            saved = target.initial;
            restore();
            host.setFocused(true);
        }
        statuses = y + body;
        footer = statuses + statusHeight + GAP;
        int step = (contentWidth + GAP) / 4;
        test = button(TEST, left, footer, step - GAP, KEY + "proxy_test", ButtonStyle.NORMAL);
        apply = button(APPLY, left + step, footer, step - GAP, KEY + "apply", ButtonStyle.PRIMARY);
        reset = button(RESET, left + 2 * step, footer, step - GAP, "wawelauth.gui.common.reset", ButtonStyle.NORMAL);
        done = button(DONE, left + 3 * step, footer, contentWidth - 3 * step, "gui.done", ButtonStyle.PRIMARY);
        updateButtons();
    }

    private PopupFrame.Button button(int id, int x, int y, int size, String key, ButtonStyle style) {
        PopupFrame.Button button = new PopupFrame.Button(id, x, y, size, GuiText.tr(key), style);
        buttonList.add(button);
        return button;
    }

    private boolean showAuthWarning() {
        return target.provider && !ProviderProxySupport.isModernHttpProxyAuthAvailable();
    }

    private void updateButtons() {
        boolean dirty = draft().differsFrom(saved);
        enable.displayString = GuiText.tr(KEY + (enabled ? "proxy_enabled" : "proxy_disabled"));
        protocol.displayString = GuiText
            .tr(KEY + (type == ProviderProxyType.HTTP ? "proxy_type_http" : "proxy_type_socks"));
        test.displayString = GuiText.tr(pending == null ? KEY + "proxy_test" : "wawelauth.gui.common.working");
        test.enabled = pending == null;
        reset.enabled = apply.enabled = dirty && pending == null;
        done.enabled = !dirty;
    }

    private ProxyEditor draft() {
        return new ProxyEditor(enabled, type, host.getText(), port.getText(), username.getText(), password.value());
    }

    private void invalidateResult() {
        obsolete = pending != null;
        result = new ProxyEditorTarget.Result();
        result.secondaryText = target.secondaryIdle;
    }

    private void restore() {
        enabled = saved.enabled;
        type = saved.type;
        host.setText(saved.host);
        port.setText(saved.port);
        username.setText(saved.username);
        password.clear();
        password.setText(saved.password);
        invalidateResult();
    }

    @Override
    public void updateScreen() {
        if (target == null) return;
        for (StandaloneField field : fields) field.updateCursorCounter();
        if (pending == null || !pending.isDone()) return;
        try {
            if (!obsolete) result = pending.join();
        } catch (RuntimeException e) {
            error(e);
        }
        pending = null;
        updateButtons();
    }

    private void error(Throwable e) {
        result = new ProxyEditorTarget.Result();
        result.proxyOutcome = ProbeOutcome.ERROR;
        result.proxyText = ProxyEditorTarget.message(e);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        if (button.id == DONE) {
            onClose.run();
            return;
        }
        try {
            switch (button.id) {
                case ENABLE -> {
                    enabled = !enabled;
                    invalidateResult();
                }
                case TYPE -> {
                    type = type == ProviderProxyType.HTTP ? ProviderProxyType.SOCKS : ProviderProxyType.HTTP;
                    invalidateResult();
                }
                case RESET -> restore();
                case APPLY -> {
                    ProviderProxySettings settings = target.settings(draft(), false);
                    target.save(settings);
                    saved = ProxyEditor.from(settings);
                    restore();
                }
                case TEST -> {
                    ProviderProxySettings settings = target.settings(draft(), true);
                    invalidateResult();
                    result.proxyText = GuiText.tr(KEY + "proxy_testing_proxy");
                    result.secondaryText = target.testing;
                    pending = CompletableFuture.supplyAsync(() -> target.probe(settings));
                }
            }
        } catch (RuntimeException e) {
            error(e);
        }
        updateButtons();
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (fields != null) for (StandaloneField field : fields) field.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            onClose.run();
            return;
        }
        if (fields == null) return;
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            actionPerformed(apply.enabled ? apply : done);
            return;
        }
        for (int i = 0; i < fields.length; i++) {
            StandaloneField field = fields[i];
            if (!field.isFocused()) continue;
            if (key == Keyboard.KEY_TAB) {
                field.setFocused(false);
                fields[Math.floorMod(i + (isShiftKeyDown() ? -1 : 1), fields.length)].setFocused(true);
            } else {
                ProxyEditor before = draft();
                field.textboxKeyTyped(character, key);
                if (draft().differsFrom(before)) invalidateResult();
                updateButtons();
            }
            return;
        }
        if (key == Keyboard.KEY_TAB) host.setFocused(true);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(left - PAD, top - PAD, contentWidth + 2 * PAD, footer + ROW - top + 2 * PAD);
        tooltip = null;
        if (target == null) {
            line(GuiText.tr(unavailable), top + 3, PopupFrame.THEME_LIGHTER, mouseX, mouseY);
        } else {
            line(GuiText.tr(KEY + "proxy_settings"), top + 3, PopupFrame.THEME_LIGHTER, mouseX, mouseY);
            float y = top + 15.5f;
            for (String subject : target.subjectLines) {
                line(subject, y, 0.8f, PopupFrame.TEXT_SECONDARY, mouseX, mouseY);
                y += 10;
            }
            for (StandaloneField field : fields) field.draw(mouseX, mouseY);
            if (showAuthWarning() && type == ProviderProxyType.HTTP
                && (!username.getText()
                    .isEmpty()
                    || !password.value()
                        .isEmpty())) {
                line(
                    GuiText.tr(KEY + "proxy_java8_basic_auth_unsupported"),
                    statuses - 12,
                    PopupFrame.DANGER,
                    mouseX,
                    mouseY);
            }
            line(
                GuiText.tr(KEY + "proxy_status_proxy", result.proxyText),
                statuses + 2,
                color(result.proxyOutcome),
                mouseX,
                mouseY);
            line(
                GuiText.tr(target.secondaryStatusKey, result.secondaryText),
                statuses + 17,
                color(result.secondaryOutcome),
                mouseX,
                mouseY);
        }
        super.drawScreen(mouseX, mouseY, ticks);
        if (tooltip != null) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(tooltip, width / 2 - 16),
                mouseX,
                mouseY,
                fontRendererObj);
        }
    }

    private void line(String text, int y, int color, int mouseX, int mouseY) {
        line(text, y, 1f, color, mouseX, mouseY);
    }

    private void line(String text, float y, float scale, int color, int mouseX, int mouseY) {
        String visible = GuiText.ellipsizeToPixelWidth(text, (int) (contentWidth / scale));
        PopupFrame.text(visible, left, y, scale, color);
        if (!visible.equals(text) && mouseX >= left && mouseX < left + contentWidth && mouseY >= y && mouseY < y + 10)
            tooltip = text;
    }

    private static int color(ProbeOutcome outcome) {
        return switch (outcome) {
            case ERROR -> PopupFrame.DANGER;
            case SUCCESS -> 0xFF55FF55;
            default -> PopupFrame.TEXT_SECONDARY;
        };
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        if (password != null) password.clear();
        pending = null;
    }
}
