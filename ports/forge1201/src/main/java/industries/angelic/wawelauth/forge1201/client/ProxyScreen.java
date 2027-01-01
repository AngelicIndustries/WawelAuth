package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.gui.ProxyEditor;
import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.client.gui.ProxyForm;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

final class ProxyScreen extends AccountPopup {
    private static final ResourceLocation EYE = new ResourceLocation("wawelauth", "textures/gui/password_eye.png");
    private boolean revealed;
    private final ProxyEditorTarget target;
    private final ProxyForm form;
    private boolean enabled;
    private ProviderProxyType type;
    private EditBox host, port, username, password;
    private Button enable, protocol, test, apply, reset, done;

    ProxyScreen(Screen parent, ProxyEditorTarget target) {
        super(parent, get(MANAGER + "proxy_settings"));
        this.target = target;
        form = new ProxyForm(target);
    }

    private EditBox input(int x, int y, int width, String key, int limit) {
        String hint = MANAGER + "proxy_" + key;
        EditBox box = key.equals("password") ? secret(x + 4, y + 5, width - 8, hint)
            : new EditBox(font, x + 4, y + 5, width - 8, 12, Component.translatable(hint));
        box.setBordered(false);
        box.setHint(box.getMessage());
        box.setMaxLength(limit);
        return addRenderableWidget(box);
    }

    @Override protected void init() {
        ProxyEditor current = host == null ? form.saved() : draft();
        frame(form.height());
        inner = Math.min(282, width - 2 * FORM_PADDING);
        left = (width - inner) / 2;
        int y = top + form.header(), half = (inner - FORM_GAP) / 2;
        enable = button(left, y, half, "", false, () -> { enabled = !enabled; changed(); });
        protocol = button(left + half + FORM_GAP, y, inner - half - FORM_GAP, "", false, () -> {
            type = type == ProviderProxyType.HTTP ? ProviderProxyType.SOCKS : ProviderProxyType.HTTP;
            changed();
        });
        y += CONTROL_HEIGHT + FORM_GAP;
        host = input(left, y, inner - FORM_GAP - 64, "address", 255);
        port = input(left + inner - 64, y, 64, "port", 5);
        username = input(left, y + CONTROL_HEIGHT + FORM_GAP, inner, "username", 128);
        int passwordY = y + 2 * (CONTROL_HEIGHT + FORM_GAP);
        password = input(left, passwordY, inner - CONTROL_HEIGHT, "password", 256);
        revealed = false;
        addRenderableWidget(Button.builder(Component.translatable(MANAGER + "proxy_toggle_password"), b -> {
            reveal(password, revealed = !revealed);
            setFocused(password);
        }).bounds(left + inner - CONTROL_HEIGHT, passwordY, CONTROL_HEIGHT, CONTROL_HEIGHT).build(builder -> new Button(builder) {
            @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                g.blit(EYE, getX() + 3, getY() + 3, 12, 12, revealed ? 0 : 24, 0, 24, 24, 48, 24);
            }
        }));
        setInitialFocus(host);
        int step = (inner + FORM_GAP) / 4, footer = bottom - CONTROL_HEIGHT;
        test = button(left, footer, step - FORM_GAP, "", false, () -> { form.test(draft()); update(); });
        apply = button(left + step, footer, step - FORM_GAP, get(MANAGER + "apply"), true, () -> {
            if (form.apply(draft())) restore(form.saved());
            update();
        });
        reset = button(left + 2 * step, footer, step - FORM_GAP, get(COMMON + "reset"), false,
            () -> restore(form.saved()));
        done = button(left + 3 * step, footer, inner - 3 * step, get("gui.done"), true, this::onClose);
        restore(current);
        for (var field : new EditBox[]{host, port, username, password}) field.setResponder(value -> changed());
    }

    private ProxyEditor draft() {
        return new ProxyEditor(enabled, type, host.getValue(), port.getValue(), username.getValue(), password.getValue());
    }

    private void restore(ProxyEditor values) {
        enabled = values.enabled;
        type = values.type;
        host.setValue(values.host);
        port.setValue(values.port);
        username.setValue(values.username);
        password.setValue(values.password);
        update();
    }

    private void changed() {
        form.changed();
        update();
    }

    private void update() {
        enable.setMessage(Component.translatable(MANAGER + (enabled ? "proxy_enabled" : "proxy_disabled")));
        protocol.setMessage(Component.translatable(MANAGER + (type == ProviderProxyType.HTTP ? "proxy_type_http" : "proxy_type_socks")));
        test.setMessage(Component.translatable(form.busy() ? COMMON + "working" : MANAGER + "proxy_test"));
        test.active = !form.busy();
        done.active = !form.dirty(draft());
        apply.active = reset.active = !done.active && test.active;
    }

    @Override public void tick() {
        if (form.tick()) update();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            if (apply.active) apply.onPress();
            else if (done.active) onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override protected void content(GuiGraphics g) {
        int y = top + 16;
        for (String line : target.subjectLines) {
            small(g, line, left, y, inner, TEXT_SECONDARY);
            y += 10;
        }
        field(g, host);
        field(g, port);
        field(g, username);
        field(g, password, inner);
        int statuses = top + form.header() + form.body();
        status(g, false, statuses + 2);
        status(g, true, statuses + 17);
    }

    private void status(GuiGraphics g, boolean secondary, int y) {
        String value = form.status(secondary);
        small(g, value, left, y, inner, form.color(secondary));
        if (font.width(value) * .8f > inner && mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + 10)
            setTooltipForNextRenderPass(Component.literal(value));
    }
}
