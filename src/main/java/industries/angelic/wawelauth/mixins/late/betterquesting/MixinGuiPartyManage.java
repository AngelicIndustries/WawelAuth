package industries.angelic.wawelauth.mixins.late.betterquesting;

import java.util.Collections;
import java.util.UUID;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import betterquesting.api2.client.gui.controls.PanelButtonStorage;
import betterquesting.client.gui2.party.GuiPartyManage;
import betterquesting.storage.NameCache;
import industries.angelic.wawelauth.wawelclient.ConnectionProviderCache;
import industries.angelic.wawelauth.wawelclient.WawelClient;

@Mixin(value = GuiPartyManage.class, remap = false)
public abstract class MixinGuiPartyManage {

    // Leave and kick share a button ID and packet. Bind each at construction, before the GUI loses the UUID.
    @ModifyExpressionValue(
        method = "initPanel",
        at = @At(value = "NEW", target = "betterquesting/api2/client/gui/controls/PanelButtonStorage", ordinal = 0),
        remap = false,
        require = 1)
    private PanelButtonStorage<String> wawelauth$bindLeave(PanelButtonStorage<String> button,
        @Local(ordinal = 0) UUID self) {
        return wawelauth$usesPartyIds() ? button.setStoredValue(self.toString()) : button;
    }

    @ModifyExpressionValue(
        method = "initPanel",
        at = @At(value = "NEW", target = "betterquesting/api2/client/gui/controls/PanelButtonStorage", ordinal = 1),
        remap = false,
        require = 1)
    private PanelButtonStorage<String> wawelauth$bindKick(PanelButtonStorage<String> button,
        @Local(ordinal = 1) UUID member) {
        String name = NameCache.INSTANCE.getName(member);
        if (!name.equals(button.getStoredValue())) button.setTooltip(Collections.singletonList(name));
        return button.setStoredValue(wawelauth$usesPartyIds() ? member.toString() : name);
    }

    private static boolean wawelauth$usesPartyIds() {
        WawelClient client = WawelClient.instance();
        if (client == null) return false;
        // Current WA servers advertise name lookup even without a trusted provider. Older ones sent providers only.
        ConnectionProviderCache connection = client.getConnectionProviderCache();
        return connection.hasServerNameLookup() || connection.isActive();
    }
}
