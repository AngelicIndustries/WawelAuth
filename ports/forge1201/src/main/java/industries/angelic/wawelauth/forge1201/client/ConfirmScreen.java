package industries.angelic.wawelauth.forge1201.client;

import java.util.function.IntConsumer;

import industries.angelic.wawelauth.client.gui.ConfirmPopup;
import industries.angelic.wawelauth.client.gui.PopupView;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;

final class ConfirmScreen extends SharedPopupScreen implements ConfirmPopup.Surface {
    private final ConfirmPopup popup;
    private final AccountTextures textures = new AccountTextures();

    ConfirmScreen(Screen parent, ConfirmPopup.Prompt prompt, IntConsumer answer) {
        super(Component.literal(prompt.heading));
        popup = new ConfirmPopup(this, prompt, choice -> {
            returnTo(parent);
            answer.accept(choice);
        });
    }

    @Override protected PopupView createView() { return popup; }

    @Override public void face(ConfirmPopup.Portrait portrait, int x, int y, int size) {
        var skin = portrait.profile.equals(minecraft.getUser().getProfileId())
            ? textures.launcherSkin() : DefaultPlayerSkin.getDefaultSkin(portrait.profile);
        PlayerFaceRenderer.draw(graphics, skin, x, y, size);
    }

    @Override public void removed() {
        super.removed();
        textures.close();
    }
}
