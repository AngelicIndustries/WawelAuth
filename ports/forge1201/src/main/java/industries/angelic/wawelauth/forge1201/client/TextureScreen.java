package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.TextureEditor.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.blaze3d.systems.RenderSystem;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import industries.angelic.wawelauth.client.gui.TextureEditor;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class TextureScreen extends AccountPopup {
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final TextureEditor draft;
    private final ManagerPreview preview = new ManagerPreview();
    private ResourceLocation image;
    private boolean loading;

    TextureScreen(ManagerScreen owner, ManagerPanel panel) {
        super(owner, get(ManagerPanel.MANAGER + "texture_title"));
        this.owner = owner;
        this.panel = panel;
        draft = new TextureEditor(ClientAccounts.store().manager, panel.provider(), panel.account(),
            () -> owner.current(panel));
    }

    void offer(File file) {
        if (draft.offer(file)) owner.getMinecraft().setScreen(this);
    }

    void reset(TextureType type) {
        draft.confirmReset(type);
        if (draft.type != null) owner.getMinecraft().setScreen(this);
    }

    void select(TextureType target, File file) {
        if (loading || file == null || !draft.permitted(true, target)) return;
        loading = true;
        draft.dropped = null;
        var game = owner.getMinecraft();
        if (game.screen != this) game.setScreen(this);
        else rebuildWidgets();
        var type = target == TextureType.SKIN ? Type.SKIN : Type.CAPE;
        CompletableFuture.supplyAsync(() -> {
            try {
                return PlayerTextures.read(type, file.toPath());
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }, Util.ioPool()).whenCompleteAsync((decoded, failure) -> {
            if (game.screen != this) return;
            loading = false;
            if (failure == null) image = PlayerTextures.upload(game, type, decoded);
            if (image != null) draft.selected(target, file);
            else draft.unavailable(new IOException(failure == null ? "Invalid image" : failure.getMessage()));
            rebuildWidgets();
        }, game);
    }

    @Override protected String heading() { return draft.title(); }

    @Override protected void init() {
        draft.layout(width, height);
        left = draft.left;
        top = draft.top;
        inner = draft.inner;
        bottom = draft.bottom;
        for (var item : draft.buttons) {
            String label = get(item.id == PREVIEW_MODE ? preview.mode.translationKey() : item.key);
            Button b;
            if (item.style == Style.ICON || item.style == Style.ZONE) {
                b = addRenderableWidget(new Button(item.x, item.y, item.width, item.height, Component.literal(label),
                    ignored -> activate(item.id), supplier -> supplier.get()) {
                    @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                        drawControl(g, item, label, isHoveredOrFocused() && active);
                    }
                });
                if (item.style == Style.ICON) b.setTooltip(Tooltip.create(Component.literal(label)));
            } else {
                b = button(item.x, item.y, item.width, item.style == Style.DANGER ? "§c" + label : label,
                    item.style == Style.PRIMARY, () -> activate(item.id));
            }
            b.active = item.enabled;
        }
    }

    private void drawControl(GuiGraphics g, Control item, String label, boolean hover) {
        int x = item.x, y = item.y, w = item.width, h = item.height;
        if (item.style == Style.ZONE) {
            int accent = item.enabled ? 0xff94e4d3 : FIELD_EDGE;
            g.fill(x, y, x + w, y + h, (accent & 0xffffff) | (hover ? 0x66000000 : 0x22000000));
            g.fill(x, y + h - 1, x + w, y + h, accent);
            g.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2, item.enabled ? TEXT_PRIMARY : TEXT_DISABLED);
            return;
        }
        g.fill(x, y, x + w, y + h, hover ? BUTTON_HOVER : BUTTON_IDLE);
        if (item.id == PREVIEW_MODE) {
            g.blit(ManagerScreen.icon(preview.mode.icon()), x + 2, y + 2, 0, 0, 18, 18, 18, 18);
        } else {
            boolean selected = draft.slim == (item.id == SLIM);
            if (!hover && !selected) RenderSystem.setShaderColor(.42f, .42f, .42f, 1);
            var icon = ManagerScreen.icon("textures/player_model_" + (item.id == SLIM ? "slim" : "wide") + ".png");
            g.blit(icon, x + 6, y - 1, 0, 0, 12, 24, 12, 24);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            if (selected) g.fill(x, y + h - 1, x + w, y + h, 0xff94e4d3);
        }
    }

    private void activate(int id) {
        if (draft.busy()) return;
        switch (id) {
            case BACK -> onClose();
            case SKIN, CAPE -> select(id == SKIN ? TextureType.SKIN : TextureType.CAPE, draft.dropped);
            case PREVIEW_MODE -> preview.cycle();
            case CLASSIC, SLIM -> draft.slim = id == SLIM;
            case CONFIRM -> draft.submit();
        }
        if (minecraft.screen == this) rebuildWidgets();
    }

    @Override public void tick() {
        if (!draft.busy()) return;
        if (draft.completed()) {
            ProviderTextures.invalidate();
            owner.reopen(panel.providerName(), panel.accountId());
        } else if (!draft.busy()) rebuildWidgets();
    }

    @Override public void onClose() {
        if (!draft.busy()) super.onClose();
    }

    @Override public void removed() {
        preview.close();
        if (image != null) minecraft.getTextureManager().release(image);
    }

    @Override protected void content(GuiGraphics g) {
        if (draft.dropped != null) return;
        boolean skin = draft.type == TextureType.SKIN;
        if (image != null) {
            g.fill(left, draft.previewY, left + inner, draft.previewY + draft.previewHeight, 0x50000000);
            preview.draw(g, panel, PreviewLayout.View.UPLOAD, left, draft.previewY, inner, draft.previewHeight,
                mouseX, mouseY, skin ? image : null, skin ? null : image, draft.slim);
            if (skin) small(g, get(ManagerPanel.MANAGER + "skin_model") + ":", left, draft.controls - GAP - 16, 60, TEXT_SECONDARY);
        }
        int y = draft.previewY + (image == null ? 0 : draft.previewHeight + GAP);
        small(g, loading ? get(ManagerPanel.COMMON + "working") : draft.status, left, y + 2, inner - 4, draft.statusColor);
        if (mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + LINE && !draft.status.isEmpty())
            setTooltipForNextRenderPass(Component.literal(draft.status));
    }
}
