package industries.angelic.wawelauth.forge1201.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import industries.angelic.wawelauth.api.SkinImageUtil;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;
import industries.angelic.wawelauth.mc1201.ServerProfile;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.client.render.animatedcape.CapeAnimation;
import industries.angelic.wawelauth.wawelcore.image.ApngUtil;
import net.minecraft.Util;
import net.minecraft.network.Connection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class PlayerTextures {
    public interface SkinProcessor {
        NativeImage wawelauth$prepare(NativeImage image);
    }

    private static final AccountTextures local = new AccountTextures();
    private static final Set<ResourceLocation> live = new HashSet<>();

    public interface Appearance {
        void wawelauth$resetTextures();
    }

    private static final Map<UUID, Property> pending = new HashMap<>();

    private PlayerTextures() {}

    public static void release(ResourceLocation location) {
        if (live.remove(location)) Minecraft.getInstance().getTextureManager().release(location);
    }

    public static void refresh(Connection source, UUID id, Property replacement) {
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (connection == null || connection.getConnection() != source) return;
        var player = connection.getPlayerInfo(id);
        if (player == null) return;
        var profile = player.getProfile();
        String issuer = ServerProfile.issuer(profile);
        String original = ServerProfile.original(profile, ServerRuntime.assignedNames(source));
        if (issuer == null || original == null) return;
        pending.put(id, replacement);
        Util.ioPool().execute(() -> {
            boolean accepted = ProviderTextures.accepts(issuer, id, original, replacement);
            mc.execute(() -> {
                if (pending.get(id) != replacement) return;
                pending.remove(id);
                if (!accepted || mc.getConnection() != connection || connection.getPlayerInfo(id) != player) return;
                profile.getProperties().removeAll("textures");
                profile.getProperties().put("textures", replacement);
                ((Appearance) player).wawelauth$resetTextures();
            });
        });
    }

    public static boolean register(GameProfile profile, SkinManager.SkinTextureCallback callback) {
        if (profile.getId() == null || callback == null) return false;
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (connection == null || !mc.isSameThread()) return false;
        var id = profile.getId();
        var player = connection.getPlayerInfo(id);
        if (player == null || player.getProfile() != profile) return false;
        if (connection.getConnection().isMemoryConnection()) {
            var host = WorldAccounts.host(mc);
            if (host != null && host.uuid.equals(id) && host.name.equals(profile.getName()))
                return local.register(host, callback);
        }
        String issuer = ServerProfile.issuer(profile);
        if (issuer == null) return false;
        var properties = profile.getProperties().get("textures");
        if (properties.size() != 1) return true;
        String original = ServerProfile.original(profile, ServerRuntime.assignedNames(connection.getConnection()));
        if (original == null) return true;
        var property = properties.iterator().next();
        Util.ioPool().execute(() -> {
            try {
                for (var asset : ProviderTextures.resolve(issuer, id, original, property)) {
                    try {
                        var data = decode(asset.type(), asset.pixels());
                        mc.execute(() -> {
                            if (connection == mc.getConnection() && connection.getPlayerInfo(id) == player
                                && properties.size() == 1 && properties.iterator().next() == property) {
                                var location = upload(mc, asset.type(), data);
                                if (location == null) return;
                                live.add(location);
                                var texture = new MinecraftProfileTexture(asset.uri().toString(),
                                    asset.slim() ? Map.of("model", "slim") : Map.of());
                                callback.onSkinTextureAvailable(asset.type(), location, texture);
                            }
                        });
                    } catch (Exception failed) {
                        LogUtils.getLogger().debug("Unavailable provider texture of type {}", asset.type());
                    }
                }
            } catch (Exception failed) {
                LogUtils.getLogger().debug("Could not verify provider textures for {}", id);
            }
        });
        return true;
    }

    record Image(byte[] data, CapeAnimation.DecodedGif frames, int[] hdSkin) {}

    static int abgr(int argb) {
        return (argb & 0xff00ff00) | ((argb >> 16) & 255) | ((argb & 255) << 16);
    }

    static Image read(Type type, Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("Missing image");
        try (var stream = Files.newInputStream(path)) {
            int max = 16 * 1024 * 1024;
            byte[] data = stream.readNBytes(max + 1);
            if (data.length > max) throw new IOException("Image exceeds 16 MiB");
            return decode(type, data);
        }
    }

    static Image decode(Type type, byte[] data) throws IOException {
        if (!ProviderTextures.validImage(data, type)) throw new IOException("Unsupported image format or dimensions");
        if (type == Type.CAPE && (GifUtil.isGif(data) || ApngUtil.isAnimated(data))) {
            var frames = CapeAnimation.decodeAnimated(data);
            if (frames == null) throw new IOException("Invalid animated cape");
            return new Image(data, frames, null);
        }
        // Vanilla's HttpTexture only accepts 64-wide skins. Preserve all pixels of larger layouts.
        if (type == Type.SKIN && ByteBuffer.wrap(data).getInt(16) > 64) {
            var image = ImageIO.read(new ByteArrayInputStream(data));
            if (image == null) throw new IOException("Invalid HD skin");
            return new Image(data, null, SkinImageUtil.skinPixels(image, true));
        }
        return new Image(data, null, null);
    }

    static ResourceLocation upload(Minecraft mc, Type type, Image source) {
        if (source.frames() != null)
            return mc.getTextureManager().register("wawelauth/cape", new CapeTexture(source.frames()));
        NativeImage image = null;
        try {
            if (source.hdSkin() != null) {
                int width = ByteBuffer.wrap(source.data()).getInt(16);
                image = new NativeImage(width, width, false);
                for (int y = 0; y < width; y++) {
                    for (int x = 0; x < width; x++) {
                        image.setPixelRGBA(x, y, abgr(source.hdSkin()[y * width + x]));
                    }
                }
            } else image = NativeImage.read(new ByteArrayInputStream(source.data()));
            if (type == Type.SKIN && source.hdSkin() == null) {
                // Use Minecraft's own legacy arm conversion and transparency rules.
                var processor = new HttpTexture(null, "", DefaultPlayerSkin.getDefaultSkin(), true, null);
                image = ((SkinProcessor) processor).wawelauth$prepare(image);
                if (image == null) return null;
            }
            var location = mc.getTextureManager().register("wawelauth/player", new DynamicTexture(image));
            image = null; // TextureManager now owns this image.
            return location;
        } catch (Exception invalid) {
            LogUtils.getLogger().debug("Could not load provider texture of type {}", type);
            return null;
        } finally {
            if (image != null) image.close();
        }
    }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        var textures = Minecraft.getInstance().getTextureManager();
        live.forEach(textures::release);
        live.clear();
        pending.clear();
        local.close();
    }
}
