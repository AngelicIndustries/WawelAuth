package industries.angelic.wawelauth.client.gui;

import java.util.UUID;
import java.util.function.DoubleSupplier;

import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.api.WawelTextureResolver;

/**
 * ModularUI widget that renders a player face at 8x8 pixels.
 * Uses {@link WawelTextureResolver} to resolve skins, no TabFaces dependency.
 */
@SideOnly(Side.CLIENT)
public class FaceWidget extends Widget<FaceWidget> {

    private final UUID profileUuid;
    private final String displayName;
    private final String providerName;
    private DoubleSupplier alphaSupplier = () -> 1.0;

    public FaceWidget(String displayName, UUID profileUuid) {
        this(displayName, profileUuid, null);
    }

    public FaceWidget(String displayName, UUID profileUuid, String providerName) {
        this.displayName = displayName;
        this.profileUuid = profileUuid;
        this.providerName = providerName;
    }

    public FaceWidget alpha(float alpha) {
        this.alphaSupplier = () -> alpha;
        return this;
    }

    public FaceWidget alpha(DoubleSupplier alphaSupplier) {
        this.alphaSupplier = alphaSupplier;
        return this;
    }

    @Override
    public boolean canHover() {
        return false;
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
        AccountFace.draw(
            displayName,
            profileUuid,
            providerName,
            0,
            0,
            getArea().width,
            getArea().height,
            (float) alphaSupplier.getAsDouble());
    }
}
