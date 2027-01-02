package industries.angelic.wawelauth.wawelclient;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.config.JsonConfigIO;

/** One policy for world rows, creation screens, pickers and integrated server startup. */
public final class WorldAccountResolver {

    public enum Source {
        WORLD,
        DEFAULT,
        LAUNCHER
    }

    /** A display identity only. A launcher without an imported account keeps the original game session. */
    public static final class Pick {

        public final Row row;
        public final Source source;

        private Pick(Row row, Source source) {
            this.row = row;
            this.source = source;
        }

        /** Vanilla keeps the launcher's profile unless a complete saved identity was selected. */
        public Row owner() {
            return row.id >= 0 && row.uuid != null && row.name != null && row.name.matches("[A-Za-z0-9_]{1,16}") ? row
                : null;
        }

        public String label() {
            if (source == Source.LAUNCHER) return tr("wawelauth.gui.server_picker.launcher", row.name);
            if (source == Source.DEFAULT) return tr("wawelauth.gui.world_picker.default", row.name);
            return row.name;
        }

        public boolean canDrop(boolean creating) {
            return source == Source.WORLD || source == Source.DEFAULT && !creating;
        }

        public List<String> tooltip(boolean creating, boolean shift) {
            List<String> lines = new ArrayList<>();
            lines.add("§f" + label());
            lines.add("§7" + tr(creating ? "wawelauth.gui.new_world.click" : "wawelauth.gui.world_row.click"));
            if (shift && row.uuid != null) lines.add("§7" + row.uuid);
            if (shift && canDrop(creating)) {
                lines.add(
                    "§c" + tr(
                        source == Source.DEFAULT ? "wawelauth.gui.world_row.skip_default"
                            : "wawelauth.gui.server_tooltip.unselect_account"));
            }
            return lines;
        }
    }

    /** The world list's Account button wrote this until 1.0.6. Its ID belongs to this account store alone. */
    public static final class SelectionConfig {

        public long accountId = -1L;

        public SelectionConfig() {}
    }

    private final AccountManager manager;
    private final File file;
    private final SelectionConfig oldDefault;

    WorldAccountResolver(AccountManager manager, File dataDir) {
        this.manager = manager;
        file = new File(dataDir, "singleplayer_account.json");
        oldDefault = file.isFile() ? JsonConfigIO.load(file, SelectionConfig.class) : new SelectionConfig();
        oldDefault();
    }

    private synchronized ClientAccount oldDefault() {
        if (oldDefault.accountId < 0) return null;
        ClientAccount account = manager.getAccount(oldDefault.accountId);
        if (account == null) {
            oldDefault.accountId = -1L;
            JsonConfigIO.save(file, oldDefault);
        }
        return account;
    }

    /** The top row clears the world's own binding and must preview what would replace it. */
    public Pick fallback(File directory, Supplier<Row> launcher, Supplier<ClientAccount> imported) {
        if (directory == null || !Boolean.TRUE.equals(WorldAuthSettings.load(directory).skipOldDefault)) {
            ClientAccount account = oldDefault();
            if (account != null && account.getProfileUuid() != null && account.getProfileName() != null)
                return new Pick(AccountSelection.row(account, null), Source.DEFAULT);
        }
        Row original = launcher.get();
        ClientAccount account = imported.get();
        if (account != null && account.getStatus() != AccountStatus.EXPIRED
            && original.uuid != null
            && original.uuid.equals(account.getProfileUuid())
            && original.provider != null
            && original.provider.equals(account.getProviderName())) {
            return new Pick(AccountSelection.row(account, null), Source.LAUNCHER);
        }
        return new Pick(original, Source.LAUNCHER);
    }

    public Pick resolve(WorldChoice choice, Supplier<Row> launcher, Supplier<ClientAccount> imported) {
        Row row = choice.current(manager);
        return row == null ? fallback(choice.directory(), launcher, imported) : new Pick(row, Source.WORLD);
    }

    /** A stale hover must never clear a newer binding. Skipping a historical default affects this world only. */
    public void drop(WorldChoice choice, Pick shown) {
        if (shown == null || !shown.canDrop(choice.directory() == null)) return;
        Row current = choice.current(manager);
        if (shown.source == Source.WORLD) {
            if (shown.row.sameIdentity(current)) choice.clear(manager);
        } else if (current == null && shown.row.sameIdentity(AccountSelection.row(oldDefault(), null))) {
            WorldAuthSettings.skipOldDefault(choice.directory());
        }
    }
}
