package industries.angelic.wawelauth.client.gui;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Legacy input and rendering for portable dialogs. */
abstract class LegacyPopupScreen extends ScrollableScreen implements PopupView.Canvas, PopupView.Typography {

    final StandaloneBackdrop backdrop;

    LegacyPopupScreen() {
        this(new StandaloneBackdrop());
    }

    LegacyPopupScreen(StandaloneBackdrop backdrop) {
        this.backdrop = backdrop;
    }

    private PopupView view;
    private boolean dispatchingClick, pendingBind;

    protected abstract PopupView createView();

    @Override
    public void initGui() {
        if (view == null) view = createView();
        view.init(width, height, this::bindControls);
    }

    // GuiScreen continues iterating buttonList after actionPerformed. A replacement button
    // overlapping the original must never receive the click that opened its dialog.
    @Override
    protected void mouseClicked(int x, int y, int button) {
        dispatchingClick = true;
        try {
            super.mouseClicked(x, y, button);
        } finally {
            dispatchingClick = false;
            if (pendingBind) bindControls();
        }
    }

    private void bindControls() {
        pendingBind = dispatchingClick;
        if (pendingBind) return;
        buttonList.clear();
        bindFields();
        for (PopupView.Control item : view.controls) {
            buttonList.add(new ActionButton(buttonId(buttonList.size()), item));
        }
    }

    protected int buttonId(int index) {
        return index;
    }

    private final class ActionButton extends GuiButton {

        private final PopupView.Control item;

        ActionButton(int id, PopupView.Control item) {
            super(id, item.x, item.y, item.width, item.height, item.label);
            this.item = item;
            enabled = item.style != PopupView.Style.DISABLED;
        }

        @Override
        public void drawButton(Minecraft game, int x, int y) {
            field_146123_n = mousePressed(game, x, y);
            item.draw(LegacyPopupScreen.this, field_146123_n);
        }
    }

    protected void bindFields() {}

    protected void drawFields(int x, int y) {}

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.enabled && button instanceof ActionButton action) action.item.press.run();
    }

    @Override
    public void updateScreen() {
        view.tick();
    }

    @Override
    protected boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return view.scrollbar(event, x, y);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int delta = Mouse.getEventDWheel();
        if (delta != 0 && mc.currentScreen == this) wheel(-Integer.signum(delta));
    }

    protected void wheel(int rows) {
        view.scroll(rows);
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) view.close();
        if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) view.scroll(key == Keyboard.KEY_DOWN ? 1 : -1);
    }

    protected void drawBackdrop(float ticks) {
        backdrop.draw(this);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        drawBackdrop(ticks);
        view.pointer(x, y);
        view.draw(this);
        drawFields(x, y);
        super.drawScreen(x, y, ticks);
        String hint = view.tooltip(x, y);
        if (hint != null) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(hint, Math.min(width / 2 - 24, 200)),
                x,
                y,
                fontRendererObj);
        }
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {
        Gui.drawRect(left, top, right, bottom, color);
    }

    @Override
    public void text(String label, int x, int y, int w, int color, boolean centered) {
        String value = GuiText.ellipsizeToPixelWidth(label, w);
        if (centered) x += (w - fontRendererObj.getStringWidth(value)) / 2;
        fontRendererObj.drawString(value, x, y, color);
    }

    @Override
    public List<String> wrap(String text, int width) {
        return fontRendererObj.listFormattedStringToWidth(text, width);
    }

    @Override
    public void scaled(String text, int x, float y, float scale, int color) {
        PopupFrame.text(text, x, y, scale, color);
    }

    @Override
    public int accent() {
        return PopupFrame.accent();
    }
}
