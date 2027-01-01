package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.WorldSettings.GameType;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.wawelclient.lan.LanWorld;

@SideOnly(Side.CLIENT)
public final class GuiManageLan extends LegacyPopupScreen implements ManageLanPopup.Host<GameType, String> {

    private final GuiScreen parent;

    public GuiManageLan(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    protected PopupView createView() {
        return new ManageLanPopup<>(
            this,
            Arrays.asList(GameType.SURVIVAL, GameType.CREATIVE, GameType.ADVENTURE),
            LanWorld.gameModeForNewPlayers(),
            LanWorld.cheatsForNewPlayers(),
            false);
    }

    @Override
    public boolean current() {
        return LanWorld.server() != null;
    }

    @Override
    public String port() {
        return LanWorld.port();
    }

    @Override
    public String relay() {
        return LanWorld.e4mcDomain();
    }

    @Override
    public String display(String domain) {
        return domain;
    }

    @Override
    public void copy(String domain) {
        setClipboardString(domain);
    }

    @Override
    public String modeLabel(GameType mode) {
        return I18n.format("selectWorld.gameMode." + mode.getName());
    }

    @Override
    public void setMode(GameType mode) {
        LanWorld.setGameModeForNewPlayers(mode);
    }

    @Override
    public void setCheats(boolean enabled) {
        LanWorld.setCheatsForNewPlayers(enabled);
    }

    @Override
    public void access() {
        AccountNavigator.openLanAccess(LanWorld.worldDirectory());
    }

    @Override
    public void stop() {
        LanWorld.stop();
        mc.ingameGUI.getChatGUI()
            .printChatMessage(new ChatComponentTranslation(ManageLanPopup.KEY + "stopped"));
        mc.displayGuiScreen(null);
        mc.setIngameFocus();
    }

    @Override
    public void done() {
        mc.displayGuiScreen(parent);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
