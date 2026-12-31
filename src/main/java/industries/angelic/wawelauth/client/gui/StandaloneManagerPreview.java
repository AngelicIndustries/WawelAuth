package industries.angelic.wawelauth.client.gui;

import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.gui.PreviewLayout.View;
import industries.angelic.wawelauth.compat.ears.EarsCompat;
import industries.angelic.wawelauth.compat.etfuturum.EtFuturumCompat;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;

/** Front and rear views rendered by the installed player renderer, including modded equipment. */
@SideOnly(Side.CLIENT)
final class StandaloneManagerPreview {

    private static final UUID SAMPLE = new UUID(0, 0);
    private PlayerPreviewEntity player;
    private UUID draftId;
    private PreviewBackMode mode = PreviewBackMode.CAPE;

    PreviewBackMode mode() {
        return mode;
    }

    ResourceLocation icon() {
        return new ResourceLocation("wawelauth", mode.icon());
    }

    void cycle() {
        mode = mode.next(EtFuturumCompat.isPreviewElytraAvailable());
    }

    void beginUpload(boolean skin) {
        endUpload();
        mode = PreviewBackMode.CAPE;
        // A draft may use a different arm model. Never replace the account's cached metadata.
        if (skin) draftId = UUID.randomUUID();
    }

    void endUpload() {
        if (draftId != null) EarsCompat.removeCachedSkin(draftId);
        draftId = null;
        player = null;
    }

    void draw(WawelTextureResolver textures, ClientProvider provider, ClientAccount account, int x, int y, int width,
        int height, int mouseX, int mouseY) {
        String name = StandaloneManagerSelection.name(account);
        ResourceLocation skin = textures.getSkin(account.getProfileUuid(), name, provider, false);
        ResourceLocation cape = textures.getCape(account.getProfileUuid(), name, provider, false);
        SkinModel model = textures.getResolvedSkinModel(account.getProfileUuid(), provider);
        if (model == null) model = account.getLocalSkinModel();
        draw(View.MANAGER, account, skin, cape, model, x, y, width, height, mouseX, mouseY);
    }

    void drawUpload(ClientAccount account, ResourceLocation skin, ResourceLocation cape, SkinModel model, int x, int y,
        int width, int height, int mouseX, int mouseY) {
        draw(View.UPLOAD, account, skin, cape, model, x, y, width, height, mouseX, mouseY);
    }

    void drawCreator(ClientAccount account, ResourceLocation skin, ResourceLocation cape, SkinModel model, int x, int y,
        int width, int height, int mouseX, int mouseY) {
        draw(View.CREATOR, account, skin, cape, model, x, y, width, height, mouseX, mouseY);
    }

    private void draw(View view, ClientAccount account, ResourceLocation skin, ResourceLocation cape, SkinModel model,
        int x, int y, int width, int height, int mouseX, int mouseY) {
        if (height <= 20 || width <= 4) return;
        if (skin == null) skin = WawelTextureResolver.getDefaultSkin();
        UUID id = account == null || account.getProfileUuid() == null ? SAMPLE : account.getProfileUuid();
        if (draftId != null) {
            id = draftId;
            EarsCompat.cacheSkin(id, skin.toString(), model == SkinModel.SLIM);
        }
        String name = account == null ? "Preview" : StandaloneManagerSelection.name(account);
        if (player == null || !player.getUniqueID()
            .equals(id)
            || !player.getGameProfile()
                .getName()
                .equals(name)) {
            player = new PlayerPreviewEntity(new GameProfile(id, name));
        }
        player.setForcedSkin(skin);
        player.setForcedSkinModel(model);
        player.setForcedCape(cape);
        boolean elytra = mode == PreviewBackMode.ELYTRA;
        player.setCapeVisible(mode != PreviewBackMode.NONE);
        industries.angelic.wawelauth.api.SkinLayersHelper.setCapeHiddenByEquipment(player, elytra);
        EtFuturumCompat.applyPreviewElytra(player, elytra);
        player.stabilizeCapePhysics();
        player.updatePreviewAge();
        PreviewLayout layout = new PreviewLayout(view, x, y, width, height, mouseX, mouseY);
        PopupFrame.beginScissor(Minecraft.getMinecraft(), x, y, width, height);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_COLOR_MATERIAL);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, .1f);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1, 1, 1, 1);
            try (PreviewRenderContext ignored = new PreviewRenderContext(player)) {
                if (layout.both) render(layout.front, layout.feet, layout.scale, false, layout.yaw, layout.pitch);
                render(layout.rear, layout.feet, layout.scale, true, 0, 0);
            }
            // Keep model depth out of subsequent tooltips and modals.
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glPopAttrib();
            PopupFrame.endScissor();
        }
    }

    private void render(int x, int feet, float scale, boolean back, float yaw, float pitch) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(x, feet, 50);
            GL11.glScalef(scale, -scale, scale);
            GL11.glPushMatrix();
            GL11.glRotatef(back ? 180 : 135, 0, 1, 0);
            RenderHelper.enableStandardItemLighting();
            GL11.glPopMatrix();
            GL11.glRotatef(pitch, 1, 0, 0);
            float facing = back ? 180 : -yaw;
            player.prevRenderYawOffset = player.renderYawOffset = facing;
            player.prevRotationYaw = player.rotationYaw = facing;
            player.prevRotationYawHead = player.rotationYawHead = facing;
            player.prevRotationPitch = player.rotationPitch = pitch;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            RenderManager.instance.renderEntityWithPosYaw(player, 0, 0, 0, 0, 1);
        } finally {
            GL11.glPopMatrix();
        }
    }
}
