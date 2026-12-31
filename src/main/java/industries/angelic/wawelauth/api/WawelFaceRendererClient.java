package industries.angelic.wawelauth.api;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.render.SkinTextureState;

@SideOnly(Side.CLIENT)
public class WawelFaceRendererClient {

    /**
     * Draw a 8x8 player face from a skin {@link ResourceLocation}.
     * <p>
     * Handles both legacy (64x32) and modern (64x64) skin formats,
     * as well as HD textures of any resolution. Draws the base face
     * layer and the hat/overlay layer on top.
     * <p>
     * The caller is responsible for binding GL state (blend, lighting, etc.)
     * before calling this method.
     *
     * @param skin  the skin texture ResourceLocation
     * @param x     screen x position
     * @param y     screen y position
     * @param alpha opacity (0.0 = transparent, 1.0 = opaque)
     */
    public static void drawFace(ResourceLocation skin, float x, float y, float alpha) {
        drawFace(skin, x, y, 8, 8, alpha);
    }

    /**
     * Draw a player face at arbitrary dimensions.
     * <p>
     * Same as {@link WawelFaceRendererClient#drawFace(ResourceLocation, float, float, float)} but
     * the output is scaled to {@code width x height} pixels instead of 8x8.
     *
     * @param skin   the skin texture ResourceLocation
     * @param x      screen x position
     * @param y      screen y position
     * @param width  output width in pixels
     * @param height output height in pixels
     * @param alpha  opacity (0.0 = transparent, 1.0 = opaque)
     */
    public static void drawFace(ResourceLocation skin, float x, float y, int width, int height, float alpha) {
        skin = resolveBindableSkin(skin);
        if (skin == null) {
            return;
        }

        if (!bind(skin) && !bind(WawelTextureResolver.getDefaultSkin())) return;
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        // Each face spans one eighth of the atlas width, independent of HD scaling.
        double v = h > 0 && w == h * 2 ? 0.25 : 0.125;
        GL11.glColor4f(1, 1, 1, alpha);
        layer(x, y, width, height, 0.125, v);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        layer(x, y, width, height, 0.625, v);
    }

    private static boolean bind(ResourceLocation skin) {
        if (skin == null) return false;
        try {
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(skin);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static void layer(float x, float y, int width, int height, double u, double v) {
        Tessellator mesh = Tessellator.instance;
        mesh.startDrawingQuads();
        mesh.addVertexWithUV(x, y + height, 0, u, 2 * v);
        mesh.addVertexWithUV(x + width, y + height, 0, u + 0.125, 2 * v);
        mesh.addVertexWithUV(x + width, y, 0, u + 0.125, v);
        mesh.addVertexWithUV(x, y, 0, u, v);
        mesh.draw();
    }

    private static ResourceLocation resolveBindableSkin(ResourceLocation skin) {
        ResourceLocation fallback = WawelTextureResolver.getDefaultSkin();
        if (skin == null) {
            return fallback;
        }
        if (skin.equals(fallback) || skin.equals(WawelTextureResolver.getLegacyDefaultSkin())) {
            return skin;
        }

        ITextureObject textureObject = Minecraft.getMinecraft()
            .getTextureManager()
            .getTexture(skin);
        return SkinTextureState.isReadyForRender(textureObject) ? skin : fallback;
    }

}
