package industries.angelic.wawelauth.forge1201.client;

import java.io.File;
import java.io.IOException;
import java.util.Optional;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.LauncherProvider;
import industries.angelic.wawelauth.wawelclient.WorldAccountResolver.Pick;
import industries.angelic.wawelauth.wawelclient.WorldChoice;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** A choice belongs to one save or one creation screen. Only the local connection adopts its identity. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class WorldAccounts {
    public interface Creation {
        WorldAccounts wawelauth$choice();
    }

    private static final AccountTextures faces = new AccountTextures();
    private final WorldChoice choice;
    private Pick displayed;
    private boolean loaded;

    public WorldAccounts(File directory) {
        choice = new WorldChoice(directory);
    }

    public static boolean available() { return !ClientAccounts.unavailable(); }

    public void created(File world) {
        if (available()) choice.created(world, ClientAccounts.store().manager);
    }

    // e4mc looks up isSingleplayerOwner using the profile's exact runtime class.
    // Keep the host's account on the server and pass an ordinary GameProfile to other mods.
    public interface Owner {
        void wawelauth$owner(Row row);
        Row wawelauth$owner();
    }

    static Row host(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server == null ? null : ((Owner) server).wawelauth$owner();
    }

    static Row launcher() {
        var user = Minecraft.getInstance().getUser();
        var owner = ClientAccounts.unavailable() ? null
            : LauncherProvider.forDisplay(ClientAccounts.store().registry.listProviders(), LauncherProvider.overrideHost());
        return Row.launcher(user.getName(), user.getProfileId(), owner);
    }

    private static Pick resolve(WorldChoice choice) {
        return ClientAccounts.store().worlds.resolve(choice, WorldAccounts::launcher, ClientAccounts::singleplayerDefault);
    }

    @SubscribeEvent
    public static void starting(ServerAboutToStartEvent event) {
        if (!(event.getServer() instanceof IntegratedServer server) || ClientAccounts.unavailable()) return;
        var row = resolve(new WorldChoice(server.getWorldPath(LevelResource.ROOT).toFile())).owner();
        if (row != null) {
            server.setSingleplayerProfile(new GameProfile(row.uuid, row.name));
            ((Owner) server).wawelauth$owner(row);
        }
    }

    public static boolean prepareLan(IntegratedServer server) {
        var store = ClientAccounts.store();
        if (store == null) return false;
        try {
            var world = server.getWorldPath(LevelResource.ROOT).toFile();
            var accepted = LanProviders.accepted(world, store.registry);
            var owner = ((Owner) server).wawelauth$owner();
            String session = owner == null || BuiltinProviders.isMojangProvider(owner.provider) ? null
                : ClientAccounts.providers().stream().filter(p -> p.name().equals(owner.provider))
                    .map(p -> p.issuer()).findFirst().orElse(null);
            ServerRuntime.openLan(server, session, LanProviders.toFallbacks(accepted), LanProviders.letsOthersIn(world));
            return true;
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("Cannot prepare Wawel Auth LAN access", e);
            return false;
        }
    }

    public static void attach(Minecraft mc, Connection connection) {
        if (!connection.isMemoryConnection()) return;
        var host = host(mc);
        if (host == null) return;
        var identity = new User(host.name, host.uuid.toString(), "", Optional.empty(), Optional.empty(), User.Type.MOJANG);
        ((ClientAccounts.AccountConnection) connection).wawelauth$assign(identity);
    }

    @SubscribeEvent
    public static void init(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen) || ClientAccounts.unavailable()) return;
        var choice = ((Creation) screen).wawelauth$choice();
        choice.loaded = false;
        var label = Component.translatable("wawelauth.gui.new_world.title");
        event.addListener(Button.builder(label, b -> choice.open(screen, screen.getUiState().getName()))
            .bounds(screen.width - 25, 30, 20, 20).build(builder -> new Button(builder) {
                @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                    choice.draw(screen, g, getX(), getY(), isHoveredOrFocused());
                }
            }));
    }

    @SubscribeEvent
    public static void close(ScreenEvent.Closing event) {
        if (event.getScreen() instanceof CreateWorldScreen || event.getScreen() instanceof SelectWorldScreen)
            faces.close();
    }

    public void draw(Screen screen, GuiGraphics g, int x, int y, boolean hover) {
        // The list keeps rendering under the picker. Read a changed binding once it is visible again.
        if (Minecraft.getInstance().screen instanceof PopupScreen) {
            loaded = false;
            hover = false;
        } else if (!loaded) {
            displayed = resolve(choice);
            loaded = true;
        }
        if (displayed != null && displayed.row.id != AccountPicker.LAUNCHER) {
            var look = faces.look(displayed.row);
            if (look != null) PlayerFaceRenderer.draw(g, look.skin, x + 2, y + 2, 16);
        } else {
            PlayerFaceRenderer.draw(g, faces.launcherSkin(), x + 2, y + 2, 16);
        }
        if (hover) {
            g.renderOutline(x, y, 20, 20, 0xFF94E4D3);
            boolean shift = Screen.hasShiftDown();
            if (shift && displayed.canDrop(choice.directory() == null)) g.fill(x, y, x + 20, y + 20, 0x55FF0000);
            screen.setTooltipForNextRenderPass(displayed.tooltip(choice.directory() == null, shift).stream()
                .map(line -> Component.literal(line).getVisualOrderText()).toList());
        }
    }

    public void open(Screen screen, String name) {
        loaded = false;
        if (Screen.hasShiftDown()) ClientAccounts.store().worlds.drop(choice, displayed);
        else PopupScreen.showOver(screen, new WorldPicker(screen, choice, name));
    }
}
