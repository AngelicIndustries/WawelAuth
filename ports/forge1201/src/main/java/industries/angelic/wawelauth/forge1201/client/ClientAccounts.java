package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.util.List;
import java.util.function.LongConsumer;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.ClientSettings;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;

/** Maps multiplayer entries and connections to the shared WA account service. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientAccounts {
    // ConnectScreen can install the handshake listener before Netty calls channelActive.
    public interface AccountConnection {
        void wawelauth$bind(ClientAccount account);
        ClientAccount wawelauth$account();
        void wawelauth$assign(User user);
        User wawelauth$user();
    }

    private static volatile AccountStore store;
    private static volatile AccountSelection defaultProfile;

    static void follow(AccountSelection profile) {
        defaultProfile = profile;
    }

    static industries.angelic.wawelauth.wawelclient.data.ClientAccount singleplayerDefault() {
        var current = defaultProfile;
        if (current == null || store == null) return null;
        var row = store.manager.getAccount(current.id);
        if (row == null || !current.profile.equals(row.getProfileUuid()) || !current.providerName().equals(row.getProviderName())
            || row.getStatus() == AccountStatus.EXPIRED) return null;
        var resolved = AccountSelection.resolve(store, row);
        if (resolved == null || !current.issuer().equals(resolved.issuer()) || !current.auth().equals(resolved.auth())) return null;
        return row;
    }

    private ClientAccounts() {}

    public static boolean remoteNames() {
        var listener = Minecraft.getInstance().getConnection();
        return listener != null && !listener.getConnection().isMemoryConnection()
            && ServerRuntime.assignedNames(listener.getConnection());
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        try {
            var directory = FMLPaths.CONFIGDIR.get().resolve("wawelauth").toFile();
            var settings = new ClientSettings(directory);
            ModList.get().getModContainerById("wawelauth").orElseThrow().registerExtensionPoint(ConfigScreenFactory.class,
                () -> new ConfigScreenFactory(parent -> new SettingsScreen(parent, settings)));
            var logger = LogUtils.getLogger();
            ClientPlatform.install(I18n::get, message -> {
                if (settings.debug()) logger.info("DEBUG: {}", message);
            });
            ClientPlatform.configure(settings::restrictions);
            var opened = AccountStore.open(directory, settings.edit(), ignored -> {});
            Runtime.getRuntime().addShutdownHook(new Thread(opened::close, "WawelAuth-CloseAccounts"));
            store = opened;
        } catch (RuntimeException | LinkageError failure) {
            LogUtils.getLogger().warn("Cannot open Wawel Auth account store ({})", failure.getClass().getSimpleName());
        }
    }

    static AccountStore store() { return store; }

    static boolean unavailable() {
        return store == null;
    }

    static List<TrustedProvider> providers() {
        return unavailable() ? List.of() : TrustedProvider.configured(store.registry);
    }

    static long bindingId(ServerData server) {
        var binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
        if (binding == null) return AccountPicker.UNBOUND;
        if (binding.isLauncher(server.ip)) return AccountPicker.LAUNCHER;
        var choice = binding.resolve(store, server);
        return choice != null && available(choice) ? binding.id() : AccountPicker.UNBOUND;
    }

    static boolean available(AccountSelection choice) {
        return !choice.launcherOnly || matchesLauncher(choice, defaultProfile, Minecraft.getInstance().getUser());
    }

    static AccountSelection selected(ServerData server) {
        if (server == null) return null;
        var binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
        return binding == null ? null : binding.resolve(store, server);
    }

    public static void join(ClientAccount account, String hash) throws IOException {
        account.selection.join(store, hash);
    }

    static boolean missing(ServerData server) {
        return server != null && ((ServerBinding.Entry) server).wawelauth$getBinding() != null
            && !AccountPicker.isBound(bindingId(server));
    }

    public static boolean promptForAccount(Screen parent, Minecraft game, ServerAddress address, ServerData server,
                                           boolean quickPlay) {
        if (server == null || AccountPicker.isBound(bindingId(server))) return false;
        PopupScreen.showOver(parent, new PickerScreen(parent, server,
            () -> ConnectScreen.startConnecting(parent, game, address, server, quickPlay)));
        return true;
    }

    public static ClientAccount attach(AccountConnection connection, ServerData server, User launcher) {
        var choice = selected(server);
        if (server != null && choice == null) {
            var binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
            if (binding != null && !binding.isLauncher(server.ip)) throw new IllegalStateException("Account no longer available");
        }
        boolean nativeSession = choice != null && choice.launcherOnly;
        if (nativeSession && !matchesLauncher(choice, defaultProfile, launcher)) {
            throw new IllegalStateException("Launcher profile no longer available");
        }
        var account = choice == null ? null : new ClientAccount(choice, launcher, nativeSession);
        // A matching import leaves login and the playing user with Minecraft.
        connection.wawelauth$bind(nativeSession ? null : account);
        return account;
    }

    public static AccountConnection playing(Minecraft minecraft) {
        var listener = minecraft.getConnection();
        return listener == null ? null : (AccountConnection) listener.getConnection();
    }

    static boolean matchesLauncher(AccountSelection choice, AccountSelection imported, User launcher) {
        return imported != null && launcher != null && launcher.getType() != User.Type.LEGACY
            && choice.id == imported.id && choice.profile.equals(imported.profile)
            && choice.profile.equals(launcher.getProfileId()) && choice.name.equals(launcher.getName())
            && choice.providerName().equals(imported.providerName()) && choice.auth().equals(imported.auth())
            && choice.issuer().equals(imported.issuer());
    }

    static AccountLogins logins(TrustedProvider provider) {
        return new AccountLogins(store, provider, net.minecraft.Util.ioPool(), net.minecraft.Util.getPlatform()::openUri);
    }

    static void openLogin(Screen parent, TrustedProvider provider, String username, LongConsumer result) {
        openLogin(parent, provider, username, result, false);
    }

    static void openLogin(Screen parent, TrustedProvider provider, String username, LongConsumer result, boolean registered) {
        AccountLogins service;
        try {
            service = logins(provider);
        } catch (IllegalArgumentException changed) {
            Minecraft.getInstance().setScreen(new AlertScreen(
                () -> PopupScreen.returnTo(parent),
                Component.literal("Wawel Auth"),
                Component.translatable("wawelauth.gui.login.error.provider_changed")));
            return;
        }
        PopupScreen.showOver(parent, new SignInScreen(parent, provider.name(), provider, username, service, result, registered));
    }
}
