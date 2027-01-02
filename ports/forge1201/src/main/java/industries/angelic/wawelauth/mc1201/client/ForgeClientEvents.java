package industries.angelic.wawelauth.mc1201.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class ForgeClientEvents {
    @SubscribeEvent
    public static void starting(ServerAboutToStartEvent event) {
        WorldAccounts.starting(event.getServer());
    }

    @SubscribeEvent
    public static void init(ScreenEvent.Init.Post event) {
        ClientEvents.init(event.getScreen(), event::addListener);
    }

    @SubscribeEvent
    public static void close(ScreenEvent.Closing event) {
        ClientEvents.close(event.getScreen());
    }

    @SubscribeEvent
    public static void opening(ScreenEvent.Opening event) {
        var next = PluginControls.opening(event.getNewScreen());
        if (next != event.getNewScreen()) event.setNewScreen(next);
    }

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        ClientEvents.render(event.getScreen(), event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        ToastRenderer.hud(event.getGuiGraphics());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (ClientEvents.click(event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton()))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void paste(ScreenEvent.KeyPressed.Post event) {
        if (ServerDropScreen.paste(event.getScreen(), event.getKeyCode())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        PluginControls.login(event.getPlayer().connection);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientEvents.disconnect(event.getConnection());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void system(ClientChatReceivedEvent.System event) {
        if (PluginControls.system(event.getMessage(), event.isOverlay())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) ClientEvents.tick(Minecraft.getInstance());
    }
}
