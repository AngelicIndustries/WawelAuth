package industries.angelic.wawelauth.forge1201.client;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.ProviderProfiles;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.resources.ResourceLocation;

/** The manager, world list and local player use the same provider checks and offline files.
 * Each owner releases its own textures and discards outstanding loads on close. */
final class AccountTextures {
    private final Minecraft mc = Minecraft.getInstance();
    private final Map<Long, Look> rows = new HashMap<>();
    private Look launcher;
    private final Set<ResourceLocation> owned = new HashSet<>();

    static final class Look {
        ResourceLocation skin, cape;
        byte[] skinBytes, capeBytes;
        SkinManager.SkinTextureCallback listener;
        boolean slim;
        int pending;
        long waitingUntil;

        Look(UUID id) {
            skin = DefaultPlayerSkin.getDefaultSkin(id);
            slim = "slim".equals(DefaultPlayerSkin.getSkinModelName(id));
        }

        void publish(Type type, ResourceLocation location, boolean narrow) {
            if (listener != null) listener.onSkinTextureAvailable(type, location,
                new MinecraftProfileTexture(location.toString(), narrow ? Map.of("model", "slim") : Map.of()));
        }

        void set(Type type, ResourceLocation resource, boolean narrow) {
            if (type == Type.SKIN) {
                skin = resource;
                slim = narrow;
            } else if (type == Type.CAPE) cape = resource;
        }
    }

    void close() {
        launcher = null;
        rows.clear();
        owned.forEach(mc.getTextureManager()::release);
        owned.clear();
    }

    ResourceLocation launcherSkin() {
        if (launcher == null) {
            var user = mc.getUser();
            launcher = new Look(user.getProfileId());
            registerVanilla(launcher, user.getGameProfile());
        }
        return launcher.skin;
    }

    private void registerVanilla(Look result, GameProfile profile) {
        // SkinManager gives no callback for an empty profile or a failed download.
        result.waitingUntil = Util.getMillis() + 10_000;
        mc.getSkinManager().registerSkins(profile, (type, location, texture) -> mc.execute(() -> {
            result.set(type, location, "slim".equals(texture.getMetadata("model")));
            result.waitingUntil = 0;
        }), true);
    }

    Look cached(long id) {
        return rows.get(id);
    }

    Look look(Row row) {
        var cached = rows.get(row.id);
        if (cached != null) return cached;
        var store = ClientAccounts.store();
        var account = store.manager.getAccount(row.id);
        var provider = store.registry.getProvider(row.provider);
        if (provider == null || !row.sameIdentity(AccountSelection.row(account, null))) return null;
        return look(account, provider);
    }

    boolean register(Row row, SkinManager.SkinTextureCallback callback) {
        if (BuiltinProviders.isMojangProvider(row.provider)) return false;
        var look = look(row);
        if (look != null) {
            look.listener = callback;
            if (look.skinBytes != null) look.publish(Type.SKIN, look.skin, look.slim);
            if (look.capeBytes != null) look.publish(Type.CAPE, look.cape, false);
        }
        return true;
    }

    Look look(ClientAccount row, ClientProvider provider) {
        Look cached = rows.get(row.getId());
        if (cached != null) return cached;
        UUID id = row.getProfileUuid();
        Look result = new Look(id == null ? new UUID(0, 0) : id);
        rows.put(row.getId(), result);
        if (id == null || row.getProfileName() == null) return result;
        if (BuiltinProviders.isMojangProvider(provider.getName())) {
            registerVanilla(result, new GameProfile(id, row.getProfileName()));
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
                look.publish(type, location, slim);
            }
        });
    }
}
