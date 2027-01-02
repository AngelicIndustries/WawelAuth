package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import industries.angelic.wawelauth.api.WawelFaceRendererClient;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.wawelclient.WawelClient;

public final class LegacyToastRenderer implements AccountToast.Canvas {

    private static final ResourceLocation FRAME = new ResourceLocation(
        "textures/gui/achievement/achievement_background.png");
    private static final Gui GUI = new Gui();
    private AccountToast toast;

    public static boolean click(int displayX, int displayY) {
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution resolution = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int mouseX = displayX * resolution.getScaledWidth() / mc.displayWidth;
        int mouseY = resolution.getScaledHeight() - displayY * resolution.getScaledHeight() / mc.displayHeight - 1;
        AccountToast toast = AccountToast.click(mouseX, mouseY);
        if (toast == null) return false;
        // The same click sound as a button
        mc.getSoundHandler()
            .playSound(PositionedSoundRecord.func_147674_a(new ResourceLocation("gui.button.press"), 1.0F));
        AccountNavigator.openForProvider(toast.provider.getName(), toast.accountId);
        return true;
    }

    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen == null && mc.theWorld == null) return;
        ScaledResolution resolution = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int x = Mouse.isGrabbed() ? -1 : Mouse.getX() * resolution.getScaledWidth() / mc.displayWidth;
        int y = resolution.getScaledHeight() - Mouse.getY() * resolution.getScaledHeight() / mc.displayHeight - 1;
        toast = AccountToast
            .frame(Minecraft.getSystemTime(), resolution.getScaledWidth(), x, y, mc.fontRenderer::getStringWidth);
        if (toast == null) return;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(
            0.0D,
            resolution.getScaledWidth_double(),
            resolution.getScaledHeight_double(),
            0.0D,
            1000.0D,
            3000.0D);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glTranslatef(0.0F, 0.0F, -2000.0F);
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

            mc.getTextureManager()
                .bindTexture(FRAME);
            toast.draw(this);
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    @Override
    public void frame(int x, int y, int offset, int width) {
        GUI.drawTexturedModalRect(x, y, 96 + offset, 202, width, AccountToast.HEIGHT);
    }

    @Override
    public void tint(int x, int y, int right, int bottom, int color) {
        Gui.drawRect(x, y, right, bottom, color);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    public void text(String label, int x, int y, int color) {
        Minecraft.getMinecraft().fontRenderer.drawString(label, x, y, color);
    }

    @Override
    public void face(int x, int y, int size) {
        WawelClient client = WawelClient.instance();
        ResourceLocation skin = client == null ? WawelTextureResolver.getDefaultSkin()
            : client.getTextureResolver()
                .getSkin(toast.profileId, toast.profileName, toast.provider, false);
        WawelFaceRendererClient.drawFace(skin, x, y, size, size, 1.0F);
    }
}
