package industries.angelic.wawelauth.forge1201.client;

import java.util.function.Consumer;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import static industries.angelic.wawelauth.client.gui.PopupPalette.CONTROL_HEIGHT;

/** Keep narration, clipboard shortcuts and the reveal control consistent across native editors. */
final class SecretBox extends EditBox {
    private static final ResourceLocation EYE = ResourceLocation.fromNamespaceAndPath("wawelauth", "textures/gui/password_eye.png");
    private boolean shown;

    SecretBox(Font font, int x, int y, int width, String hint) {
        super(font, x, y, width, 12, Component.translatable(hint));
        setFormatter((value, pos) -> FormattedCharSequence.forward(shown ? value : "*".repeat(value.length()), Style.EMPTY));
    }

    @Override protected MutableComponent createNarrationMessage() { return getMessage().copy(); }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        return Screen.isCopy(key) || Screen.isCut(key) || super.keyPressed(key, scan, modifiers);
    }

    void mask() { shown = false; }

    Button eye(int x, int y, Consumer<EditBox> focus) {
        return Button.builder(Component.translatable("wawelauth.gui.common.toggle_password"), b -> {
            if (active) {
                shown = !shown;
                focus.accept(this);
            }
        }).bounds(x, y, CONTROL_HEIGHT, CONTROL_HEIGHT).build(builder -> new Button(builder) {
            @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                g.blit(EYE, getX() + 3, getY() + 3, 12, 12, shown ? 0 : 24, 0, 24, 24, 48, 24);
            }
        });
    }
}
