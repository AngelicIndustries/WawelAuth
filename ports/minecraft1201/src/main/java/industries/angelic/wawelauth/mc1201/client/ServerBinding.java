package industries.angelic.wawelauth.mc1201.client;

import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;

/** Only a reference lives in servers.dat. Changing the address invalidates the choice. */
public record ServerBinding(long id, String address, String profile, String issuer, String auth) {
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
