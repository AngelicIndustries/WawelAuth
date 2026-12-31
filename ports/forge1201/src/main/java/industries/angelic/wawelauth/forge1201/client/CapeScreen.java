package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.CapeEditor.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.client.gui.CapeEditor;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Minecraft controls for the shared creator. All file and account operations live in CapeEditor. */
final class CapeScreen extends AccountPopup {
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final ManagerPreview preview = new ManagerPreview();
    private final CapeEditor editor;
    private final CapeCreator creator;
    private ResourceLocation cape;
    private Button image, background, clear, save, apply;
    private boolean started, dragging, picking;
    private int y;

    CapeScreen(ManagerScreen owner, ManagerPanel panel) {
        super(owner, get(KEY + "title"));
        this.owner = owner;
        this.panel = panel;
        var store = ClientAccounts.store();
        editor = new CapeEditor(store.manager, store.dataDir, panel.account(), owner.getMinecraft(),
            () -> minecraft.screen == this, () -> owner.current(panel), frames -> {
                if (cape != null) minecraft.getTextureManager().release(cape);
                cape = minecraft.getTextureManager().register("wawelauth/creator", new CapeTexture(frames));
            }, ProviderTextures::invalidate);
        creator = editor.creator;
    }

    @Override protected void init() {
        inner = Math.min(416, width - 8) - 2 * PAD;
        left = (width - inner) / 2;
        y = (height - HEIGHT) / 2 + 27;
        top = y - 17;
        bottom = y + HEIGHT - 37;
        dragging = false;
        image = button(left + 62, y, 52, 16, get(KEY + "choose"), false, editor::chooseImage);
        background = button(left + 62, y + STEP, 52, 16, get(KEY + "choose"), false, editor::chooseBackground);
        clear = button(left + 194, y + STEP, 16, 16, "x", false, () -> {
            creator.clearBackground();
            editor.requestPreview();
        });
        clear.setTooltip(Tooltip.create(Component.translatable(KEY + "clear_background")));
        custom(left + 62, y + 47, 30, 14, KEY + "color", () -> {
            picking = true;
            minecraft.setScreen(new ColorScreen(this, creator.getColor(), editor::colorPicked));
        }, (g, hover) -> {
            g.fill(left + 62, y + 47, left + 92, y + 61, hover ? TEXT_PRIMARY : 0xff000000);
            g.fill(left + 63, y + 48, left + 91, y + 60, 0xff000000 | creator.getColor());
        });
        custom(left, y + 4 * STEP, 210, 16, KEY + "elytra", () -> {
            creator.setOnElytra(!creator.isOnElytra());
            editor.requestPreview();
        }, (g, hover) -> {
            int t = y + 4 * STEP + 3;
            g.fill(left, t, left + 9, t + 9, TEXT_PRIMARY);
            g.fill(left + 1, t + 1, left + 8, t + 8, 0xff1a1a1a);
            if (creator.isOnElytra()) g.fill(left + 2, t + 2, left + 7, t + 7, TEXT_PRIMARY);
            g.drawString(font, font.plainSubstrByWidth(get(KEY + "elytra"), 196), left + 14, t + 1,
                creator.isOnElytra() ? THEME_LIGHTER : TEXT_SECONDARY, false);
        });
        format(CapeExport.Format.APNG, 62);
        format(CapeExport.Format.GIF, 106);
        int modeX = left + inner - 25;
        custom(modeX, y + 106, 22, 22, preview.mode.translationKey(), () -> {
            preview.cycle();
            rebuildWidgets();
        }, (g, hover) -> {
            g.fill(modeX, y + 106, modeX + 22, y + 128, hover ? BUTTON_HOVER : BUTTON_IDLE);
            g.blit(ManagerScreen.icon(preview.mode.icon()), modeX + 2, y + 108, 0, 0, 18, 18, 18, 18);
        }).setTooltip(Tooltip.create(Component.translatable(preview.mode.translationKey())));
        int footer = y + 158;
        button(left + inner - 60, footer, 60, get(ManagerPanel.COMMON + "close"), false, this::onClose);
        save = button(left + inner - 240, footer, 84, get(KEY + "save"), true, editor::save);
        apply = button(left + inner - 150, footer, 84, get(KEY + "upload"), false, editor::upload);
        picking = false;
        if (!started) {
            started = true;
            editor.probeUpload();
            editor.requestPreview();
        }
        tick();
    }

