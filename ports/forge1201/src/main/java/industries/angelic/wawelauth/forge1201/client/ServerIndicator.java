package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import industries.angelic.wawelauth.client.gui.ServerBadge;
import industries.angelic.wawelauth.client.gui.ServerTooltipText;
import industries.angelic.wawelauth.client.gui.StatusColors;
import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.ServerTooltip;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** One advisory discovery per visible saved entry. The picker still verifies its own fresh announcement. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class ServerIndicator {
    private static final ResourceLocation AUTHED = ManagerScreen.icon("textures/authed.png");
    private static final ResourceLocation UNAUTHED = ManagerScreen.icon("textures/unauthed.png");
    private static final ResourceLocation OUTLINE = ManagerScreen.icon("textures/outline.png");
    private static final AccountTextures faces = new AccountTextures();
    private static Hover hover;
    private record Hover(Screen screen, String text, ResourceLocation face) {}

    private final ServerBadge badge = new ServerBadge();
    private String address;
    private ServerProxy route;
    private CompletableFuture<ServerCapabilities> query;
    private ServerTooltip tooltip;
    private ServerBinding binding;
    private AccountSelection selected;
    private long nextRead;

    private void refresh(ServerData server) {
        var current = ((ServerProxy.Entry) server).wawelauth$route();
        if (!server.ip.equals(address) || current != route) {
            address = server.ip;
            route = current;
            String destination = address;
            var proxy = ServerProxy.settings(server);
            query = CompletableFuture.supplyAsync(() -> {
                try {
                    return Discovery.query(destination, proxy).providers();
                } catch (IOException | RuntimeException e) {
                    return ServerCapabilities.unadvertised(System.currentTimeMillis());
                }
            }, Util.ioPool());
            nextRead = 0;
        }
        var saved = ((ServerBinding.Entry) server).wawelauth$getBinding();
        if (binding != saved || Util.getMillis() >= nextRead) {
            binding = saved;
            selected = saved == null ? null : ClientAccounts.selected(server);
            nextRead = Util.getMillis() + 2000;
            tooltip = null;
        }
    }

    public void draw(ServerData server, GuiGraphics g, int x, int y, int w, boolean hovered, int mx, int my) {
        var mc = Minecraft.getInstance();
        if (!(PopupScreen.base(mc.screen) instanceof JoinMultiplayerScreen screen) || ClientAccounts.unavailable()) return;
        hovered &= screen == mc.screen;
        refresh(server);
        badge.layout(x, y, w);
        var caps = query.getNow(null);
        boolean castle = hovered && badge.castle(mx, my);
        if (castle) g.blit(OUTLINE, badge.x, badge.y, 0, 0, 16, 16, 16, 16);
        g.blit(caps != null && caps.isWawelAuthAdvertised() ? AUTHED : UNAUTHED, badge.x, badge.y, 0, 0, 16, 16, 16, 16);
        if (caps == null) badge.spinner(g::fill);
        var store = ClientAccounts.store();
        var status = selected == null ? null : store.manager.getAccountStatus(selected.id);
        boolean shift = Screen.hasShiftDown();
        ResourceLocation face = null;
        if (selected != null) {
            badge.statusSquare(g::fill, status);
            var look = faces.cached(selected.id);
            if (look == null) {
                var account = store.manager.getAccount(selected.id);
                if (account != null) look = faces.look(AccountSelection.row(account, status));
            }
            if (look != null) {
                face = look.skin;
                PlayerFaceRenderer.draw(g, face, badge.headX, badge.headY, ServerBadge.HEAD);
            }
            if (hovered && badge.head(mx, my)) {
                if (shift) g.fill(badge.headX, badge.headY, badge.headX + ServerBadge.HEAD,
                    badge.headY + ServerBadge.HEAD, 0x55FF0000);
                hover = new Hover(screen, ServerTooltipText.head(selected.name, selected.profile, shift), null);
            } else if (hovered && badge.status(mx, my)) hover = new Hover(screen, StatusColors.getLabel(status), null);
        }
        if (!castle) return;
        String provider = selected == null ? null : selected.providerName();
        if (tooltip == null || !tooltip.matches(caps, provider))
            tooltip = new ServerTooltip(caps, provider, store.registry.listProviders());
        String name = selected == null ? null : selected.name;
        if (binding != null && binding.isLauncher(server.ip))
            name = Component.translatable("wawelauth.gui.server_picker.launcher", mc.getUser().getName()).getString();
        String label = ServerTooltipText.format(tooltip, name,
            selected == null ? null : selected.profile, status, caps == null, caps != null && caps.isLocalAuthSupported(),
            shift, (text, width) -> mc.font.width(text) <= width ? text
                : mc.font.plainSubstrByWidth(text, width - mc.font.width("...")) + "...",
            Math.max(60, mx - 22), screen.height);
        hover = new Hover(screen, label, face);
    }

    public boolean click(ServerSelectionList.OnlineServerEntry entry, double x, double y) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof JoinMultiplayerScreen screen) || ClientAccounts.unavailable() || query == null) return false;
        var server = entry.getServerData();
        if (!server.ip.equals(address)) return false;
        if (Screen.hasShiftDown() && badge.head(x, y) && selected != null
            && binding == ((ServerBinding.Entry) server).wawelauth$getBinding()) {
            ((ServerBinding.Entry) server).wawelauth$setBinding(null);
            screen.getServers().save();
            return true;
        }
        if (!badge.castle(x, y)) return false;
        for (var child : screen.children()) {
            if (child instanceof ServerSelectionList list) {
                list.setSelected(entry);
                PopupScreen.showOver(screen, new PickerScreen(screen, server, Screen.hasShiftDown()));
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void close(ScreenEvent.Closing event) {
        if (event.getScreen() instanceof JoinMultiplayerScreen) {
            hover = null;
            faces.close();
        }
    }

    // The scrolling list clips everything drawn inside a row, including normal tooltips.
    @SubscribeEvent
    public static void afterList(ScreenEvent.Render.Post event) {
        var value = hover;
        hover = null;
        if (value == null || value.screen != event.getScreen()) return;
        var g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        String[] lines = value.text.split("\n", -1);
        if (value.face != null) lines[1] = "   " + lines[1];
        var text = Arrays.stream(lines).map(line -> Component.literal(line).getVisualOrderText()).toList();
        int mx = event.getMouseX(), my = event.getMouseY();
        g.renderTooltip(font, text, mx, my);
        if (value.face == null) return;
        int w = text.stream().mapToInt(font::width).max().orElse(0);
        var pos = DefaultTooltipPositioner.INSTANCE.positionTooltip(value.screen.width, value.screen.height,
            mx, my, w, lines.length * 10);
        g.pose().pushPose();
        g.pose().translate(0, 0, 410);
        PlayerFaceRenderer.draw(g, value.face, pos.x(), pos.y() + 12, 8);
        g.pose().popPose();
    }
}
