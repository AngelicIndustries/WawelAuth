package industries.angelic.wawelauth.forge1201.client;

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
import net.minecraft.client.model.ElytraModel;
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
    private static final ResourceLocation DEFAULT_ELYTRA = new ResourceLocation("textures/entity/elytra.png");
    private ElytraModel<LivingEntity> wings;
    PreviewBackMode mode = PreviewBackMode.CAPE;

    private final Minecraft mc = Minecraft.getInstance();
    private final Map<Long, Look> rows = new HashMap<>();
    private final Set<ResourceLocation> owned = new HashSet<>();
    private final Map<Boolean, PlayerModel<LivingEntity>> models = new HashMap<>();

    private static final class Look {
        ResourceLocation skin, cape;
        byte[] skinBytes, capeBytes;
        boolean slim;
        int pending;
        long waitingUntil;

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

    void cycle() {
        mode = mode.next(true);
    }

    void close() {
        rows.clear();
        models.clear();
        wings = null;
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
            // SkinManager gives no callback for an empty profile or a failed download.
            result.waitingUntil = Util.getMillis() + 10_000;
            mc.getSkinManager().registerSkins(new GameProfile(id, row.getProfileName()), (type, location, texture) ->
                mc.execute(() -> {
                    result.set(type, location, "slim".equals(texture.getMetadata("model")));
                    result.waitingUntil = 0;
                }), true);
        } else if (BuiltinProviders.isOfflineProvider(provider.getName())) {
            local(row.getId(), result, Type.SKIN, row.getLocalSkinPath(), row.getLocalSkinModel() == SkinModel.SLIM);
            local(row.getId(), result, Type.CAPE, row.getLocalCapePath(), false);
        } else {
            loadAsync(result, () -> load(row.getId(), result, provider, id, row.getProfileName()));
        }
        return result;
    }

    private void loadAsync(Look look, Runnable task) {
        look.pending++;
        Util.ioPool().execute(() -> {
            try {
                task.run();
            } finally {
                mc.execute(() -> look.pending--);
            }
        });
    }

    private void local(long key, Look look, Type type, String path, boolean slim) {
        if (path == null || path.isBlank()) return;
        loadAsync(look, () -> {
            try {
                upload(key, look, type, PlayerTextures.read(type, Path.of(path)), slim);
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
                        upload(key, look, asset.type(), PlayerTextures.decode(asset.type(), asset.pixels()), asset.slim());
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

    private void upload(long key, Look look, Type type, PlayerTextures.Image data, boolean slim) {
        mc.execute(() -> {
            if (rows.get(key) != look) return;
            var location = PlayerTextures.upload(mc, type, data);
            if (location != null) {
                owned.add(location);
                if (type == Type.SKIN) look.skinBytes = data.data();
                else look.capeBytes = data.data();
                look.set(type, location, slim);
            }
        });
    }

    void face(GuiGraphics g, ClientAccount row, ClientProvider provider, int x, int y) {
        PlayerFaceRenderer.draw(g, look(row, provider).skin, x, y, 8);
    }

    byte[] source(ManagerPanel panel, boolean skin) {
        var row = rows.get(panel.accountId());
        return row == null ? null : skin ? row.skinBytes : row.capeBytes;
    }

    void draw(GuiGraphics g, ManagerPanel panel, int mouseX, int mouseY) {
        draw(g, panel, PreviewLayout.View.MANAGER, panel.detailsX, panel.providersY, panel.right - panel.detailsX,
            ManagerPanel.PREVIEW_HEIGHT, mouseX, mouseY, null, null, false);
        Look selected = rows.get(panel.account().getId());
        if (selected.pending > 0 || Util.getMillis() < selected.waitingUntil) panel.drawSpinner(g::fill);
    }

    void draw(GuiGraphics g, ManagerPanel panel, PreviewLayout.View view, int x, int y, int width, int height,
              int mouseX, int mouseY, ResourceLocation skin, ResourceLocation cape, boolean slimModel) {
        var base = panel.account() == null ? new Look(new UUID(0, 0)) : look(panel.account(), panel.provider());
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
