package industries.angelic.wawelauth.forge1201.client;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.gui.LauncherImportPrompt;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.LauncherImportProfile;
import industries.angelic.wawelauth.wawelclient.LauncherProvider;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Optional subscriber. The launcher supplies only the public profile; WA owns its own provider sign-in. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class LauncherImport {
    private static boolean checked;

    private LauncherImport() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (checked || event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof TitleScreen title) || mc.getOverlay() != null) return;
        checked = true;
        var store = ClientAccounts.store();
        var user = mc.getUser();
        if (store == null || user.getType() == User.Type.LEGACY || user.getProfileId() == null) return;
        try {
            String provider = LauncherProvider.forDisplay(store.registry.listProviders(), LauncherProvider.overrideHost());
            if (provider == null) return;
            inspect(title, store, new LauncherImportProfile(provider, user.getProfileId(), user.getName()));
        } catch (RuntimeException failure) {
            LogUtils.getLogger().warn("Unable to check launcher profile ({})", failure.getClass().getSimpleName());
        }
    }

    static void inspect(Screen parent, AccountStore store, LauncherImportProfile profile) {
        var destination = profile.destination(store);
        if (destination == null) return;
        var existing = profile.existing(store);
        if (existing != null && existing.getStatus() != AccountStatus.EXPIRED) {
            long id = existing.getId();
            follow(store, profile, destination, id);
            // Keep renewal in the same per-account path as a manual refresh.
            if (existing.ownsSession()) store.manager.refreshAccount(id);
            return;
        }
        if (profile.suppressed(store.dataDir)) return;
        var prompt = LauncherImportPrompt.question(profile, store.registry.getProvider(profile.getProviderName()));
        PopupScreen.showOver(parent, new ConfirmScreen(parent, prompt, choice -> {
            if (store != ClientAccounts.store() || !destination.sameEndpoints(profile.destination(store))) return;
            if (choice == 2) {
                try {
                    profile.suppress(store.dataDir);
                } catch (RuntimeException failure) {
                    LogUtils.getLogger().warn("Cannot save launcher profile preference ({})", failure.getClass().getSimpleName());
                }
            } else if (choice == 1) {
                ClientAccounts.openLogin(parent, destination, profile.getUsername(), id -> {
                    if (follow(store, profile, destination, id)) {
                        PopupScreen.returnTo(parent);
                        LauncherImportPrompt.imported(profile, store.registry.getProvider(profile.getProviderName()), id);
                    } else {
                        Minecraft.getInstance().setScreen(new AlertScreen(() -> Minecraft.getInstance().setScreen(parent),
                            Component.literal("Wawel Auth"), Component.translatable("wawelauth.gui.launcher_import.mismatch")));
                    }
                });
            }
        }));
    }

    private static boolean follow(AccountStore store, LauncherImportProfile profile, TrustedProvider destination, long id) {
        if (store != ClientAccounts.store()) return false;
        AccountSelection selection = profile.selection(store, destination, id);
        if (selection == null) return false;
        ClientAccounts.follow(selection);
        return true;
    }
}
