package industries.angelic.wawelauth.forge1201.client;

import java.nio.file.Path;
import java.util.List;

import industries.angelic.wawelauth.client.gui.CapeCreatorPopup;
import industries.angelic.wawelauth.client.gui.CapeEditor;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import net.minecraft.resources.ResourceLocation;

final class CapeScreen extends PreviewScreen {
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final CapeEditor editor;
    private ResourceLocation cape;
    private boolean picking;

    CapeScreen(ManagerScreen owner, ManagerPanel panel) {
        super(CapeEditor.KEY + "title");
        this.owner = owner;
        this.panel = panel;
        var store = ClientAccounts.store();
        editor = new CapeEditor(store.manager, store.dataDir, panel.account(), owner.getMinecraft(),
            () -> minecraft.screen == this, () -> owner.current(panel), frames -> {
                if (cape != null) minecraft.getTextureManager().release(cape);
                cape = minecraft.getTextureManager().register("wawelauth/creator", new CapeTexture(frames));
            }, ProviderTextures::invalidate);
    }

    @Override protected PopupView createView() {
        return new CapeCreatorPopup(editor, this, this::pick, () -> owner.reopen(panel.providerName(), panel.accountId()));
    }

    private void pick() {
        picking = true;
        try {
            minecraft.setScreen(new ColorScreen(this, editor.creator.getColor(), editor::colorPicked));
        } finally {
            picking = false;
        }
    }

    @Override public void onFilesDrop(List<Path> files) {
        if (files.size() == 1) editor.drop(files.get(0).toFile());
    }

    @Override public void player(int x, int y, int w, int h, int mx, int my) {
        preview.draw(graphics, panel, PreviewLayout.View.CREATOR, x, y, w, h, mx, my, null, cape, false);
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
}
