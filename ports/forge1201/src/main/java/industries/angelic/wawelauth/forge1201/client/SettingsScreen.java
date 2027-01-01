package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.IOException;

import industries.angelic.wawelauth.wawelclient.ClientSettings;
import industries.angelic.wawelauth.wawelclient.ClientSettings.Rule;
import industries.angelic.wawelauth.wawelcore.config.LocalConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModList;

final class SettingsScreen extends AccountPopup {
    private static final String CONFIG = "wawelauth.configgui.";
    private static final int STEP = CONTROL_HEIGHT + FORM_GAP;
    private final ClientSettings settings;
    private final LocalConfig draft;
    private boolean failed;

    static Runnable openFrom(Screen parent) {
        var factory = ModList.get().getModContainerById("wawelauth")
            .flatMap(mod -> ConfigScreenHandler.getScreenFactoryFor(mod.getModInfo()));
        return factory.<Runnable>map(open -> () -> {
            var mc = Minecraft.getInstance();
            mc.setScreen(open.apply(mc, parent));
        }).orElse(null);
    }

    SettingsScreen(Screen parent, ClientSettings settings) {
        super(parent, get(CONFIG + "title"));
        this.settings = settings;
        draft = settings.edit();
    }

    @Override protected void init() {
        frame(212);
        toggle(top + 16, "debug", draft.isDebugMode(), () -> draft.setDebugMode(!draft.isDebugMode()));
        toggle(top + 16 + STEP, "shared", draft.isUseOsConfigDir(),
            () -> draft.setUseOsConfigDir(!draft.isUseOsConfigDir()));
        int y = top + 98;
        for (Rule rule : Rule.values()) {
            boolean invalid = rule.invalidLine(draft) != 0;
            var edit = button(left, y, inner, (invalid ? "§c! §r" : "") + label(rule), false,
                () -> minecraft.setScreen(new Rules(this, rule)));
            if (invalid) edit.setTooltip(Tooltip.create(Component.translatable(CONFIG + "blocked")));
            y += STEP;
        }
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, get(COMMON + "cancel"), false, this::onClose);
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half, get(MANAGER + "proxy_save"), true, this::save);
    }

    private static String label(Rule rule) {
        return get("wawelauth.config.client." + rule.key);
    }

    private void toggle(int y, String key, boolean enabled, Runnable change) {
        button(left + inner - 52, y, 52, get(enabled ? "options.on" : "options.off"), enabled, () -> {
            change.run();
            failed = false;
            rebuildWidgets();
        }).setTooltip(Tooltip.create(Component.translatable(CONFIG + "local." + key + ".tooltip")));
    }

    private void save() {
        try {
            settings.save(draft);
            onClose();
        } catch (IOException failure) {
            failed = true;
        }
    }

    @Override protected void content(GuiGraphics g) {
        g.drawString(font, get(CONFIG + "local.debug"), left, top + 21, TEXT_PRIMARY);
        g.drawString(font, get(CONFIG + "local.shared"), left, top + 21 + STEP, TEXT_PRIMARY);
        boolean restart = settings.needsRestart(draft);
        feedback(g, get(CONFIG + (failed ? "failed" : restart ? "restart" : "folder")), top + 63,
            failed ? DANGER : restart ? WARNING : TEXT_SECONDARY);
        g.drawString(font, get("wawelauth.config.client"), left, top + 84, THEME_LIGHTER);
    }

    private static final class Rules extends AccountPopup {
        private final Rule rule;
        private final LocalConfig draft;
        private MultiLineEditBox lines;
        private int invalid;

        Rules(SettingsScreen parent, Rule rule) {
            super(parent, label(rule));
            this.rule = rule;
            draft = parent.draft;
            invalid = rule.invalidLine(draft);
        }

        @Override protected void init() {
            frame(180);
            String value = lines == null ? rule.text(draft) : lines.getValue();
            lines = addRenderableWidget(new MultiLineEditBox(font, left, top + 42, inner, 92,
                Component.translatable(CONFIG + "empty"), title) {
                @Override protected void renderBackground(GuiGraphics g) {
                    g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), FIELD);
                    g.fill(getX(), getY() + getHeight() - 1, getX() + getWidth(), getY() + getHeight(),
                        isFocused() ? 0xFF94E4D3 : FIELD_EDGE);
                }
            });
            lines.setValue(value);
            lines.setValueListener(ignored -> invalid = 0);
            setInitialFocus(lines);
            int third = (inner - 2 * FORM_GAP) / 3;
            int y = bottom - CONTROL_HEIGHT;
            button(left, y, third, get(COMMON + "cancel"), false, this::onClose);
            button(left + third + FORM_GAP, y, third, get(COMMON + "reset"), false, () -> lines.setValue(rule.defaultText()));
            button(left + inner - third, y, third, get("gui.done"), true, () -> {
                invalid = rule.update(draft, lines.getValue());
                if (invalid == 0) onClose();
            });
        }

        @Override public void tick() { lines.tick(); }

        @Override protected void content(GuiGraphics g) {
            feedback(g, get(CONFIG + "rules"), top + 16, TEXT_SECONDARY);
            if (invalid != 0) feedback(g, get(CONFIG + "invalid", invalid), top + 139, DANGER);
        }
    }
}
