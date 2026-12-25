package industries.angelic.wawelauth.wawelcore.data;

/**
 * Player lists or player-record sets that can carry auth provider metadata.
 */
public enum ProviderAwareUserListType {

    OPS,
    WHITELIST,
    BANS,
    FORGE_PLAYERS,
    BETTER_QUESTING_PLAYERS,
    /** Everyone who joined, with the provider they last joined with. */
    JOINED_PLAYERS
}
