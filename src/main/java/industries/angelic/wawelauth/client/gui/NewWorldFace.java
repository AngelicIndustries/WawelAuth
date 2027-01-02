package industries.angelic.wawelauth.client.gui;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.wawelclient.NewWorldAccount;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.WorldAccountResolver.Pick;

/**
 * The account face beside the world name on the world creation screen, across from Cherished Worlds' star: the
 * account the new world will be played with. Clicking it picks one; shift-clicking drops the pick.
 */
@SideOnly(Side.CLIENT)
public final class NewWorldFace {

    private static final int SIZE = 16;
    /** As far right of the name field as Cherished Worlds' star is left of it. */
    private static final int OFFSET_X = 107;
    /** Centered on the name field, which is 20 high at y 60. */
    private static final int Y = 62;

    private NewWorldFace() {}

    private static int left(int screenWidth) {
        return screenWidth / 2 + OFFSET_X;
    }

    public static boolean isOver(int screenWidth, int mouseX, int mouseY) {
        int x = left(screenWidth);
        return mouseX >= x && mouseX < x + SIZE && mouseY >= Y && mouseY < Y + SIZE;
    }

    public static void draw(GuiScreen screen, int mouseX, int mouseY) {
        Pick pick = WorldRowIcons.account(null);
        if (pick == null) return;
        boolean hovered = isOver(screen.width, mouseX, mouseY);

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderHelper.disableStandardItemLighting();
            WorldRowIcons.drawAccountFace(
                pick.row,
                left(screen.width),
                Y,
                SIZE,
                1.0F,
                hovered,
                hovered && pick.canDrop(true) && GuiScreen.isShiftKeyDown());
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopAttrib();
        }
    }

    /** The face's tooltip lines when hovered, or null. */
    public static List<String> tooltip(GuiScreen screen, int mouseX, int mouseY) {
        if (!isOver(screen.width, mouseX, mouseY)) return null;
        Pick pick = WorldRowIcons.account(null);
        return pick != null ? pick.tooltip(true, GuiScreen.isShiftKeyDown()) : null;
    }

    /** True when the click was on the face and handled. */
    public static boolean click(GuiScreen screen, int mouseX, int mouseY, String worldName) {
        WawelClient client = WawelClient.instance();
        if (client == null || !isOver(screen.width, mouseX, mouseY)) return false;
        if (GuiScreen.isShiftKeyDown()) {
            client.getWorldAccounts()
                .drop(NewWorldAccount.choice(), WorldRowIcons.account(null));
            WorldRowIcons.forgetAccounts();
            return true;
        }
        Minecraft.getMinecraft()
            .getSoundHandler()
            .playSound(PositionedSoundRecord.func_147674_a(new ResourceLocation("gui.button.press"), 1.0F));
        AccountNavigator.openForWorld(null, worldName);
        return true;
    }
}
