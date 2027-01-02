package industries.angelic.wawelauth.mc1201.client;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;

/** Only a reference lives in servers.dat. Changing the address invalidates the choice. */
public record ServerBinding(long id, String address, String profile, String issuer, String auth) {
    // The manager can cover a still-live server list. Hidden direct-connect rows can also be saved again.
    private static final Set<Entry> loaded = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    public static void track(Entry entry) {
        loaded.add(entry);
    }

    static void prune(AccountStore store) {
        var game = Minecraft.getInstance();
        game.execute(() -> {
            if (ClientAccounts.store() != store) return;
            try {
                var ids = store.savedAccountIds();
                synchronized (loaded) {
                    for (Entry entry : loaded) {
                        var binding = entry.wawelauth$getBinding();
                        if (binding != null && binding.id >= 0 && !ids.contains(binding.id))
                            entry.wawelauth$setBinding(null);
                    }
                }
                if (!DroppedServer.update(game.gameDirectory, rows -> {
                    boolean changed = false;
                    for (int i = 0; i < rows.size(); i++) changed |= prune(rows.getCompound(i), ids);
                    return changed;
                })) LogUtils.getLogger().warn("Could not save account binding changes");
            } catch (RuntimeException failure) {
                LogUtils.getLogger().warn("Could not clean up server bindings", failure);
            }
        });
    }

    static boolean prune(CompoundTag tag, Set<Long> saved) {
        ServerBinding binding = read(tag);
        if (binding == null || binding.id < 0 || saved.contains(binding.id)) return false;
        tag.remove("wawelOriginalServerIp");
        tag.remove("wawelAccountId");
        tag.remove("wawelProfile");
        tag.remove("wawelIssuer");
        tag.remove("wawelAuthUrl");
        tag.remove("wawelLauncher");
        return true;
    }

    public interface Entry extends ServerProxy.Entry, PluginControls.Entry {
        ServerBinding wawelauth$getBinding();
        void wawelauth$setBinding(ServerBinding binding);
        Local wawelauth$localProvider();
        void wawelauth$localProvider(Local provider);
    }

    /** Vanilla edits the existing row in place before saving. Do not revive old choices on a later edit back. */
    public static void discardRetargeted(Entry entry, String address) {
        var binding = entry.wawelauth$getBinding();
        if (binding != null && !binding.address.equals(address)) entry.wawelauth$setBinding(null);
        var local = entry.wawelauth$localProvider();
        if (local != null && !local.address.equals(address)) entry.wawelauth$localProvider(null);
        var forms = entry.wawelauth$forms();
        if (forms != null && !forms.matches(address)) entry.wawelauth$forms(null);
        var route = entry.wawelauth$route();
        if (route != null && route.forAddress(address) == null) entry.wawelauth$route(null);
    }

    /** Independent of the selected account. Only populated after a verified local provider review. */
    public record Local(String address, String fingerprint) {
        public void write(CompoundTag tag, String currentAddress) {
            if (!address.equals(currentAddress)) return;
            tag.putString("wawelLocalServer", address);
            tag.putString("wawelLocalFingerprint", fingerprint);
        }

        public static Local read(CompoundTag tag, String currentAddress) {
            String fingerprint = tag.getString("wawelLocalFingerprint");
            if (!currentAddress.equals(tag.getString("wawelLocalServer")) || !fingerprint.matches("[a-f0-9]{64}"))
                return null;
            return new Local(currentAddress, fingerprint);
        }
    }

    static ServerBinding of(ServerData server, AccountSelection choice) {
        if (choice == null) return launcher(server.ip);
        return new ServerBinding(choice.id, server.ip, choice.profile.toString(), choice.issuer(),
            choice.auth());
    }

    static ServerBinding launcher(String address) {
        return new ServerBinding(AccountPicker.LAUNCHER, address, "", "", "");
    }

    boolean isLauncher(String currentAddress) {
        return id == AccountPicker.LAUNCHER && address.equals(currentAddress);
    }

    AccountSelection resolve(AccountStore store, ServerData server) {
        if (id < 0) return null;
        return AccountSelection.restore(store, id, server.ip, address, profile, issuer, auth);
    }

    public void write(CompoundTag tag) {
        tag.putString("wawelOriginalServerIp", address);
        if (id == AccountPicker.LAUNCHER) {
            tag.putBoolean("wawelLauncher", true);
            return;
        }
        tag.putLong("wawelAccountId", id);
        tag.putString("wawelProfile", profile);
        tag.putString("wawelIssuer", issuer);
        tag.putString("wawelAuthUrl", auth);
    }

    public static ServerBinding read(CompoundTag tag) {
        if (!tag.contains("wawelAccountId")) {
            return tag.getBoolean("wawelLauncher") ? launcher(tag.getString("wawelOriginalServerIp")) : null;
        }
        if (tag.getLong("wawelAccountId") < 0) return null;
        return new ServerBinding(tag.getLong("wawelAccountId"), tag.getString("wawelOriginalServerIp"),
            tag.getString("wawelProfile"), tag.getString("wawelIssuer"), tag.getString("wawelAuthUrl"));
    }
}
