package industries.angelic.wawelauth.forge1201.client;

import java.io.File;
import java.io.IOException;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.gui.ConfirmPopup;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.LocalProviderReferences;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** Server deletion and provider deletion are always two separate decisions. */
public final class OrphanProvider {
    private OrphanProvider() {}

    static void remember(Screen parent, ServerData server, String fingerprint) {
        if (fingerprint == null || server.isLan() || !(parent instanceof JoinMultiplayerScreen screen)) return;
        var entry = (ServerBinding.Entry) server;
        var local = new ServerBinding.Local(server.ip, fingerprint);
        if (local.equals(entry.wawelauth$localProvider())) return;
        var list = screen.getServers();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == server) {
                entry.wawelauth$localProvider(local);
                list.save();
                return;
            }
        }
    }

    private static void collect(LocalProviderReferences references, ServerData server, AccountStore store) {
        var entry = (ServerBinding.Entry) server;
        var binding = entry.wawelauth$getBinding();
        var account = binding == null ? null : binding.resolve(store, server);
        var local = entry.wawelauth$localProvider();
        references.add(account == null ? null : account.providerName(),
            local != null && local.address().equals(server.ip) ? local.fingerprint() : null);
    }

    private static ClientProvider candidate(JoinMultiplayerScreen screen, AccountStore store,
                                             LocalProviderReferences removed) throws IOException {
        var live = new LocalProviderReferences();
        var list = screen.getServers();
        for (int i = 0; i < list.size(); i++) collect(live, list.get(i), store);
        var providers = store.registry.listProviders();
        if (live.candidate(providers, removed) == null) return null;

        // Vanilla save() logs errors instead of throwing. Check the persisted list too, including hidden entries.
        var data = NbtIo.read(new File(Minecraft.getInstance().gameDirectory, "servers.dat"));
        if (data == null || !data.contains("servers", Tag.TAG_LIST)) return null;
        var persisted = data.getList("servers", Tag.TAG_COMPOUND);
        for (int i = 0; i < persisted.size(); i++) collect(live, ServerData.read(persisted.getCompound(i)), store);
        return live.candidate(providers, removed);
    }

    public static void deleted(JoinMultiplayerScreen screen, ServerData server) {
        var store = ClientAccounts.store();
        if (store == null || Minecraft.getInstance().screen != screen) return;
        try {
            var removed = new LocalProviderReferences();
            collect(removed, server, store);
            var provider = candidate(screen, store, removed);
            if (provider == null) return;
            var editor = new ProviderForms(store.registry, () -> ClientAccounts.store().registry).edit(provider);
            confirm(screen, provider, () -> {
                try {
                    if (ClientAccounts.store() != store) return;
                    var current = candidate(screen, store, removed);
                    if (current != null && provider.getName().equals(current.getName())) editor.remove();
                } catch (IOException | RuntimeException failure) {
                    LogUtils.getLogger().warn("Could not remove local provider", failure);
                }
            });
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Could not check local provider references", failure);
        }
    }

    static void confirm(Screen parent, ClientProvider provider, Runnable remove) {
        PopupScreen.showOver(parent, new ConfirmScreen(parent, ConfirmPopup.removeProvider(provider.getName()),
            choice -> { if (choice == 1) remove.run(); }));
    }
}
