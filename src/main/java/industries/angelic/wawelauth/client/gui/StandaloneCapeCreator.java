package industries.angelic.wawelauth.client.gui;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.capecreator.CapePreviewTexture;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;

/** Edit and export a cape even if there is no selected account. */
final class StandaloneCapeCreator extends LegacyPreviewScreen {

    private final ClientProvider provider;
    private final ClientAccount account;
    private final Runnable back;
    private final CapeEditor editor;
    private final CapePreviewTexture previewTexture = new CapePreviewTexture();
    private boolean openingColor;

    StandaloneCapeCreator(GuiScreen parent, ClientProvider provider, ClientAccount account, Runnable back) {
        super(new StandaloneBackdrop(parent));
        this.provider = provider;
        this.account = account;
        this.back = back;
        WawelClient client = WawelClient.instance();
        editor = new CapeEditor(
            client.getAccountManager(),
            client.getDataDir(),
            account,
            Minecraft.getMinecraft()::func_152344_a,
            () -> Minecraft.getMinecraft().currentScreen == this,
            () -> account != null && client == WawelClient.instance()
                && ManagerPanel.sameAccount(
                    account,
                    client.getAccountManager()
                        .getAccount(account.getId()))
                && StandaloneManagerSelection.sameProvider(
                    provider,
                    client.getProviderRegistry()
                        .getProvider(provider.getName())),
            previewTexture::show,
            () -> {
                client.getTextureResolver()
                    .invalidate(account.getProfileUuid());
                if (!industries.angelic.wawelauth.wawelclient.BuiltinProviders
                    .isOfflineProvider(account.getProviderName())) AnimatedCapeTracker.remove(account.getProfileUuid());
            });
    }

    @Override
    protected PopupView createView() {
        return new CapeCreatorPopup(editor, this, this::pick, back);
    }

    void drop(File image) {
        editor.drop(image);
    }

    private void pick() {
        openingColor = true;
        try {
            mc.displayGuiScreen(new StandaloneCapeColorPicker(this, editor.creator.getColor(), editor::colorPicked));
        } finally {
            openingColor = false;
        }
    }

    @Override
    public void onGuiClosed() {
        if (!openingColor) releasePreview();
    }

    void releasePreview() {
        editor.closed = true;
        previewTexture.delete();
    }

    @Override
    public void player(int x, int y, int w, int h, int mx, int my) {
        if (previewTexture.getLocation() != null) previewTexture.tick();
        ResourceLocation skin = null;
        SkinModel model = null;
        if (provider != null && account != null && account.getProfileUuid() != null) {
            WawelTextureResolver textures = WawelClient.instance()
                .getTextureResolver();
            skin = textures
                .getSkin(account.getProfileUuid(), StandaloneManagerSelection.name(account), provider, false);
            model = textures.getResolvedSkinModel(account.getProfileUuid(), provider);
            if (model == null) model = account.getLocalSkinModel();
        }
        playerPreview.drawCreator(account, skin, previewTexture.getLocation(), model, x, y, w, h, mx, my);
    }

}
