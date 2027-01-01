package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import industries.angelic.wawelauth.wawelclient.ServerTooltip;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelcore.WawelCore;

/** Text for the castle. The first line is the title and the second shares a row with the account face. */
public final class ServerTooltipText {

    private static final String WHITE = "§f", GRAY = "§7", ITALIC = "§o", LIGHT_PURPLE = "§d", GOLD = "§6", AQUA = "§b";

    @FunctionalInterface
    public interface Fit {

        String clip(String text, int width);
    }

    private static final String PREFIX = "wawelauth.gui.server_tooltip.";

    private ServerTooltipText() {}

    public static String head(String name, UUID id, String automatic, boolean shift) {
        List<String> lines = new ArrayList<>();
        lines.add(WHITE + clean(name));
        if (automatic != null) {
            lines.add(GRAY + automatic);
            lines.add(GRAY + tr(PREFIX + "choose_account"));
        }
        if (shift && id != null) lines.add(GRAY + id.toString());
        if (shift && automatic == null) lines.add("§c" + tr(PREFIX + "unselect_account"));
        return String.join("\n", lines);
    }

    public static String format(ServerTooltip server, String name, UUID profile, AccountStatus status, String automatic,
        boolean checking, boolean localShortcut, boolean shift, Fit font, int width, int height) {
        List<String> lines = new ArrayList<>();
        String local = ITALIC + tr(PREFIX + "local");
        lines.add(WHITE + WawelCore.NAME);
        if (name == null) {
            lines.add(GRAY + tr("wawelauth.gui.common.no_account_selected"));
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
            if (shift && profile != null) lines.add(GRAY + tr(PREFIX + "uuid", profile.toString()));
            if (shift && server.accountRoot != null) {
                lines.add(GRAY + tr("wawelauth.gui.common.api_root_label") + WHITE + clean(server.accountRoot));
            }
        }

        lines.add("");
        boolean details = profile != null || server.accountRoot != null || localShortcut;
        if (checking || server.providers.isEmpty()) {
            lines.add(GRAY + tr(PREFIX + (checking ? "checking" : "not_advertised")));
        } else {
            lines.add(WHITE + tr(PREFIX + "accepted_providers"));
            for (ServerTooltip.Provider provider : server.providers) {
                String label = provider.local ? LIGHT_PURPLE + local
                    : (provider.selected ? GOLD : AQUA) + clean(ProviderDisplayName.displayName(provider.name));
                String marker = provider.selected ? GOLD + "> " : "  ";
                lines.add(marker + label);
                if (provider.endpoint != null) {
                    details = true;
                    if (shift) lines.add(GRAY + "  " + clean(provider.endpoint));
                }
            }
        }
        lines.add("");
        lines.add(WHITE + tr(PREFIX + (name == null ? "choose" : "change")));
        if (shift && localShortcut) lines.add(GRAY + tr(PREFIX + "shift_local_auth", LIGHT_PURPLE + local + GRAY));
        if (!shift && details) lines.add(GRAY + tr(PREFIX + "more"));
        return fit(lines, font, width, height);
    }

    // A ping can include long URLs and arbitrary provider names. Keep the title, account and actions visible.
    private static String fit(List<String> lines, Fit font, int width, int height) {
        int maxLines = Math.max(6, (height - 14) / 10);
        if (lines.size() > maxLines) {
            lines.subList(maxLines - 3, lines.size() - 2)
                .clear();
            lines.add(maxLines - 3, GRAY + "...");
        }
        for (int i = 0; i < lines.size(); i++) {
            int available = i == 1 ? width - 12 : width;
            lines.set(i, font.clip(lines.get(i), available));
        }
        return String.join("\n", lines);
    }

    private static String clean(String value) {
        return value.replace('\n', ' ')
            .replace('\r', ' ')
            .replace('\u00a7', ' ');
    }

    private static String statusColorCode(AccountStatus status) {
        switch (status) {
            case VALID:
            case REFRESHED:
                return "§a";
            case UNVERIFIED:
                return "§e";
            case UNAUTHED:
                return GRAY;
            case EXPIRED:
                return "§c";
            default:
                return GRAY;
        }
    }
}
