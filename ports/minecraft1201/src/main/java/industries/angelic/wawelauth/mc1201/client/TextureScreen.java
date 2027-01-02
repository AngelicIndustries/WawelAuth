package industries.angelic.wawelauth.mc1201.client;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import industries.angelic.wawelauth.client.gui.TextureEditor;
import industries.angelic.wawelauth.client.gui.TexturePopup;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

final class TextureScreen extends PreviewScreen {
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final TextureEditor draft;
    private ResourceLocation image;
    private final TexturePopup popup;

    TextureScreen(ManagerScreen owner, ManagerPanel panel) {
        super(ManagerPanel.MANAGER + "texture_title");
        this.owner = owner;
        this.panel = panel;
        draft = new TextureEditor(ClientAccounts.store().manager, panel.provider(), panel.account(),
            () -> owner.current(panel));
        popup = new TexturePopup(draft, this, this::select, () -> returnTo(owner), () -> {
            ProviderTextures.invalidate();
            owner.reopen(panel.providerName(), panel.accountId());
        });
    }

    boolean offer(File file) {
        if (!draft.offer(file)) return false;
        showOver(owner, this);
        return true;
    }

    void reset(TextureType type) {
        draft.confirmReset(type);
        if (draft.type != null) showOver(owner, this);
    }

    void select(TextureType target, File file) {
        if (!popup.begin(target, file)) return;
        var game = Minecraft.getInstance();
        if (game.screen != this) showOver(owner, this);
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
            if (failure == null) image = PlayerTextures.upload(game, type, decoded);
            if (image != null) popup.loaded(target, file);
            else popup.failed(new IOException(failure == null ? "Invalid image" : failure.getMessage()));
            rebuildWidgets();
        }, game);
    }

    @Override protected PopupView createView() { return popup; }

    @Override public void player(int x, int y, int w, int h, int mx, int my) {
        boolean skin = draft.type == TextureType.SKIN;
        preview.draw(graphics, panel, PreviewLayout.View.UPLOAD, x, y, w, h, mx, my,
            skin ? image : null, skin ? null : image, draft.slim);
    }

    @Override public void removed() {
        super.removed();
        preview.close();
        if (image != null) minecraft.getTextureManager().release(image);
    }
}
