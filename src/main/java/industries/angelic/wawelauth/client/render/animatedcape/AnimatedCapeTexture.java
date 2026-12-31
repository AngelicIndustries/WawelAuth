package industries.angelic.wawelauth.client.render.animatedcape;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.render.LocalTextureLoader;
import industries.angelic.wawelauth.client.render.animatedcape.CapeAnimation.DecodedGif;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;

/**
 * Wraps a {@link DynamicTexture} and cycles through GIF animation frames.
 * <p>
 * The GIF is decoded via {@link GifUtil} which stitches all frames
 * into a single horizontal sprite sheet. Each tick, the appropriate frame's
 * pixels are copied into the dynamic texture.
 */
@SideOnly(Side.CLIENT)
public class AnimatedCapeTexture {

    private final DynamicTexture dynamicTexture;
    private final ResourceLocation resourceLocation;
    private final int[] spriteSheetPixels;
    private final int frameWidth;
    private final int frameHeight;
    private final int frameCount;
    private final int frameDelayMs;
    private int lastFrame = -1;

    private AnimatedCapeTexture(DynamicTexture dynamicTexture, ResourceLocation resourceLocation,
        int[] spriteSheetPixels, int frameWidth, int frameHeight, int frameCount, int frameDelayMs) {
        this.dynamicTexture = dynamicTexture;
        this.resourceLocation = resourceLocation;
        this.spriteSheetPixels = spriteSheetPixels;
        this.frameWidth = frameWidth;
        this.frameHeight = frameHeight;
        this.frameCount = frameCount;
        this.frameDelayMs = frameDelayMs > 0 ? frameDelayMs : 100;
    }

    /**
     * Advances the animation. Call once per tick (or per frame).
     * Only updates the texture when the current frame index changes.
     */
    public void tick() {
        int frame = (int) ((System.currentTimeMillis() / frameDelayMs) % frameCount);
        if (frame == lastFrame) return;
        lastFrame = frame;

        int[] texPixels = dynamicTexture.getTextureData();
        for (int y = 0; y < frameHeight; y++) {
            System.arraycopy(
                spriteSheetPixels,
                y * (frameWidth * frameCount) + frame * frameWidth,
                texPixels,
                y * frameWidth,
                frameWidth);
        }
        dynamicTexture.updateDynamicTexture();
    }

    public ResourceLocation getResourceLocation() {
        return resourceLocation;
    }

    /** Release this frame's GL allocation even if the location has since been reused. Client thread only. */
    public void delete() {
        // 1.7.10 TextureManager.deleteTexture leaves a stale GL id on the object in its map.
        // Reset the id as well, or a later replacement can delete a newly allocated texture.
        dynamicTexture.deleteGlTexture();
    }

    /**
     * Creates the OpenGL texture and registers it. MUST be called on the main (render) thread.
     *
     * @param decoded      the decoded GIF data from {@link CapeAnimation#decodeGif}
     * @param locationPath resource location path (e.g. "capes/animated/uuid")
     * @return the AnimatedCapeTexture, or null on failure
     */
    public static AnimatedCapeTexture createFromDecoded(DecodedGif decoded, String locationPath) {
        return createFromDecoded(decoded, new ResourceLocation("wawelauth", locationPath));
    }

    /** As {@link #createFromDecoded(DecodedGif, String)}, at any location, replacing the texture there. */
    public static AnimatedCapeTexture createFromDecoded(DecodedGif decoded, ResourceLocation location) {
        if (decoded == null) return null;

        try {
            Minecraft mc = Minecraft.getMinecraft();
            LocalTextureLoader.unregisterBufferedImage(location);
            DynamicTexture frameTex = new DynamicTexture(decoded.frameWidth, decoded.frameHeight);
            mc.renderEngine.loadTexture(location, frameTex);

            AnimatedCapeTexture result = new AnimatedCapeTexture(
                frameTex,
                location,
                decoded.spriteSheetPixels,
                decoded.frameWidth,
                decoded.frameHeight,
                decoded.frameCount,
                decoded.frameDelayMs);

            // Force first frame render
            result.tick();

            WawelAuth.debug(
                "Loaded animated cape: " + decoded.frameCount
                    + " frames, "
                    + decoded.frameWidth
                    + "x"
                    + decoded.frameHeight
                    + ", delay="
                    + decoded.frameDelayMs
                    + "ms");

            return result;
        } catch (Exception e) {
            WawelAuth.LOG.warn("Failed to create animated cape texture: {}", e.getMessage());
            return null;
        }
    }
}
