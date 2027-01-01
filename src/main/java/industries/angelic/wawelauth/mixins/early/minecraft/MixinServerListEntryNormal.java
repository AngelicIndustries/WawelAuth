package industries.angelic.wawelauth.mixins.early.minecraft;

import java.util.Collections;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ServerListEntryNormal;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.api.WawelFaceRendererClient;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.gui.AccountNavigator;
import industries.angelic.wawelauth.client.gui.GuiText;
import industries.angelic.wawelauth.client.gui.IServerTooltipFaceHost;
import industries.angelic.wawelauth.client.gui.ServerBadge;
import industries.angelic.wawelauth.client.gui.ServerTooltipText;
import industries.angelic.wawelauth.client.gui.StatusColors;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.ServerTooltip;
import industries.angelic.wawelauth.wawelclient.SessionBridge;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

@Mixin(ServerListEntryNormal.class)
public class MixinServerListEntryNormal {

    @Unique
    private ServerTooltip wawelauth$tooltip;

    @Shadow
    private ServerData field_148301_e; // ServerListEntryNormal.serverData

    @Shadow
    @Final
    private GuiMultiplayer field_148303_c; // ServerListEntryNormal.owner (parent screen)

    @Shadow
    @Final
    private Minecraft field_148300_d; // ServerListEntryNormal.mc

    @Unique
    private final ServerBadge wawelauth$badge = new ServerBadge();
    private static final float AUTOMATIC_ACCOUNT_HEAD_ALPHA = 0.55F;

    private static final ResourceLocation ICON_AUTHED = new ResourceLocation("wawelauth", "textures/authed.png");
    private static final ResourceLocation ICON_UNAUTHED = new ResourceLocation("wawelauth", "textures/unauthed.png");
    private static final ResourceLocation ICON_OUTLINE = new ResourceLocation("wawelauth", "textures/outline.png");

    @Inject(method = "drawEntry", at = @At("RETURN"))
    private void wawelauth$drawIndicator(int slotIndex, int x, int y, int listWidth, int slotHeight,
        Tessellator tessellator, int mouseX, int mouseY, boolean isSelected, CallbackInfo ci) {

        if (field_148301_e == null) return;

        wawelauth$badge.layout(x, y, listWidth);

        IServerDataExt ext = (IServerDataExt) field_148301_e;
        int iconX = wawelauth$badge.x;
        int iconY = wawelauth$badge.y;

        ServerCapabilities caps = ext.getWawelCapabilities();
        long accountId = ext.getWawelAccountId();
        WawelClient client = WawelClient.instance();
        ClientAccount selectedAccount = null;
        AccountStatus selectedStatus = null;
        // OldServerPinger replaces the queued -2 with -1 while waiting. Failures also use -1 but clear "Pinging...".
        long ping = field_148301_e.pingToServer;
        boolean wawelAuthLoading = field_148301_e.field_78841_f
            && (ping == -2L || (ping == -1L && "Pinging...".equals(field_148301_e.serverMOTD)));
        boolean wawelAuthAdvertised = caps != null && caps.getUpdatedAtMs() > 0L && caps.isWawelAuthAdvertised();
        // Without a bound account, show the one joining would pick, faded, so it's never a surprise.
        SessionBridge.AutomaticAccount automaticAccount = null;
        if (accountId >= 0 && client != null) {
            selectedAccount = client.getAccountManager()
                .getAccount(accountId);
            selectedStatus = client.getAccountManager()
                .getAccountStatus(accountId);
        } else if (client != null) {
            automaticAccount = client.getSessionBridge()
                .peekAccountForUnboundServer(caps);
            if (automaticAccount != null) {
                selectedAccount = automaticAccount.account;
                selectedStatus = client.getAccountManager()
                    .getAccountStatus(selectedAccount.getId());
            }
        }

        int headX = wawelauth$badge.headX, headY = wawelauth$badge.headY;
        boolean iconHovering = wawelauth$badge.castle(mouseX, mouseY);
        if (!iconHovering) wawelauth$tooltip = null;
        boolean statusHovering = selectedAccount != null && wawelauth$badge.status(mouseX, mouseY);
        boolean headHovering = selectedAccount != null && wawelauth$badge.head(mouseX, mouseY);
        boolean shiftDown = GuiScreen.isShiftKeyDown();

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            if (iconHovering) {
                field_148300_d.getTextureManager()
                    .bindTexture(ICON_OUTLINE);
                Gui.func_146110_a(
                    /* drawModalRectWithCustomSizedTexture */iconX,
                    iconY,
                    0,
                    0,
                    ServerBadge.ICON_WIDTH,
                    ServerBadge.ICON_HEIGHT - 1,
                    16.0f,
                    16.0f);
            }
            field_148300_d.getTextureManager()
                .bindTexture(wawelAuthAdvertised && !wawelAuthLoading ? ICON_AUTHED : ICON_UNAUTHED);
            Gui.func_146110_a(
                /* drawModalRectWithCustomSizedTexture */iconX,
                iconY,
                0,
                0,
                ServerBadge.ICON_WIDTH,
                ServerBadge.ICON_HEIGHT,
                16.0f,
                16.0f);
            if (wawelAuthLoading) {
                wawelauth$badge.spinner(Gui::drawRect);
            }
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopAttrib();
        }

        if (selectedAccount != null) {
            wawelauth$badge.statusSquare(Gui::drawRect, selectedStatus);
            drawSelectedAccountHead(
                headX,
                headY,
                selectedAccount,
                normalizeTooltipValue(ext.getWawelProviderName()),
                client,
                automaticAccount != null ? AUTOMATIC_ACCOUNT_HEAD_ALPHA : 1.0F);
            if (shiftDown && headHovering && automaticAccount == null) {
                Gui.drawRect(headX, headY, headX + ServerBadge.HEAD, headY + ServerBadge.HEAD, 0x55FF0000);
            }
        }

