package industries.angelic.wawelauth.client.gui;

import net.minecraft.util.ResourceLocation;

import industries.angelic.wawelauth.api.SkinLayersHelper;
import industries.angelic.wawelauth.compat.etfuturum.EtFuturumCompat;

enum PreviewBackMode {

    NONE("none"),
    CAPE("cape"),
    ELYTRA("elytra");

    private final String translationKey;
    private final ResourceLocation icon;

    PreviewBackMode(String name) {
        translationKey = "wawelauth.gui.account_manager.preview_" + name;
        icon = new ResourceLocation("wawelauth", "textures/icon_player_" + name + ".png");
    }

    String translationKey() {
        return translationKey;
    }

    ResourceLocation icon() {
        return icon;
    }

    PreviewBackMode next(boolean allowElytra) {
        return switch (this) {
            case NONE -> CAPE;
            case CAPE -> allowElytra ? ELYTRA : NONE;
            case ELYTRA -> NONE;
        };
    }

    void apply(PlayerPreviewEntity entity) {
        boolean elytra = this == ELYTRA;
        entity.setCapeVisible(this != NONE);
        // Equipment hides the cape but still uses its texture for the wings.
        SkinLayersHelper.setCapeHiddenByEquipment(entity, elytra);
        EtFuturumCompat.applyPreviewElytra(entity, elytra);
    }
}
