package industries.angelic.wawelauth.mc1201.client;

import java.io.File;
import java.io.IOException;
import java.util.Optional;
import java.util.function.Consumer;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.client.gui.WorldFace;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker;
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
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.storage.LevelResource;

/** A choice belongs to one save or one creation screen. Only the local connection adopts its identity. */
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

    public static void starting(net.minecraft.server.MinecraftServer game) {
        if (!(game instanceof IntegratedServer server) || ClientAccounts.unavailable()) return;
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

    public static void init(Screen parentScreen, Consumer<Button> add) {
        if (!(parentScreen instanceof CreateWorldScreen screen) || ClientAccounts.unavailable()) return;
        var choice = ((Creation) screen).wawelauth$choice();
        choice.loaded = false;
        var label = Component.translatable("wawelauth.gui.new_world.title");
        add.accept(new Button(0, 0, WorldFace.SIZE, WorldFace.SIZE, label,
            b -> choice.open(screen, screen.getUiState().getName()), text -> text.get()) {
            @Override public void render(GuiGraphics g, int mx, int my, float tick) {
                // Tabs swap widgets without reinitializing the screen. Only follow the name, never the seed.
                visible = false;
                for (var child : screen.children()) {
                    if (child instanceof EditBox field && field.visible
                        && field.getMessage().getContents() instanceof TranslatableContents key
                        && key.getKey().equals("selectWorld.enterName")) {
                        setX(WorldFace.left(field.getX() + field.getWidth()));
                        setY(WorldFace.top(field.getY(), field.getHeight()));
                        visible = true;
                        break;
                    }
                }
                super.render(g, mx, my, tick);
            }

            @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                choice.draw(screen, g, getX(), getY(), isHoveredOrFocused());
            }
        });
    }

    public static void close(Screen parentScreen) {
        if (parentScreen instanceof CreateWorldScreen || parentScreen instanceof SelectWorldScreen)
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
            if (look != null) PlayerFaceRenderer.draw(g, look.skin, x, y, WorldFace.SIZE);
        } else {
            PlayerFaceRenderer.draw(g, faces.launcherSkin(), x, y, WorldFace.SIZE);
        }
        if (hover) {
            boolean shift = Screen.hasShiftDown();
            WorldFace.highlight(g::fill, x, y, WorldFace.SIZE, shift && displayed.canDrop(choice.directory() == null));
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