        if (headHovering && selectedAccount != null) {
            field_148303_c.func_146793_a(
                ServerTooltipText.head(
                    resolveAccountDisplayName(selectedAccount, selectedAccount.getId()),
                    selectedAccount.getProfileUuid(),
                    automaticAccount == null ? null : automaticReason(automaticAccount),
                    shiftDown));
            return;
        }

        if (statusHovering && selectedAccount != null) {
            field_148303_c.func_146793_a(StatusColors.getLabel(selectedStatus));
            return;
        }

        if (!iconHovering) return;

        String provider = normalizeTooltipValue(selectedAccount != null ? selectedAccount.getProviderName() : null);
        if (provider == null && accountId >= 0) provider = normalizeTooltipValue(ext.getWawelProviderName());
        if (wawelauth$tooltip == null || !wawelauth$tooltip.matches(caps, provider)) {
            wawelauth$tooltip = new ServerTooltip(
                caps,
                provider,
                client == null ? Collections.emptyList()
                    : client.getProviderRegistry()
                        .listProviders());
        }

        String name = selectedAccount == null ? null
            : resolveAccountDisplayName(selectedAccount, selectedAccount.getId());
        java.util.UUID profile = selectedAccount == null ? null : selectedAccount.getProfileUuid();
        if (profile != null && field_148303_c instanceof IServerTooltipFaceHost) {
            ((IServerTooltipFaceHost) field_148303_c).wawelauth$setServerTooltipFace(name, profile, provider);
        }
        boolean localShortcut = isLocalAuthAvailable(
            ServerBindingPersistence.getEffectiveLocalAuthCapabilities(field_148301_e));
        field_148303_c.func_146793_a(
            ServerTooltipText.format(
                wawelauth$tooltip,
                name,
                profile,
                selectedStatus,
                automaticAccount == null ? null : automaticReason(automaticAccount),
                wawelAuthLoading,
                localShortcut,
                shiftDown,
                GuiText::ellipsizeToPixelWidth,
                Math.max(60, mouseX - 22),
                field_148303_c.height));
    }

    @Inject(method = "mousePressed", at = @At("HEAD"), cancellable = true)
    private void wawelauth$onMousePressed(int slotIndex, int mouseX, int mouseY, int mouseButton, int relX, int relY,
        CallbackInfoReturnable<Boolean> cir) {

        if (mouseButton != 0) return;
        if (field_148301_e == null) return;

        IServerDataExt ext = (IServerDataExt) field_148301_e;
        long accountId = ext.getWawelAccountId();
        boolean shiftDown = GuiScreen.isShiftKeyDown();
        if (shiftDown && accountId >= 0 && wawelauth$badge.head(mouseX, mouseY)) {
            ext.setWawelAccountId(-1L);
            ext.setWawelProviderName(null);
            ServerBindingPersistence.markServerBindingOrigin(field_148301_e);
            ServerBindingPersistence.persistServerSelection(field_148301_e);
            cir.setReturnValue(true);
            return;
        }

        if (wawelauth$badge.castle(mouseX, mouseY)) {
            if (shiftDown
                && isLocalAuthAvailable(ServerBindingPersistence.getEffectiveLocalAuthCapabilities(field_148301_e))) {
                AccountNavigator.openForLocalAuth(field_148301_e);
                cir.setReturnValue(true);
                return;
            }

            AccountNavigator.openPicker(field_148301_e);
            cir.setReturnValue(true);
        }
    }

    private static boolean isLocalAuthAvailable(ServerCapabilities localAuthCapabilities) {
        return localAuthCapabilities != null && localAuthCapabilities.isLocalAuthSupported()
            && notBlank(localAuthCapabilities.getLocalAuthApiRoot())
            && notBlank(localAuthCapabilities.getLocalAuthPublicKeyFingerprint());
    }

    private static String normalizeTooltipValue(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String resolveAccountDisplayName(ClientAccount account, long accountId) {
        String displayName = normalizeTooltipValue(account != null ? account.getProfileName() : null);
        if (displayName != null) {
            return displayName;
        }
        return GuiText.tr("wawelauth.gui.server_tooltip.account_fallback", Long.valueOf(accountId));
    }

    private static String automaticReason(SessionBridge.AutomaticAccount automatic) {
        return GuiText.tr(
            automatic.isDefault ? "wawelauth.gui.server_tooltip.automatic_default"
                : "wawelauth.gui.server_tooltip.automatic_only");
    }

    private static void drawSelectedAccountHead(int x, int y, ClientAccount account, String fallbackProviderName,
        WawelClient client, float alpha) {
        ResourceLocation skin = resolveSelectedAccountSkin(account, fallbackProviderName, client);

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

            WawelFaceRendererClient.drawFace(skin, x, y, ServerBadge.HEAD, ServerBadge.HEAD, alpha);
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopAttrib();
        }
    }

    private static ResourceLocation resolveSelectedAccountSkin(ClientAccount account, String fallbackProviderName,
        WawelClient client) {
        if (account == null || client == null) {
            return WawelTextureResolver.getDefaultSkin();
        }

        java.util.UUID profileUuid = account.getProfileUuid();
        String displayName = normalizeTooltipValue(account.getProfileName());
        if (displayName == null) {
            displayName = "?";
        }

        String providerName = normalizeTooltipValue(account.getProviderName());
        if (providerName == null) {
            providerName = fallbackProviderName;
        }

        industries.angelic.wawelauth.wawelclient.data.ClientProvider provider = client
            .resolveProviderByName(providerName);
        return client.getTextureResolver()
            .getSkin(profileUuid, displayName, provider, false);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim()
            .isEmpty();
    }
}
