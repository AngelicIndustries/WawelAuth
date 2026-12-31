package industries.angelic.wawelauth.client.render;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class LocalTextureLoader {

    private static final Map<ResourceLocation, BufferedImage> imageCache = new ConcurrentHashMap<>();

    private LocalTextureLoader() {}

    public static BufferedImage readImage(File file) throws IOException {
        if (file == null) {
            throw new IOException("Image file is required.");
        }
        BufferedImage image = ImageIO.read(file);
        if (image == null) {
            throw new IOException("Failed to decode image: " + file.getAbsolutePath());
        }
        return image;
    }

    public static ResourceLocation registerBufferedImage(ResourceLocation location, BufferedImage image) {
        if (location == null) {
            throw new IllegalArgumentException("Texture location is required.");
        }
        if (image == null) {
            throw new IllegalArgumentException("Image is required.");
        }

        TextureManager textureManager = Minecraft.getMinecraft()
            .getTextureManager();
        unregisterBufferedImage(location);

        textureManager.loadTexture(location, new DynamicTexture(image));
        imageCache.put(location, image);
        return location;
    }

    /**
     * Returns the BufferedImage previously registered for the given location,
     * or null if not found. Used by SkinLayers3D to read pixel data from
     * offline/local skins that are stored as DynamicTexture.
     */
    public static BufferedImage getCachedImage(ResourceLocation location) {
        return location != null ? imageCache.get(location) : null;
    }

    public static void unregisterBufferedImage(ResourceLocation location) {
        if (location == null) {
            return;
        }
        imageCache.remove(location);
        TextureManager manager = Minecraft.getMinecraft()
            .getTextureManager();
        ITextureObject existing = manager.getTexture(location);
        if (!SkinTextureState.isUsable(existing)) return;
        if (existing instanceof AbstractTexture texture) texture.deleteGlTexture();
        else manager.deleteTexture(location);
    }

    public static void clearImageCache() {
        imageCache.clear();
    }
}
