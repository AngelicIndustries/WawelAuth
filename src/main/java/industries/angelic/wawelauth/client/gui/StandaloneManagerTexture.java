package industries.angelic.wawelauth.client.gui;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.imageio.ImageIO;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.util.ResourceLocation;

import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.render.IProviderAwareSkinManager;
import industries.angelic.wawelauth.client.render.ProviderThreadDownloadImageData;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** Snapshot the original texture on the client thread. File reads and PNG encoding can then run independently. */
final class StandaloneManagerTexture {

    private static final String KEY = "wawelauth.gui.account_manager.";
    private final File file;
    private final BufferedImage image;
    private final TextureSave save = new TextureSave();

    private StandaloneManagerTexture(File file, BufferedImage image) {
        this.file = file;
        this.image = image;
    }

    static StandaloneManagerTexture capture(ClientProvider provider, ClientAccount account, TextureType type) {
        if (account == null) return null;
        if (BuiltinProviders.isOfflineProvider(account.getProviderName())) {
            String path = type == TextureType.SKIN ? account.getLocalSkinPath() : account.getLocalCapePath();
            if (path == null || path.trim()
                .isEmpty()) return null;
            File local = new File(path);
            return local.isFile() ? new StandaloneManagerTexture(local, null) : null;
        }
        if (account.getProfileUuid() == null || provider == null
            || !provider.getName()
                .equals(account.getProviderName()))
            return null;
        WawelClient client = WawelClient.instance();
        if (client == null) return null;
        WawelTextureResolver resolver = client.getTextureResolver();
        String name = StandaloneManagerSelection.name(account);
        ResourceLocation location = type == TextureType.SKIN
            ? resolver.getSkin(account.getProfileUuid(), name, provider, false)
            : resolver.getCape(account.getProfileUuid(), name, provider, false);
        if (location == null || location.equals(WawelTextureResolver.getDefaultCape())
            || location.equals(WawelTextureResolver.getDefaultSkin())
            || location.equals(WawelTextureResolver.getLegacyDefaultSkin())) return null;
        Minecraft mc = Minecraft.getMinecraft();
        String path = location.getResourcePath();
        if ("minecraft".equals(location.getResourceDomain()) && path.startsWith("skins/")
            && mc.func_152342_ad() instanceof IProviderAwareSkinManager) {
            File cached = ((IProviderAwareSkinManager) mc.func_152342_ad())
                .wawelauth$getCacheFile(path.substring("skins/".length()));
            if (cached != null && cached.isFile()) return new StandaloneManagerTexture(cached, null);
        }
        ITextureObject texture = mc.getTextureManager()
            .getTexture(location);
        if (texture instanceof ProviderThreadDownloadImageData) {
            BufferedImage image = ((ProviderThreadDownloadImageData) texture).getOriginalImage();
            if (image != null) return new StandaloneManagerTexture(null, image);
        }
        return null;
    }

    byte[] read() throws IOException {
        // Preserve the source bytes whenever available so animated capes stay animated.
        if (file != null) return Files.readAllBytes(file.toPath());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    void saveAs(GuiScreen parent, String name, TextureType type, BooleanSupplier current, File directory,
        Consumer<String> status) {
        Minecraft mc = Minecraft.getMinecraft();
        save.saveAs(
            mc::func_152344_a,
            this::read,
            name,
            type,
            () -> mc.currentScreen == parent && current.getAsBoolean(),
            directory,
            status);
    }
}
