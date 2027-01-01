package industries.angelic.wawelauth.client.picker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

/** One opening, owned by the UI thread. Neither the rows nor the result retain a live account. */
public final class AccountPicker {

    /** Negative values never refer to rows in the account store. */
    public static final long UNBOUND = -1L;
    public static final long LAUNCHER = -2L;

    public static boolean isBound(long id) {
        return id >= 0 || id == LAUNCHER;
    }

    public enum Target {

        SERVER,
        JOIN,
        WORLD,
        NEW_WORLD;

        public boolean isWorld() {
            return this == WORLD || this == NEW_WORLD;
        }
    }

    public enum Effect {

        IGNORE,
        RELOAD,
        SAVE,
        SAVE_AND_JOIN,
        SAVE_AND_SHOW_BOUND;

        public boolean saves() {
            return this == SAVE || this == SAVE_AND_JOIN || this == SAVE_AND_SHOW_BOUND;
        }
    }

    public static final class Row {

        public final long id;
        public final String provider;
        public final String providerLabel;
        public final UUID uuid;
        public final String name;
        public final AccountStatus status;

        public Row(long id, String provider, String providerLabel, UUID uuid, String name, AccountStatus status) {
            this.id = id;
            this.provider = provider;
            this.providerLabel = providerLabel;
            this.uuid = uuid;
            this.name = name;
            this.status = status;
        }

        public static Row launcher(String name, UUID uuid, String provider) {
            return new Row(LAUNCHER, provider, null, uuid, name, null);
        }

        public boolean isLocalTo(String localProviderName) {
            return localProviderName != null && localProviderName.equals(provider);
        }

        public boolean sameIdentity(Row current) {
            return current != null && id == current.id
                && Objects.equals(provider, current.provider)
                && Objects.equals(uuid, current.uuid)
                && (uuid != null || Objects.equals(name, current.name));
        }
    }

    public final Target target;
    public final long selectedId;
    public final List<Row> rows;
    private boolean closed;
    private Request request;
    private Row pendingJoin;
    private boolean pendingLauncher;

    /** Identity is scoped to this opening, even for concurrent requests on the same server. */
    public static final class Request {

        private Request() {}
    }

    public AccountPicker(Target target, long selectedId, List<Row> accounts) {
        this.target = target;
        this.selectedId = selectedId;
        List<Row> sorted = new ArrayList<>(accounts);
        sorted.sort(
            Comparator.comparing((Row row) -> row.name == null ? "" : row.name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(row -> row.providerLabel, String.CASE_INSENSITIVE_ORDER)
                .thenComparingLong(row -> row.id));
        rows = Collections.unmodifiableList(sorted);
    }

    public Request beginRequest() {
        request = new Request();
        return request;
    }

    public boolean isCurrent(Request id) {
        return !closed && id != null && request == id;
    }

    public boolean isOpen() {
        return !closed;
    }

    public void cancel() {
        closed = true;
    }

    /**
     * The special first row (null) means Launcher on servers and clears a world override. Only a successful login may
     * supply a new row.
     */
    public Effect select(Row selected, Row current, long currentBinding, boolean fromLogin) {
        if (closed) return Effect.IGNORE;
        if (fromLogin && (target.isWorld() || selected == null)) return Effect.IGNORE;
        if (selected != null && !fromLogin && !rows.contains(selected)) return Effect.IGNORE;
        closed = true;
        if (selectedId != currentBinding || (selected != null && !selected.sameIdentity(current))) {
            return Effect.RELOAD;
        }
        if (target != Target.JOIN) return fromLogin ? Effect.SAVE_AND_SHOW_BOUND : Effect.SAVE;
        pendingJoin = selected;
        pendingLauncher = selected == null;
        return Effect.SAVE_AND_JOIN;
    }

    /** A deferred transition may run after the binding or account changed. Consume it before calling the host. */
    public void resumeJoin(Row current, long currentBinding, Runnable reload, Runnable connect) {
        Row selected = pendingJoin;
        if (pendingLauncher) {
            pendingLauncher = false;
            if (currentBinding == LAUNCHER && current == null) connect.run();
            else reload.run();
            return;
        }
        if (selected == null) return;
        pendingJoin = null;
        if (currentBinding != selected.id || !selected.sameIdentity(current)) reload.run();
        else connect.run();
    }
}
