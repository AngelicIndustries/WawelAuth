package industries.angelic.wawelauth.mc1201.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PreviewBackMode;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import industries.angelic.wawelauth.client.gui.TextureSave;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import industries.angelic.wawelauth.mc1201.client.AccountTextures.Look;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.model.ElytraModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/** Independent of the active world, player, and connection texture lifetime. */
final class ManagerPreview {
    private static final ResourceLocation DEFAULT_ELYTRA = new ResourceLocation("textures/entity/elytra.png");
    private ElytraModel<LivingEntity> wings;
    PreviewBackMode mode = PreviewBackMode.CAPE;

    private final Minecraft mc = Minecraft.getInstance();
    private final AccountTextures textures = new AccountTextures();
    private final Map<Boolean, PlayerModel<LivingEntity>> models = new HashMap<>();

    void cycle() {
        mode = mode.next(true);
    }

    void close() {
        textures.close();
        models.clear();
        wings = null;
    }

    void face(GuiGraphics g, ClientAccount row, ClientProvider provider, int x, int y, int size) {
        PlayerFaceRenderer.draw(g, textures.look(row, provider).skin, x, y, size);
    }

    TextureSave.Source source(ManagerPanel panel, boolean skin) {
        var look = textures.cached(panel.accountId());
        if (look == null) return null;
        byte[] bytes = skin ? look.skinBytes : look.capeBytes;
        if (bytes != null) return () -> bytes;
        // Vanilla owns Microsoft textures. Use the exact preview's original cache file, never the default skin.
        var location = skin ? look.skin : look.cape;
        if (location == null || !BuiltinProviders.isMojangProvider(panel.providerName())
            || !(mc.getTextureManager().getTexture(location, null) instanceof PlayerTextures.SkinProcessor texture))
            return null;
        return cachedSource(texture.wawelauth$cacheFile(), skin ? Type.SKIN : Type.CAPE);
    }

    static TextureSave.Source cachedSource(java.io.File file, Type type) {
        return file != null && file.isFile() ? () -> PlayerTextures.read(type, file.toPath()).data() : null;
    }

    boolean draw(GuiGraphics g, ManagerPanel panel, int x, int y, int w, int h, int mouseX, int mouseY) {
        draw(g, panel, PreviewLayout.View.MANAGER, x, y, w, h, mouseX, mouseY, null, null, false);
        Look selected = textures.cached(panel.account().getId());
        return selected.pending > 0 || Util.getMillis() < selected.waitingUntil;
    }

    void draw(GuiGraphics g, ManagerPanel panel, PreviewLayout.View view, int x, int y, int width, int height,
              int mouseX, int mouseY, ResourceLocation skin, ResourceLocation cape, boolean slimModel) {
        var base = panel.account() == null ? new Look(new UUID(0, 0)) : textures.look(panel.account(), panel.provider());
        var look = new Look(new UUID(0, 0));
        look.skin = skin == null ? base.skin : skin;
        look.slim = skin == null ? base.slim : slimModel;
        look.cape = cape == null ? base.cape : cape;
        // Minecraft only ticks the texture manager in-world. Menus have their own render clock.
        if (look.cape != null && mc.getTextureManager().getTexture(look.cape) instanceof CapeTexture animation)
            animation.tick();
        var layout = new PreviewLayout(view, x, y, width, height, mouseX, mouseY);
        var model = models.computeIfAbsent(look.slim, slim -> new PlayerModel<>(mc.getEntityModels()
            .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim));
        g.enableScissor(x, y, x + width, y + height);
        g.flush();
        Lighting.setupForEntityInInventory();
        try {
            if (layout.both) render(g, model, look, layout, false);
            render(g, model, look, layout, true);
            g.flush();
        } finally {
            Lighting.setupFor3DItems();
            g.disableScissor();
        }
    }

    private void render(GuiGraphics g, PlayerModel<LivingEntity> model, Look look, PreviewLayout layout, boolean back) {
        var pose = g.pose();
        pose.pushPose();
        try {
            float size = layout.scale * .9f;
            pose.translate(back ? layout.rear : layout.front, layout.feet - size * 1.5f, 100);
            // As in InventoryScreen, mirror GUI depth on positions only. PoseStack.scale
            // would feed a negative determinant to fastInvCubeRoot and corrupt the normals.
            pose.last().pose().scale(size, size, -size);
            pose.mulPose(Axis.YP.rotationDegrees(back ? 180 : -layout.yaw * .45f));
            model.young = false;
            model.head.yRot = back ? 0 : (float) Math.toRadians(-layout.yaw * .55f);
            model.head.xRot = back ? 0 : (float) Math.toRadians(layout.pitch);
            model.hat.copyFrom(model.head);
            float wave = (float) Math.sin(Util.getMillis() / 520.0);
            model.leftArm.zRot = -.06f - .04f * wave;
            model.rightArm.zRot = -model.leftArm.zRot;
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            var buffers = mc.renderBuffers().bufferSource();
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(look.skin)),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
            if (mode == PreviewBackMode.ELYTRA) {
                // The baked wings already have the standing pose. No world or player is required.
                if (wings == null) wings = new ElytraModel<>(mc.getEntityModels().bakeLayer(ModelLayers.ELYTRA));
                model.copyPropertiesTo(wings);
                pose.translate(0, 0, .125);
                var texture = look.cape == null ? DEFAULT_ELYTRA : look.cape;
                wings.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(texture)),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
            } else if (mode == PreviewBackMode.CAPE && look.cape != null) {
                pose.translate(0, 0, .125);
                pose.mulPose(Axis.XP.rotationDegrees(9 + 3 * wave));
                pose.mulPose(Axis.YP.rotationDegrees(180));
                model.renderCloak(pose, buffers.getBuffer(RenderType.entitySolid(look.cape)),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            }
        } finally {
            pose.popPose();
        }
    }
}
