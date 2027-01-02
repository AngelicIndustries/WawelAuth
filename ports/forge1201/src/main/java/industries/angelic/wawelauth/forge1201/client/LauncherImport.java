package industries.angelic.wawelauth.forge1201.client;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.gui.LauncherImportPrompt;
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

/** Optional subscriber. Minecraft keeps the session and WA stores a reference to its profile. */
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
        if (existing != null) {
            if (existing.launcherOnly() || existing.getStatus() != AccountStatus.EXPIRED) {
                follow(parent, store, profile, destination, false);
            }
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
                follow(parent, store, profile, destination, true);
            }
        }));
    }

    private static void follow(Screen parent, AccountStore store, LauncherImportProfile profile,
                               TrustedProvider destination, boolean notify) {
        if (store != ClientAccounts.store()) return;
        try {
            var selected = profile.accept(store, destination);
            if (selected != null) {
                ClientAccounts.follow(selected);
                if (notify) LauncherImportPrompt.imported(profile, store.registry.getProvider(profile.getProviderName()), selected.id);
                return;
            }
        } catch (RuntimeException failure) {
            LogUtils.getLogger().warn("Cannot save launcher profile ({})", failure.getClass().getSimpleName());
        }
        Minecraft.getInstance().setScreen(new AlertScreen(() -> Minecraft.getInstance().setScreen(parent),
            Component.literal("Wawel Auth"), Component.translatable("wawelauth.gui.launcher_import.mismatch")));
    }
}
