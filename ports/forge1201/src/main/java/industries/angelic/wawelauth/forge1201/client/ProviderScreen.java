package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.client.gui.ProxyEditorTarget;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

final class ProviderScreen extends AccountPopup implements AccountForm.View {
    private static final String ADD_PROVIDER = "wawelauth.gui.add_provider.";
    private final ManagerScreen owner;
    private final ClientProvider provider;
    private final ProviderDiscovery discovery;
    private final ProviderEditor editor;
    private ProviderDiscovery.Review review;
    private EditBox name, address;
    private Button submit;
    private List<FormattedCharSequence> details;
    private String status = "";
    private int color;

    ProviderScreen(ManagerScreen owner, ClientProvider provider) {
        super(owner, get(provider == null ? ADD_PROVIDER + "title" : MANAGER + "provider_settings"));
        this.owner = owner;
        this.provider = provider;
        var forms = new ProviderForms(ClientAccounts.store().registry, () -> ClientAccounts.store().registry);
        editor = provider == null ? null : forms.edit(provider);
        discovery = new ProviderDiscovery(forms, Minecraft.getInstance(), this, result -> {
            review = result;
            rebuildWidgets();
        });
    }

    private EditBox input(int y, String hint, String value, int limit) {
        var field = new EditBox(font, left + 4, y + 5, inner - 8, 12, Component.translatable(hint));
        field.setBordered(false);
        field.setMaxLength(limit);
        field.setHint(field.getMessage());
        field.setValue(value);
        return addRenderableWidget(field);
    }

    @Override protected void init() {
        frame(116);
        int half = (inner - FORM_GAP) / 2;
        if (review != null) {
            String fingerprint = review.fingerprint == null ? get(ADD_PROVIDER + "no_public_key") : review.fingerprint;
            details = font.split(Component.literal(get(ADD_PROVIDER + "confirm_title", review.name)
                + "\n\n" + review.root + "\n\n" + fingerprint), inner);
            frame(Math.min(height - FORM_PADDING * 2, 62 + details.size() * font.lineHeight));
            button(left, bottom - CONTROL_HEIGHT, half, get(ADD_PROVIDER + "reject"), false, this::onClose);
            submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get(ADD_PROVIDER + "trust"),
                true, this::trust);
            submit.active = details.size() * font.lineHeight <= bottom - top - 62;
            if (!submit.active) message("wawelauth.gui.add_provider.too_long", Tone.ERROR);
            return;
        }
        if (editor == null || editor.editable) {
            String draft = name != null ? name.getValue() : editor == null ? "" : editor.name();
            name = input(top + 18, ADD_PROVIDER + "hint.display_name", draft, 128);
            setInitialFocus(name);
        }
        if (editor == null) {
            address = input(top + 42, ADD_PROVIDER + "hint.url", address == null ? "" : address.getValue(), 2048);
            button(left, bottom - CONTROL_HEIGHT, half, get(COMMON + "cancel"), false, this::onClose);
            submit = button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get(ADD_PROVIDER + "discover"),
                true, () -> discovery.submit(name.getValue(), address.getValue()));
            pending();
        } else if (editor.editable) {
            var delete = button(left, bottom - 42, half, "§c" + get(MANAGER + "delete_provider"), false, this::delete);
            var proxy = button(left + half + FORM_GAP, bottom - 42, half, get(MANAGER + "proxy_settings"), false, this::proxy);
            int third = (inner - 2 * FORM_GAP) / 3;
            submit = button(left, bottom - CONTROL_HEIGHT, third, get(MANAGER + "apply"), false, this::apply);
            var reset = button(left + third + FORM_GAP, bottom - CONTROL_HEIGHT, third, get(COMMON + "reset"), false,
                () -> name.setValue(editor.name()));
            var done = button(left + inner - third, bottom - CONTROL_HEIGHT, third, get("gui.done"), true, this::onClose);
            java.util.function.Consumer<String> changed = draft -> {
                submit.active = reset.active = editor.dirty(draft);
                proxy.active = done.active = delete.active = !submit.active;
            };
            name.setResponder(changed);
            changed.accept(name.getValue());
        } else {
            button(left, bottom - CONTROL_HEIGHT, half, get(MANAGER + "proxy_settings"), false, this::proxy);
            button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get("gui.done"), true, this::onClose);
        }
    }

    private void proxy() {
        var registry = ClientAccounts.store().registry;
        var current = registry.getProvider(provider.getName());
        if (current == null) message(MANAGER + "provider_gone", Tone.ERROR);
        else minecraft.setScreen(new ProxyScreen(this, ProxyEditorTarget.provider(registry, current)));
    }

    private void pending() {
        submit.active = discovery.ready();
        name.setEditable(submit.active);
        address.setEditable(submit.active);
    }

    private void trust() {
        if (!submit.active) return;
        submit.active = false;
        try {
            review.trust();
            owner.reopen(review.name, -1);
        } catch (RuntimeException e) {
            message(MANAGER + "change_failed", Tone.ERROR);
        }
    }

    private void apply() {
        try {
            String error = editor.apply(name.getValue());
            if (error != null) message(error, Tone.ERROR);
            else owner.reopen(editor.name(), -1);
        } catch (RuntimeException e) {
            message(MANAGER + "change_failed", Tone.ERROR);
        }
    }

    private void delete() {
        minecraft.setScreen(new ManagerConfirm(this, get(MANAGER + "delete_provider_title", editor.name()),
            get(MANAGER + "delete_provider_warning"), get(COMMON + "delete"), () -> {
                editor.remove();
                return CompletableFuture.completedFuture(null);
            }, () -> owner.reopen(null, -1)));
    }

    @Override public void removed() {
        discovery.close();
        if (review != null) review.reject();
    }

    @Override public void message(String key, Tone tone) { text(get(key), tone); }
    @Override public void deviceCode(String code) {}

    @Override public void text(String text, Tone tone) {
        status = text;
        color = tone == Tone.ERROR ? DANGER : TEXT_SECONDARY;
        if (address != null && review == null) pending();
    }

    @Override protected void content(GuiGraphics g) {
        if (review != null) {
            int y = top + 18;
            for (var line : details) {
                if (y + font.lineHeight > bottom - 44) break;
                g.drawString(font, line, left, y, TEXT_PRIMARY);
                y += font.lineHeight;
            }
        } else if (editor != null && !editor.editable) {
            g.drawString(font, font.plainSubstrByWidth(editor.name(), inner), left, top + 18, TEXT_PRIMARY);
            String root = provider.getApiRoot() == null ? provider.getAuthServerUrl() : provider.getApiRoot();
            if (root != null) g.drawString(font, font.plainSubstrByWidth(root, inner), left, top + 32, TEXT_SECONDARY);
            g.drawWordWrap(font, Component.translatable(MANAGER + "provider_managed_locked"),
                left, top + 52, inner, TEXT_SECONDARY);
        } else {
            field(g, name);
            if (address != null) field(g, address);
            else if (provider.getApiRoot() != null && status.isEmpty()) {
                String root = provider.getApiRoot();
                g.drawString(font, font.plainSubstrByWidth(root, inner), left, top + 48, TEXT_SECONDARY);
            }
        }
        if (!status.isEmpty()) {
            int y = bottom - (editor == null ? 42 : 66);
            for (var line : font.split(Component.literal(status), inner).stream().limit(2).toList()) {
                g.drawString(font, line, left, y, color);
                y += font.lineHeight;
            }
        }
    }
}
