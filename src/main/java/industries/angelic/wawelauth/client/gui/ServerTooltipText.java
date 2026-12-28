package industries.angelic.wawelauth.client.gui;

import static net.minecraft.util.EnumChatFormatting.AQUA;
import static net.minecraft.util.EnumChatFormatting.GOLD;
import static net.minecraft.util.EnumChatFormatting.GRAY;
import static net.minecraft.util.EnumChatFormatting.ITALIC;
import static net.minecraft.util.EnumChatFormatting.LIGHT_PURPLE;
import static net.minecraft.util.EnumChatFormatting.WHITE;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.EnumChatFormatting;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.ServerTooltip;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

/** Text for the castle. The first line is the title and the second shares a row with the account face. */
public final class ServerTooltipText {

    private static final String PREFIX = "wawelauth.gui.server_tooltip.";

    private ServerTooltipText() {}

    public static String format(ServerTooltip server, String name, UUID profile, AccountStatus status, String automatic,
        boolean checking, boolean localShortcut, boolean shift, FontRenderer font, int width, int height) {
        List<String> lines = new ArrayList<>();
        String local = ITALIC + GuiText.tr(PREFIX + "local");
        lines.add(WHITE + WawelAuth.MODNAME);
        if (name == null) {
            lines.add(GRAY + GuiText.tr("wawelauth.gui.common.no_account_selected"));
        } else {
            String provider = "";
            if (server.accountProvider != null) {
                String label = server.providers.stream()
                    .anyMatch(p -> p.local && p.selected) ? local
                        : clean(ProviderDisplayName.displayName(server.accountProvider));
                provider = " " + GRAY + label;
            }
            String square = status == null ? "" : statusColorCode(status) + "\u25a0 ";
            lines.add(square + WHITE + clean(name) + provider);
            if (automatic != null) lines.add(GRAY + automatic);
            if (shift && profile != null) lines.add(GRAY + GuiText.tr(PREFIX + "uuid", profile.toString()));
            if (shift && server.accountRoot != null) {
                lines.add(GRAY + GuiText.tr("wawelauth.gui.common.api_root_label") + WHITE + server.accountRoot);
            }
        }

        lines.add("");
        boolean details = profile != null || server.accountRoot != null || localShortcut;
        if (checking || server.providers.isEmpty()) {
            lines.add(GRAY + GuiText.tr(PREFIX + (checking ? "checking" : "not_advertised")));
        } else {
            lines.add(WHITE + GuiText.tr(PREFIX + "accepted_providers"));
            for (ServerTooltip.Provider provider : server.providers) {
                String label = provider.local ? LIGHT_PURPLE + local
                    : (provider.selected ? GOLD : AQUA) + clean(ProviderDisplayName.displayName(provider.name));
                String marker = provider.selected ? GOLD + "> " : "  ";
                lines.add(marker + label);
                if (provider.endpoint != null) {
                    details = true;
                    if (shift) lines.add(GRAY + "  " + provider.endpoint);
                }
            }
        }
        lines.add("");
        lines.add(WHITE + GuiText.tr(PREFIX + (name == null ? "choose" : "change")));
        if (shift && localShortcut)
            lines.add(GRAY + GuiText.tr(PREFIX + "shift_local_auth", LIGHT_PURPLE + local + GRAY));
        if (!shift && details) lines.add(GRAY + GuiText.tr(PREFIX + "more"));
        return fit(lines, font, width, height);
    }

    // A ping can include long URLs and arbitrary provider names. Keep the title, account and actions visible.
    private static String fit(List<String> lines, FontRenderer font, int width, int height) {
        int maxLines = Math.max(6, (height - 14) / 10);
        if (lines.size() > maxLines) {
            lines.subList(maxLines - 3, lines.size() - 2)
                .clear();
            lines.add(maxLines - 3, GRAY + "...");
        }
        for (int i = 0; i < lines.size(); i++) {
            int available = i == 1 ? width - 12 : width;
            String line = lines.get(i);
            if (font.getStringWidth(line) > available) {
                lines.set(i, font.trimStringToWidth(line, available - font.getStringWidth("...")) + "...");
            }
        }
        return String.join("\n", lines);
    }

    private static String clean(String value) {
        return value.replace('\n', ' ')
            .replace('\r', ' ')
            .replace('\u00a7', ' ');
    }

    private static EnumChatFormatting statusColorCode(AccountStatus status) {
        switch (status) {
            case VALID:
            case REFRESHED:
                return EnumChatFormatting.GREEN;
            case UNVERIFIED:
                return EnumChatFormatting.YELLOW;
            case UNAUTHED:
                return EnumChatFormatting.GRAY;
            case EXPIRED:
                return EnumChatFormatting.RED;
            default:
                return EnumChatFormatting.GRAY;
        }
    }
}
