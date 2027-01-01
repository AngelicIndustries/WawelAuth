package industries.angelic.wawelauth.mixins.early.minecraft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ServerListEntryNormal;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.EnumChatFormatting;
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
import industries.angelic.wawelauth.client.gui.LoadingSpinner;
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

    private static final int ICON_WIDTH = 16;
    private static final int ICON_HEIGHT = 17;
    private static final int ICON_OFFSET_FROM_RIGHT = 34; // width + 18 px gap to ping icon
    private static final int ICON_Y_OFFSET = 10;
    private static final int ACCOUNT_HEAD_SIZE = 12;
    private static final int ACCOUNT_STATUS_SIZE = 8;
    private static final int ACCOUNT_DECORATION_GAP = 2;
    private static final float AUTOMATIC_ACCOUNT_HEAD_ALPHA = 0.55F;

    private static final ResourceLocation ICON_AUTHED = new ResourceLocation("wawelauth", "textures/authed.png");
    private static final ResourceLocation ICON_UNAUTHED = new ResourceLocation("wawelauth", "textures/unauthed.png");
    private static final ResourceLocation ICON_OUTLINE = new ResourceLocation("wawelauth", "textures/outline.png");

    private int lastListWidth;

    @Inject(method = "drawEntry", at = @At("RETURN"))
    private void wawelauth$drawIndicator(int slotIndex, int x, int y, int listWidth, int slotHeight,
        Tessellator tessellator, int mouseX, int mouseY, boolean isSelected, CallbackInfo ci) {

        if (field_148301_e == null) return;

        this.lastListWidth = listWidth;

        IServerDataExt ext = (IServerDataExt) field_148301_e;
        int iconX = x + listWidth - ICON_OFFSET_FROM_RIGHT;
        int iconY = y + ICON_Y_OFFSET;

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

        int statusX = iconX - ACCOUNT_DECORATION_GAP - ACCOUNT_STATUS_SIZE;
        int statusY = iconY + (ICON_HEIGHT - ACCOUNT_STATUS_SIZE) / 2;
        int headX = statusX - ACCOUNT_DECORATION_GAP - ACCOUNT_HEAD_SIZE;
        int headY = iconY + (ICON_HEIGHT - ACCOUNT_HEAD_SIZE) / 2;

        boolean iconHovering = isMouseWithin(mouseX, mouseY, iconX, iconY, ICON_WIDTH, ICON_HEIGHT);
        if (!iconHovering) wawelauth$tooltip = null;
        boolean statusHovering = selectedAccount != null
            && isMouseWithin(mouseX, mouseY, statusX, statusY, ACCOUNT_STATUS_SIZE, ACCOUNT_STATUS_SIZE);
        boolean headHovering = selectedAccount != null
            && isMouseWithin(mouseX, mouseY, headX, headY, ACCOUNT_HEAD_SIZE, ACCOUNT_HEAD_SIZE);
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
                    ICON_WIDTH,
                    ICON_HEIGHT - 1,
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
                ICON_WIDTH,
                ICON_HEIGHT,
                16.0f,
                16.0f);
            if (wawelAuthLoading) {
                LoadingSpinner.draw(
                    Gui::drawRect,
                    iconX + ICON_WIDTH - LoadingSpinner.SIZE,
                    iconY + ICON_HEIGHT - LoadingSpinner.SIZE);
            }
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopAttrib();
        }

        if (selectedAccount != null) {
            drawStatusSquare(statusX, statusY, selectedStatus);
            drawSelectedAccountHead(
                headX,
                headY,
                selectedAccount,
                normalizeTooltipValue(ext.getWawelProviderName()),
                client,
                automaticAccount != null ? AUTOMATIC_ACCOUNT_HEAD_ALPHA : 1.0F);
            if (shiftDown && headHovering && automaticAccount == null) {
                Gui.drawRect(headX, headY, headX + ACCOUNT_HEAD_SIZE, headY + ACCOUNT_HEAD_SIZE, 0x55FF0000);
            }
        }

        if (headHovering && selectedAccount != null) {
            List<String> tooltipLines = new ArrayList<>();
            tooltipLines
                .add(EnumChatFormatting.WHITE + resolveAccountDisplayName(selectedAccount, selectedAccount.getId()));
            if (automaticAccount != null) {
                tooltipLines.add(EnumChatFormatting.GRAY + automaticReason(automaticAccount));
                tooltipLines.add(EnumChatFormatting.GRAY + GuiText.tr("wawelauth.gui.server_tooltip.choose_account"));
            }
            if (shiftDown && selectedAccount.getProfileUuid() != null) {
                tooltipLines.add(
                    EnumChatFormatting.GRAY + selectedAccount.getProfileUuid()
                        .toString());
            }
            if (shiftDown && automaticAccount == null) {
                tooltipLines.add(EnumChatFormatting.RED + GuiText.tr("wawelauth.gui.server_tooltip.unselect_account"));
            }
            field_148303_c.func_146793_a(joinTooltipLines(tooltipLines));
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
                field_148300_d.fontRenderer,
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
        int indicatorRelX = lastListWidth - ICON_OFFSET_FROM_RIGHT;
        int statusRelX = indicatorRelX - ACCOUNT_DECORATION_GAP - ACCOUNT_STATUS_SIZE;
        int headRelX = statusRelX - ACCOUNT_DECORATION_GAP - ACCOUNT_HEAD_SIZE;
        boolean shiftDown = GuiScreen.isShiftKeyDown();

        if (shiftDown && accountId >= 0
            && relX >= headRelX
            && relX < headRelX + ACCOUNT_HEAD_SIZE
            && relY >= ICON_Y_OFFSET + (ICON_HEIGHT - ACCOUNT_HEAD_SIZE) / 2
            && relY < ICON_Y_OFFSET + (ICON_HEIGHT - ACCOUNT_HEAD_SIZE) / 2 + ACCOUNT_HEAD_SIZE) {
            ext.setWawelAccountId(-1L);
            ext.setWawelProviderName(null);
            ServerBindingPersistence.markServerBindingOrigin(field_148301_e);
            ServerBindingPersistence.persistServerSelection(field_148301_e);
            cir.setReturnValue(true);
            return;
        }

        if (relX >= indicatorRelX && relX < indicatorRelX + ICON_WIDTH
            && relY >= ICON_Y_OFFSET
            && relY < ICON_Y_OFFSET + ICON_HEIGHT) {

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

    private static void drawStatusSquare(int x, int y, AccountStatus status) {
        Gui.drawRect(x, y, x + ACCOUNT_STATUS_SIZE, y + ACCOUNT_STATUS_SIZE, 0xFF000000);
        Gui.drawRect(
            x + 1,
            y + 1,
            x + ACCOUNT_STATUS_SIZE - 1,
            y + ACCOUNT_STATUS_SIZE - 1,
            StatusColors.getColor(status));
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

            WawelFaceRendererClient.drawFace(skin, x, y, ACCOUNT_HEAD_SIZE, ACCOUNT_HEAD_SIZE, alpha);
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

    private static String joinTooltipLines(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        return builder.toString();
    }

    private static boolean isMouseWithin(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
