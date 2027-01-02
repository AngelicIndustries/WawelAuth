package industries.angelic.wawelauth.forge1201.client;

import java.util.List;

import industries.angelic.wawelauth.client.gui.PopupView;
import industries.angelic.wawelauth.client.gui.Scrollbar;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.lwjgl.glfw.GLFW;

/** Native focus, narration and input for portable WA dialogs. */
abstract class SharedPopupScreen extends PopupScreen implements PopupView.Canvas, PopupView.Typography {
    private PopupView view;
    protected GuiGraphics graphics;

    SharedPopupScreen(String title) {
        this(Component.translatable(title));
    }

    SharedPopupScreen(Component title) {
        super(title);
    }

    protected abstract PopupView createView();

    @Override protected void init() {
        bindView(view == null ? createView() : view);
    }

    protected final void bindView(PopupView next) {
        view = next;
        view.init(width, height, () -> {
            clearWidgets();
            bindFields();
            for (var item : view.controls) {
                addRenderableWidget(new Button(item.x, item.y, item.width, item.height, Component.literal(item.label),
                    ignored -> item.press.run(), supplier -> supplier.get()) {
                    @Override public void renderWidget(GuiGraphics g, int mx, int my, float partial) {
                        item.draw(SharedPopupScreen.this, minecraft.screen == SharedPopupScreen.this && isHoveredOrFocused());
                    }
                }).active = item.style != PopupView.Style.DISABLED;
            }
        });
    }

    protected void bindFields() {}
    protected void drawFields(int x, int y, float partial) {}

    @Override public void tick() { view.tick(); }
    @Override public void onClose() { view.close(); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return button == 0 && view.scrollbar(Scrollbar.Event.PRESS, (int) x, (int) y)
            || super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return button == 0 && view.scrollbar(Scrollbar.Event.DRAG, (int) x, (int) y)
            || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return button == 0 && view.scrollbar(Scrollbar.Event.RELEASE, (int) x, (int) y)
            || super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double delta) {
        return view.scroll((int) -Math.signum(delta)) || super.mouseScrolled(x, y, delta);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_UP && view.scroll(-1) || key == GLFW.GLFW_KEY_DOWN && view.scroll(1)) return true;
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        backdrop(g, partial);
        if (minecraft.screen != this) mx = my = -10000;
        graphics = g;
        view.pointer(mx, my);
        view.draw(this);
        drawFields(mx, my, partial);
        drawControls(g, mx, my, partial);
        graphics = null;
        String hint = minecraft.screen == this ? view.tooltip(mx, my) : null;
        if (hint != null) g.renderTooltip(font, font.split(Component.literal(hint), Math.min(width / 2 - 24, 200)), mx, my);
    }

    protected void drawControls(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
    }

    @Override public void fill(int x, int y, int right, int bottom, int color) {
        graphics.fill(x, y, right, bottom, color);
    }

    public String fit(String label, int w) {
        return font.width(label) <= w ? label : font.plainSubstrByWidth(label, w - font.width("...")) + "...";
    }

    @Override public void text(String label, int x, int y, int w, int color, boolean centered) {
        String value = fit(label, w);
        if (centered) x += (w - font.width(value)) / 2;
        graphics.drawString(font, value, x, y, color, false);
    }

    @Override public List<String> wrap(String text, int width) {
        return font.getSplitter().splitLines(text, width, Style.EMPTY).stream().map(FormattedText::getString).toList();
    }

    @Override public void scaled(String text, int x, float y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    @Override public int accent() { return 0xFF94E4D3; }
}
