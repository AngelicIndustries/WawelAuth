package industries.angelic.wawelauth.forge1201.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.authlib.properties.Property;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.PreviewLayout;
import industries.angelic.wawelauth.client.gui.PreviewBackMode;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.ProviderProfiles;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/** Independent of the active world, player, and connection texture lifetime. */
final class ManagerPreview {
    PreviewBackMode mode = PreviewBackMode.CAPE;
    private final Minecraft mc = Minecraft.getInstance();
    private final Map<Long, Look> rows = new HashMap<>();
    private final Set<ResourceLocation> owned = new HashSet<>();
    private final Map<Boolean, PlayerModel<LivingEntity>> models = new HashMap<>();

    private static final class Look {
        ResourceLocation skin, cape;
        boolean slim;

        Look(UUID id) {
            skin = DefaultPlayerSkin.getDefaultSkin(id);
            slim = "slim".equals(DefaultPlayerSkin.getSkinModelName(id));
        }

        void set(Type type, ResourceLocation resource, boolean narrow) {
            if (type == Type.SKIN) {
                skin = resource;
                slim = narrow;
            } else if (type == Type.CAPE) cape = resource;
        }
    }

    void close() {
        rows.clear();
        models.clear();
        owned.forEach(mc.getTextureManager()::release);
        owned.clear();
    }

    private Look look(ClientAccount row, ClientProvider provider) {
        Look cached = rows.get(row.getId());
        if (cached != null) return cached;
        UUID id = row.getProfileUuid();
        Look result = new Look(id == null ? new UUID(0, 0) : id);
        rows.put(row.getId(), result);
        if (id == null || row.getProfileName() == null) return result;
        if (BuiltinProviders.isMojangProvider(provider.getName())) {
            mc.getSkinManager().registerSkins(new GameProfile(id, row.getProfileName()), (type, location, texture) ->
                result.set(type, location, "slim".equals(texture.getMetadata("model"))), true);
        } else if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            local(row.getId(), result, Type.SKIN, row.getLocalSkinPath(), row.getLocalSkinModel() == SkinModel.SLIM);
            local(row.getId(), result, Type.CAPE, row.getLocalCapePath(), false);
        } else {
            Util.ioPool().execute(() -> load(row.getId(), result, provider, id, row.getProfileName()));
        }
        return result;
    }

    private void local(long key, Look look, Type type, String path, boolean slim) {
        if (path == null || path.isBlank()) return;
        Util.ioPool().execute(() -> {
            try {
                Path file = Path.of(path);
                if (!Files.isRegularFile(file)) return;
                try (var input = Files.newInputStream(file)) {
                    byte[] data = input.readNBytes(1048577);
                    if (data.length <= 1048576 && ProviderTextures.validPngHeader(data, type))
                        upload(key, look, type, data, slim);
                }
            } catch (Exception unavailable) {
                // The selected file may only exist on a different machine.
            }
        });
    }

    private void load(long key, Look look, ClientProvider provider, UUID id, String name) {
        try {
            var store = ClientAccounts.store();
            var runtime = store.registry.applyRuntimeOverrides(provider);
            var trusted = ClientAccounts.providers().stream().filter(p -> p.name().equals(provider.getName())
                && p.issuer().equals(ProviderEndpoint.key(
                    runtime.getSessionServerUrl()))).findFirst().orElseThrow();
            var profile = ProviderProfiles.fetch(store.http, runtime, id, true);
            for (var entry : profile.getAsJsonArray("properties")) {
                var prop = entry.getAsJsonObject();
                if (!"textures".equals(prop.get("name").getAsString()) || !prop.has("signature")) continue;
                var property = new Property("textures", prop.get("value").getAsString(), prop.get("signature").getAsString());
                for (var asset : ProviderTextures.resolve(trusted.issuer(), id, name, property)) {
                    try {
                        upload(key, look, asset.type(), asset.pixels(), asset.slim());
                    } catch (Exception unavailable) {
                        // A missing cape must not prevent the skin from rendering.
                    }
                }
                return;
            }
        } catch (Exception unavailable) {
            // Unavailable or unverified profiles keep the game's default skin.
        }
    }

    private void upload(long key, Look look, Type type, byte[] data, boolean slim) {
        mc.execute(() -> {
            if (rows.get(key) != look) return;
            var location = PlayerTextures.upload(mc, type, data);
            if (location != null) {
                owned.add(location);
                look.set(type, location, slim);
            }
        });
    }

    void face(GuiGraphics g, ClientAccount row, ClientProvider provider, int x, int y) {
        PlayerFaceRenderer.draw(g, look(row, provider).skin, x, y, 8);
    }

    void draw(GuiGraphics g, ManagerPanel panel, int mouseX, int mouseY) {
        var look = look(panel.account(), panel.provider());
        var layout = new PreviewLayout(PreviewLayout.View.MANAGER, panel.detailsX, panel.providersY,
            panel.right - panel.detailsX, ManagerPanel.PREVIEW_HEIGHT, mouseX, mouseY);
        var model = models.computeIfAbsent(look.slim, slim -> new PlayerModel<>(mc.getEntityModels()
            .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim));
        g.enableScissor(panel.detailsX, panel.providersY, panel.right, panel.previewBottom);
        g.flush();
        Lighting.setupForFlatItems();
        try {
            render(g, model, look, layout, false);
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
            pose.scale(size, size, -size);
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
            if (mode == PreviewBackMode.CAPE && look.cape != null) {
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