    private Button custom(int x, int top, int w, int h, String key, Runnable action,
                          java.util.function.BiConsumer<GuiGraphics, Boolean> render) {
        return addRenderableWidget(new Button(x, top, w, h, Component.translatable(key),
            b -> action.run(), supplier -> supplier.get()) {
            @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                render.accept(g, isHoveredOrFocused());
            }
        });
    }

    private void format(CapeExport.Format format, int offset) {
        button(left + offset, y + 5 * STEP, 40, 16, format.name(), editor.saveFormat == format, () -> {
            editor.saveFormat = format;
            rebuildWidgets();
        }).setTooltip(Tooltip.create(Component.translatable(KEY + "format_" + format.name().toLowerCase(Locale.ROOT))));
    }

    @Override public void tick() {
        image.active = background.active = !editor.busy;
        clear.visible = creator.getBackgroundName() != null;
        save.active = apply.active = editor.canExport();
        apply.visible = editor.uploadInfo != null && editor.uploadInfo.isAllowed();
        if (apply.visible) apply.setMessage(Component.translatable(KEY + (editor.uploadInfo.isOffline() ? "set" : "upload")));
        save.setX(left + inner - (apply.visible ? 240 : 150));
    }

    @Override public void onFilesDrop(List<Path> files) {
        if (files.size() == 1) editor.drop(files.get(0).toFile());
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        dragging = button == 0 && mx >= left + 62 && mx < left + 154 && my >= y + 69 && my < y + 85;
        if (!dragging) return super.mouseClicked(mx, my, button);
        editor.scale((int) mx - left);
        return true;
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(mx, my, button, dx, dy);
        editor.scale((int) mx - left);
        return true;
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override public void onClose() {
        owner.reopen(panel.providerName(), panel.accountId());
    }

    @Override public void removed() {
        if (!picking) release();
    }

    void release() {
        editor.closed = true;
        preview.close();
        if (cape != null) minecraft.getTextureManager().release(cape);
        cape = null;
    }

    private void info(GuiGraphics g, String text, int dx, int dy, int w) {
        small(g, text, left + dx, y + dy, w, TEXT_SECONDARY);
        if (!text.isEmpty() && mouseX >= left + dx && mouseX < left + dx + w && mouseY >= y + dy - 2 && mouseY < y + dy + 10)
            setTooltipForNextRenderPass(Component.literal(text));
    }

    @Override protected void content(GuiGraphics g) {
        String[] labels = {"image", "background", "color", "scale", "", "format"};
        for (int row = 0; row < labels.length; row++) {
            if (row != 4) g.drawString(font, font.plainSubstrByWidth(get(KEY + labels[row]), 60),
                left, y + 4 + STEP * row, TEXT_SECONDARY, false);
        }
        info(g, creator.hasImage() ? get(KEY + "image_info", creator.getImageName(), creator.getFrameCount())
            : get(KEY + "no_image"), 118, 5, 92);
        info(g, clear.visible ? creator.getBackgroundName() : get(KEY + "no_background"), 118, 28, 74);
        g.drawString(font, String.format(Locale.ROOT, "#%06X", creator.getColor()), left + 98, y + 50, TEXT_SECONDARY, false);
        g.fill(left + 62, y + 77, left + 154, y + 78, TEXT_PRIMARY);
        int knob = left + 62 + Math.round(88f * (creator.getScale() - CapeCreator.MIN_SCALE)
            / (CapeCreator.MAX_SCALE - CapeCreator.MIN_SCALE));
        g.fill(knob, y + 71, knob + 4, y + 83, TEXT_PRIMARY);
        info(g, CapeCreator.sizeLabel(creator.getScale()), 160, 74, 50);
        info(g, editor.statusLine(), 0, 140, inner);
        g.fill(left + PREVIEW, y, left + inner, y + 132, 0x50000000);
        preview.draw(g, panel, PreviewLayout.View.CREATOR, left + PREVIEW, y, inner - PREVIEW, 132,
            mouseX, mouseY, null, cape, false);
    }
}
