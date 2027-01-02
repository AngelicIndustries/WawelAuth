package industries.angelic.wawelauth.mc1201.client;

import industries.angelic.wawelauth.client.gui.PopupPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.PanoramaRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Minecraft owns drawing, resizing and disposing the layers. Only the top screen gets input. */
abstract class PopupScreen extends Screen {
    static final PanoramaRenderer PANORAMA = new PanoramaRenderer(
        new CubeMap(new ResourceLocation("minecraft", "textures/gui/title/background/panorama")));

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
            current.pop(game);
        if (owner != null && game.screen == owner && next instanceof PopupScreen popup) {
            popup.below = owner;
            ClientLoader.push(game, popup);
        } else {
            game.setScreen(next);
        }
    }

    static void returnTo(Screen owner) {
        var game = Minecraft.getInstance();
        if (game.screen instanceof PopupScreen current && current.below == owner && owner != null) {
            current.pop(game);
            if (owner instanceof AccountPickerScreen picker) picker.rebuildWidgets();
        } else if (owner instanceof AccountPickerScreen picker) {
            // Opening the full manager closed the whole stack, including the server/world list.
            game.setScreen(picker.parent);
            showOver(picker.parent, picker);
        } else game.setScreen(owner);
    }

    private void pop(Minecraft game) {
        var owner = below;
        below = null;
        ClientLoader.pop(game, owner);
    }

    @Override public void resize(Minecraft game, int width, int height) {
        if (below != null && !ClientLoader.NATIVE_LAYERS) below.resize(game, width, height);
        super.resize(game, width, height);
    }

    @Override public void removed() {
        if (below != null && !ClientLoader.NATIVE_LAYERS) below.removed();
        below = null;
        super.removed();
    }

    final void backdrop(GuiGraphics g, float tick) {
        if (below != null) {
            if (!ClientLoader.NATIVE_LAYERS) {
                below.render(g, -1, -1, tick);
                g.flush();
            }
            g.fill(0, 0, width, height, PopupPalette.BACKDROP_DIM);
        } else if (minecraft.level != null) {
            renderBackground(g);
        } else {
            PANORAMA.render(tick, 1);
            g.fill(0, 0, width, height, PopupPalette.MENU_DIM);
        }
    }
}
