package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.util.List;
import java.util.function.LongConsumer;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.wawelclient.AccountLogins;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.ClientSettings;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;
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

    private ClientAccounts() {}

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

    static AccountPicker picker(long selected, List<TrustedProvider> accepted) {
        return AccountSelection.picker(store, selected, accepted);
    }

    static AccountSelection choose(AccountPicker picker, AccountPicker.Row row, long current, boolean login) {
        return AccountSelection.choose(store, picker, row, current, login);
    }

    static void select(ServerData server, AccountSelection choice) {
        ((ServerBinding.Entry) server).wawelauth$setBinding(choice == null ? null : ServerBinding.of(server, choice));
    }

    static AccountSelection selected(ServerData server) {
        if (server == null || server.isLan()) return null;
        var binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
        return binding == null ? null : binding.resolve(store, server);
    }

    public static void join(ClientAccount account, String hash) throws IOException {
        account.selection.join(store, hash);
    }

    static boolean missing(ServerData server) {
        return server != null && !server.isLan() && ((ServerBinding.Entry) server).wawelauth$getBinding() != null
            && selected(server) == null;
    }

    public static boolean confirmLauncher(Screen parent, Minecraft game, ServerAddress address, ServerData server,
                                           boolean quickPlay) {
        if (!missing(server)) return false;
        game.setScreen(new LauncherWarning(parent, () -> {
            select(server, null);
            if (parent instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen list)
                list.getServers().save();
            ConnectScreen.startConnecting(parent, game, address, server, quickPlay);
        }));
        return true;
    }

    public static ClientAccount attach(AccountConnection connection, ServerData server) {
        var choice = selected(server);
        if (choice == null && server != null && !server.isLan() && ((ServerBinding.Entry) server).wawelauth$getBinding() != null) throw new IllegalStateException("Account no longer available");
        var account = choice == null ? null : new ClientAccount(choice);
        connection.wawelauth$bind(account);
        return account;
    }

    public static AccountConnection playing(Minecraft minecraft) {
        var listener = minecraft.getConnection();
        return listener == null ? null : (AccountConnection) listener.getConnection();
    }

    static AccountLogins logins(TrustedProvider provider) {
        return new AccountLogins(store, provider, net.minecraft.Util.ioPool());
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
                () -> Minecraft.getInstance().setScreen(parent),
                Component.literal("Wawel Auth"),
                Component.translatable("wawelauth.gui.login.error.provider_changed")));
            return;
        }
        var game = Minecraft.getInstance();
        if (service.device() != null) game.setScreen(new BrowserSignInScreen(parent, provider, service, result));
        else {
            var form = new SignInScreen(parent, provider.name(), provider.apiRoot(), username, service, result);
            game.setScreen(form);
            if (registered) form.message("wawelauth.gui.login.status.after_register",
                industries.angelic.wawelauth.client.auth.AccountForm.Tone.SUCCESS);
        }
    }
}
