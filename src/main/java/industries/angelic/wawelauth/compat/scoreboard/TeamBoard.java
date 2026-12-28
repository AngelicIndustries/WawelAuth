package industries.angelic.wawelauth.compat.scoreboard;

/** Implemented by the dedicated server's scoreboard. No process-wide or cross-world state. */
public interface TeamBoard {

    TeamMemberships wawelauth$memberships();
}
