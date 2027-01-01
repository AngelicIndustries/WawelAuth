package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.MANAGER;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.function.BiConsumer;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderEditor;

/** The saved provider name remains authoritative until Apply succeeds. */
public final class ProviderSettingsPopup extends AccountFormPopup {

    public static final String TITLE = MANAGER + "provider_settings";
    private final ProviderEditor editor;
    private final BiConsumer<String, Boolean> result;
    private final Field name;
    private final String label;
    private final String address;
    private List<String> detail;
    private boolean deleting, dirty;

    public ProviderSettingsPopup(Host host, ProviderEditor editor, String address, BiConsumer<String, Boolean> result) {
        super(TITLE, host, () -> result.accept(editor.name(), false));
        this.editor = editor;
        this.address = address;
        this.result = result;
        label = editor.editable ? tr(MANAGER + "provider_name")
            : tr(MANAGER + "provider_line", ProviderDisplayName.displayName(editor.name()));
        name = editor.editable ? host.editor(
            MANAGER + "provider_name",
            Math.max(
                128,
                editor.name()
                    .length()),
            Kind.TEXT) : null;
        if (name != null) name.set(editor.name());
    }

    @Override
    public boolean editing() {
        return !disposed && editor.editable && !deleting;
    }

    private boolean changed() {
        return name != null && editor.dirty(name.value());
    }

    @Override
    public void tick() {
        if (editing() && dirty != changed()) update();
    }

    @Override
    protected void layout() {
        dirty = changed();
        if (editor.editable) {
            panelLayout(title, 264, 10 + CONTROL_HEIGHT, 2, true);
            placeAt(name, bodyY + 10, inner);
            action(0, 2, MANAGER + "proxy_settings", Style.NORMAL, dirty ? null : this::proxy);
            action(1, 2, MANAGER + "delete_provider", Style.DANGER, dirty ? null : this::ask);
            int footer = bottom - CONTROL_HEIGHT;
            actionAt(footer, 0, 3, MANAGER + "apply", Style.PRIMARY, dirty ? this::submit : null);
            actionAt(footer, 1, 3, COMMON + "reset", Style.NORMAL, dirty ? this::reset : null);
            actionAt(footer, 2, 3, "gui.done", Style.PRIMARY, dirty ? null : this::close);
            if (deleting) confirmation(
                tr(MANAGER + "delete_provider_title", editor.name()),
                tr(MANAGER + "delete_provider_warning"),
                240,
                this::remove);
        } else {
            detail = host.wrap(tr(MANAGER + "provider_managed_locked"), (int) (Math.min(264, width - 32) / .8f));
            panelLayout(title, 264, 11 + detail.size() * 10, 1, false);
            action(0, 2, MANAGER + "proxy_settings", Style.NORMAL, this::proxy);
            action(1, 2, "gui.done", Style.PRIMARY, this::close);
        }
    }

    @Override
    void drawBody(Canvas canvas) {
        canvas.text(label, left, bodyY - 1, inner, TEXT_SECONDARY, false);
        if (!editor.editable)
            for (int i = 0; i < detail.size(); i++) host.small(detail.get(i), left, bodyY + 12.5f + i * 10);
    }

    @Override
    public String tooltip(int x, int y) {
        if (!deleting && x >= left && x < left + inner && y >= bodyY - 1 && y < bodyY + 10) return address;
        return super.tooltip(x, y);
    }

    @Override
    public void submit() {
        if (!editing() || !changed()) return;
        try {
            String error = editor.apply(name.value());
            if (error != null) message(error, Tone.ERROR);
            else reset();
        } catch (RuntimeException error) {
            text(error.getMessage(), Tone.ERROR);
        }
    }

    private void reset() {
        if (!editing()) return;
        name.set(editor.name());
        focus(name);
        text("", Tone.PROGRESS);
    }

    private void proxy() {
        if (disposed || deleting || changed()) return;
        try {
            editor.checkCurrent();
        } catch (RuntimeException error) {
            text(error.getMessage(), Tone.ERROR);
            return;
        }
        dispose();
        result.accept(editor.name(), true);
    }

    private void ask() {
        if (!editing() || changed()) return;
        deleting = true;
        text("", Tone.PROGRESS);
    }

    private void remove() {
        if (!deleting || disposed) return;
        deleting = false;
        try {
            editor.remove();
        } catch (RuntimeException error) {
            text(error.getMessage(), Tone.ERROR);
            return;
        }
        dispose();
        result.accept(null, false);
    }

    @Override
    public void close() {
        if (deleting) {
            deleting = false;
            update();
        } else super.close();
    }

    @Override
    void detach() {}
}
