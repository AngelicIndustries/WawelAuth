package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.client.gui.PopupPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.PanoramaRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Forge owns drawing, resizing and disposing the layers. Only the top screen gets input. */
abstract class PopupScreen extends Screen {
    static final PanoramaRenderer PANORAMA = new PanoramaRenderer(
        new CubeMap(ResourceLocation.fromNamespaceAndPath("minecraft", "textures/gui/title/background/panorama")));

    private Screen below;

    PopupScreen(Component title) {
        super(title);
    }

    static Screen base(Screen screen) {
        while (screen instanceof PopupScreen popup && popup.below != null) screen = popup.below;
        return screen;
    }

    static void showOver(Screen owner, Screen next) {
        var game = Minecraft.getInstance();
        // Replacing a step (registration -> login, provider -> proxy) must dispose its fields.
        if (game.screen instanceof PopupScreen current && current.below == owner && owner != null)
            game.popGuiLayer();
        if (owner != null && game.screen == owner && next instanceof PopupScreen popup) {
            popup.below = owner;
            game.pushGuiLayer(popup);
        } else {
            game.setScreen(next);
        }
    }

    static void returnTo(Screen owner) {
        var game = Minecraft.getInstance();
        if (game.screen instanceof PopupScreen current && current.below == owner && owner != null) {
            game.popGuiLayer();
            if (owner instanceof AccountPickerScreen picker) picker.rebuildWidgets();
        } else if (owner instanceof AccountPickerScreen picker) {
            // Opening the full manager closed the whole stack, including the server/world list.
            game.setScreen(picker.parent);
            showOver(picker.parent, picker);
        } else game.setScreen(owner);
    }

    @Override public void removed() {
        below = null;
        super.removed();
    }

    final void backdrop(GuiGraphics g, float tick) {
        if (below != null) {
            g.fill(0, 0, width, height, PopupPalette.BACKDROP_DIM);
        } else if (minecraft.level != null) {
            renderBackground(g);
        } else {
            PANORAMA.render(tick, 1);
            g.fill(0, 0, width, height, PopupPalette.MENU_DIM);
        }
    }
}
