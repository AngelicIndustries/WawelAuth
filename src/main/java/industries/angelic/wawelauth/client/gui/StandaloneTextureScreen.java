package industries.angelic.wawelauth.client.gui;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.render.animatedcape.AnimatedCapeTracker;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Bind a single editor, file selection, and confirmation to the same account throughout. */
final class StandaloneTextureScreen extends LegacyPreviewScreen {

    private final TexturePopup popup;
    private final WawelClient client = WawelClient.instance();
    private final ClientProvider provider;
    private final Runnable onClose;
    private final boolean offline;
    private final ClientAccount account;
    private final TextureEditor draft;
    private TextureUploadPreview preview;

    StandaloneTextureScreen(ClientProvider provider, ClientAccount account, Runnable onClose) {
        super(new StandaloneBackdrop());
        this.provider = provider;
        this.account = account;
        this.onClose = onClose;
        draft = new TextureEditor(
            client.getAccountManager(),
            provider,
            account,
            () -> WawelClient.instance() == client && ManagerPanel.sameAccount(
                account,
                client.getAccountManager()
                    .getAccount(account.getId()))
                && StandaloneManagerSelection.sameProvider(
                    provider,
                    client.getProviderRegistry()
                        .getProvider(provider.getName())));
        offline = BuiltinProviders.isOfflineProvider(provider.getName());
        popup = new TexturePopup(draft, this, this::selected, onClose, this::saved);
    }

    void confirmReset(TextureType target) {
        draft.confirmReset(target);
        if (draft.type != null) Minecraft.getMinecraft()
            .displayGuiScreen(this);
    }

    @Override
    protected PopupView createView() {
        return popup;
    }

    @Override
    protected int buttonId(int index) {
        return draft.buttons.get(index).id;
    }

    /** A native file drop never applies an image. Choose its purpose, then use the usual preview. */
    boolean offer(File image) {
        if (!draft.offer(image)) return false;
        if (Minecraft.getMinecraft().currentScreen == this) initGui();
        else Minecraft.getMinecraft()
            .displayGuiScreen(this);
        return true;
    }

    void selected(TextureType selected, File image) {
        if (!popup.begin(selected, image)) return;
        try {
            preview = TextureUploadPreview.create(image, selected);
            popup.loaded(selected, image);
            playerPreview.beginUpload(selected == TextureType.SKIN);
        } catch (Exception ex) {
            popup.failed(ex);
        }
        Minecraft game = Minecraft.getMinecraft();
        if (game.currentScreen == this) initGui();
        else game.displayGuiScreen(this);
    }

    @Override
    public void updateScreen() {
        if (preview != null) preview.tick();
        super.updateScreen();
    }

    private void saved() {
        client.getTextureResolver()
            .invalidate(account.getProfileUuid());
        if (!offline) AnimatedCapeTracker.remove(account.getProfileUuid());
        onClose.run();
    }

    @Override
    public void player(int x, int y, int w, int h, int mouseX, int mouseY) {
        String name = StandaloneManagerSelection.name(account);
        WawelTextureResolver textures = client.getTextureResolver();
        boolean skin = draft.type == TextureType.SKIN;
        ResourceLocation body = skin ? preview.getLocation()
            : textures.getSkin(account.getProfileUuid(), name, provider, false);
        ResourceLocation cape = skin ? textures.getCape(account.getProfileUuid(), name, provider, false)
            : preview.getLocation();
        SkinModel model = skin ? (draft.slim ? SkinModel.SLIM : SkinModel.CLASSIC)
            : textures.getResolvedSkinModel(account.getProfileUuid(), provider);
        playerPreview.drawUpload(
            account,
            body,
            cape,
            model == null ? account.getLocalSkinModel() : model,
            x,
            y,
            w,
            h,
            mouseX,
            mouseY);
    }

    @Override
    public void onGuiClosed() {
        playerPreview.endUpload();
        if (preview != null) preview.close();
        preview = null;
    }

    final StandaloneBackdrop backdrop() {
        return backdrop;
    }
}
