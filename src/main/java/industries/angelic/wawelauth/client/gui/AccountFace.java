package industries.angelic.wawelauth.client.gui;

import java.util.UUID;

import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.api.WawelFaceRendererClient;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** Provider-aware skin rendering shared by both account views. */
@SideOnly(Side.CLIENT)
final class AccountFace {

    private AccountFace() {}

    static void draw(String displayName, UUID profileUuid, String providerName, int x, int y, int width, int height,
        float alpha) {
        WawelClient client = WawelClient.instance();
        ClientProvider provider = client == null || profileUuid == null ? null
            : client.resolveProviderByName(providerName);
        draw(displayName, profileUuid, provider, x, y, width, height, alpha);
    }

    static void draw(String displayName, UUID profileUuid, ClientProvider provider, int x, int y, int width, int height,
        float alpha) {
        WawelClient client = WawelClient.instance();
        ResourceLocation skin;
        if (client != null && profileUuid != null) {
            skin = client.getTextureResolver()
                .getSkin(profileUuid, displayName, provider, false);
        } else {
            skin = WawelTextureResolver.getDefaultSkin();
        }

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            RenderHelper.disableStandardItemLighting();

            WawelFaceRendererClient.drawFace(skin, x, y, width, height, Math.max(0.0f, Math.min(1.0f, alpha)));
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopAttrib();
        }
    }
}
