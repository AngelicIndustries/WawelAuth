package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.MinecraftForge;

import com.cleanroommc.modularui.api.IMuiScreen;
import com.cleanroommc.modularui.screen.RichTooltipEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class WawelAuthTooltipStyle {

    private static final WawelAuthTooltipStyle INSTANCE = new WawelAuthTooltipStyle();
    private static volatile boolean registered;

    private WawelAuthTooltipStyle() {}

    public static synchronized void register() {
        if (registered) return;
        MinecraftForge.EVENT_BUS.register(INSTANCE);
        registered = true;
    }

    @SubscribeEvent
    public void onTooltipColor(RichTooltipEvent.Color event) {
        if (!isWawelAuthScreen()) {
            return;
        }

        event.setBackground(PopupFrame.SURFACE);
        event.setBorderStart(PopupFrame.BORDER);
        event.setBorderEnd(PopupFrame.BORDER);
    }

    private static boolean isWawelAuthScreen() {
        GuiScreen currentScreen = Minecraft.getMinecraft().currentScreen;
        return currentScreen instanceof IMuiScreen
            && ((IMuiScreen) currentScreen).getScreen() instanceof ParentAwareModularScreen;
    }
}
