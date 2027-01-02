package industries.angelic.wawelauth.mc1201.client;

import net.minecraft.client.gui.screens.Screen;
import industries.angelic.wawelauth.client.gui.AccountToast;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Draw once above the foreground screen or in the HUD when no screen is open. */
public final class ToastRenderer implements AccountToast.Canvas {
    private static ToastRenderer active;
    private final AccountToast toast;
    private final AccountTextures faces = new AccountTextures();
    private GuiGraphics graphics;

    private ToastRenderer(AccountToast toast) { this.toast = toast; }

    public static void screen(Screen screen, GuiGraphics g, int x, int y) {
        if (screen == Minecraft.getInstance().screen)
            draw(g, x, y);
    }

    public static void hud(GuiGraphics g) {
        if (Minecraft.getInstance().screen == null) draw(g, -1, -1);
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

    public static boolean click(Screen screen, double x, double y, int button) {
        var mc = Minecraft.getInstance();
        if (button != 0 || mc.screen != screen || ClientAccounts.unavailable()) return false;
        var toast = AccountToast.click((int) x, (int) y);
        if (toast == null) return false;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        var base = PopupScreen.base(mc.screen);
        if (base instanceof ManagerScreen manager) manager.reopen(toast.provider.getName(), toast.accountId);
        else mc.setScreen(new ManagerScreen(base, toast.provider.getName(), toast.accountId));
        return true;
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
