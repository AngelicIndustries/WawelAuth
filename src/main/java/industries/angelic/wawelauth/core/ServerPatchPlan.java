package industries.angelic.wawelauth.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import industries.angelic.wawelauth.compat.scoreboard.PlayerScoreboard;

/** Early, physical-server patches for 1.7.10. Resolving a plan must not load any target class. */
public enum ServerPatchPlan {

    FORGE("forge-1614", Hook.FORGE_LOGIN),
    CRUCIBLE("crucible-dev-286", Hook.CRUCIBLE_LOGIN, Hook.CRUCIBLE_STATUS);

    static final String DEV_286 = "11987a29b1bd30c4443ad9681fa5aceac0d5e957bc8aae5aa9e597bab9864260";

    // A missing target (including a skipped @Pseudo mixin) must be distinguishable from a successful selection.
    public interface Login {
    }

    public interface Status {
    }

    public interface ScoreCreation {
    }

    public interface TeamSync {
    }

    public interface TeamSave {
    }

    public enum Hook {

        FORGE_LOGIN("login.verify", "minecraft.MixinNetHandlerLoginServerAuthThread",
            "server.network.NetHandlerLoginServer$1", Login.class),
        CRUCIBLE_LOGIN("login.verify", "crucible.MixinThreadPlayerLookupUUID", "server.network.ThreadPlayerLookupUUID",
            Login.class),
        CRUCIBLE_STATUS("status.reply", "crucible.MixinNetHandlerStatusServer", "server.network.NetHandlerStatusServer",
            Status.class),
        SCORE_CREATE("scores.create", "minecraft.MixinScoreboard", "scoreboard.Scoreboard", ScoreCreation.class),
        TEAMS("teams.membership", "minecraft.MixinServerScoreboard", "scoreboard.ServerScoreboard",
            PlayerScoreboard.class),
        TEAM_SYNC("teams.sync", "minecraft.MixinServerConfigurationManagerTeams",
            "server.management.ServerConfigurationManager", TeamSync.class),
        TEAM_SAVE("teams.save", "minecraft.MixinScoreboardSaveData", "scoreboard.ScoreboardSaveData", TeamSave.class);

        final String id;
        final String mixin;
        final String target;
        final Class<?> marker;

        Hook(String id, String mixin, String target, Class<?> marker) {
            this.id = id;
            this.mixin = mixin;
            this.target = "net.minecraft." + target;
            this.marker = marker;
        }

        void verify(ClassLoader loader) {
            try {
                Class<?> type = Class.forName(target, false, loader);
                if (marker.isAssignableFrom(type)) return;
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException("Cannot load required patch target " + id + " on " + target, e);
            }
            throw new IllegalStateException("Required patch " + id + " missing on " + target + " (" + mixin + ")");
        }
    }

    final String build;
    final List<Hook> hooks;

    ServerPatchPlan(String build, Hook... platform) {
        this.build = build;
        List<Hook> selected = new ArrayList<>(Arrays.asList(platform));
        Collections.addAll(selected, Hook.SCORE_CREATE, Hook.TEAMS, Hook.TEAM_SYNC, Hook.TEAM_SAVE);
        Set<String> operations = new HashSet<>();
        for (Hook hook : selected) {
            if (!operations.add(hook.id))
                throw new IllegalArgumentException("Conflicting variants for " + hook.id + " on " + build);
        }
        hooks = Collections.unmodifiableList(selected);
    }

    static ServerPatchPlan resolve(String game, String forge, boolean bukkit, String crucibleDigest) {
        if ("1.7.10".equals(game) && "10.13.4.1614".equals(forge)) {
            if (DEV_286.equals(crucibleDigest) && bukkit) return CRUCIBLE;
            if (crucibleDigest == null && !bukkit) return FORGE;
        }
        throw new IllegalStateException(
            "Unsupported dedicated server for login.verify: Minecraft " + game
                + ", Forge "
                + forge
                + ", Bukkit "
                + bukkit
                + ", Crucible SHA-256 "
                + crucibleDigest
                + ". Expected 1.7.10 Forge 1614 or Crucible staging-945aae8 dev-286.");
    }

    List<String> install(List<String> base) {
        for (Hook hook : Hook.values()) {
            if (base.contains(hook.mixin)) throw new IllegalStateException("Patch already registered: " + hook.mixin);
        }
        List<String> result = new ArrayList<>(base);
        for (Hook hook : hooks) result.add(hook.mixin);
        return result;
    }
}
