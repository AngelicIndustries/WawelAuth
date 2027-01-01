package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.gui.GuiScreen;

/** Pass Minecraft's scaled left-button events to the list before dispatching to ordinary buttons. */
abstract class ScrollableScreen extends GuiScreen {

    protected abstract boolean scrollbar(Scrollbar.Event event, int x, int y);

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button != 0 || !scrollbar(Scrollbar.Event.PRESS, x, y)) super.mouseClicked(x, y, button);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (button != 0 || !scrollbar(Scrollbar.Event.DRAG, x, y)) super.mouseClickMove(x, y, button, elapsed);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (button != 0 || !scrollbar(Scrollbar.Event.RELEASE, x, y)) super.mouseMovedOrUp(x, y, button);
    }
}
