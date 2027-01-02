package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.client.gui.AccountToast;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Draw once above the foreground screen or in the HUD when no screen is open. */
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class ToastRenderer implements AccountToast.Canvas {
    private static ToastRenderer active;
    private final AccountToast toast;
    private final AccountTextures faces = new AccountTextures();
    private GuiGraphics graphics;

    private ToastRenderer(AccountToast toast) { this.toast = toast; }

    @SubscribeEvent
    public static void screen(ScreenEvent.Render.Post event) {
        if (event.getScreen() == Minecraft.getInstance().screen)
            draw(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        if (Minecraft.getInstance().screen == null) draw(event.getGuiGraphics(), -1, -1);
    }

    private static void draw(GuiGraphics g, int x, int y) {
        var mc = Minecraft.getInstance();
        var toast = AccountToast.frame(Util.getMillis(), g.guiWidth(), x, y, mc.font::width);
        if (active != null && active.toast != toast) {
            active.faces.close();
            active = null;
        }
        if (toast == null) return;
        if (active == null) active = new ToastRenderer(toast);
        active.graphics = g;
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 500);
            toast.draw(active);
        } finally {
            g.pose().popPose();
            active.graphics = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        var mc = Minecraft.getInstance();
        if (event.getButton() != 0 || mc.screen != event.getScreen() || ClientAccounts.unavailable()) return;
        var toast = AccountToast.click((int) event.getMouseX(), (int) event.getMouseY());
        if (toast == null) return;
        event.setCanceled(true);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        var base = PopupScreen.base(mc.screen);
        if (base instanceof ManagerScreen manager) manager.reopen(toast.provider.getName(), toast.accountId);
        else mc.setScreen(new ManagerScreen(base, toast.provider.getName(), toast.accountId));
    }

    @Override public void frame(int x, int y, int offset, int width) {
        graphics.blit(Toast.TEXTURE, x, y, offset, 0, width, AccountToast.HEIGHT);
    }

    @Override public void tint(int x, int y, int right, int bottom, int color) {
        graphics.fill(x, y, right, bottom, color);
    }

    @Override public void text(String label, int x, int y, int color) {
        graphics.drawString(Minecraft.getInstance().font, label, x, y, color, false);
    }

    @Override public void face(int x, int y, int size) {
        var look = faces.cached(toast.accountId);
        if (look == null) {
            var account = ClientAccounts.store().manager.getAccount(toast.accountId);
            if (account == null || !toast.profileId.equals(account.getProfileUuid())
                || !toast.provider.getName().equals(account.getProviderName())) return;
            look = faces.look(account, toast.provider);
        }
        PlayerFaceRenderer.draw(graphics, look.skin, x, y, size);
    }
}
