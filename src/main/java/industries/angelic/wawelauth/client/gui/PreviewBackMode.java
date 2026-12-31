package industries.angelic.wawelauth.client.gui;

public enum PreviewBackMode {

    NONE("none"),
    CAPE("cape"),
    ELYTRA("elytra");

    private final String translationKey;
    private final String icon;

    PreviewBackMode(String name) {
        translationKey = "wawelauth.gui.account_manager.preview_" + name;
        icon = "textures/icon_player_" + name + ".png";
    }

    public String translationKey() {
        return translationKey;
    }

    public String icon() {
        return icon;
    }

    public PreviewBackMode next(boolean allowElytra) {
        return switch (this) {
            case NONE -> CAPE;
            case CAPE -> allowElytra ? ELYTRA : NONE;
            case ELYTRA -> NONE;
        };
    }
}
