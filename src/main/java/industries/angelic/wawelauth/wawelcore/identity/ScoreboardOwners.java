package industries.angelic.wawelauth.wawelcore.identity;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

/**
 * Validate a complete set of scoreboard moves before changing either the directory or the board.
 * Vanilla keys both teams and scores by exact, case-sensitive spelling.
 */
public final class ScoreboardOwners {

    private final Set<String> holders;
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<String, String> issuers = new HashMap<>();

    public ScoreboardOwners(Set<String> holders) {
        this.holders = new HashSet<>(holders);
    }

    public void record(String name, UUID id, String issuer) {
        if (!holders.contains(name) || issuer == null
            || issuer.isEmpty()
            || names.containsKey(id)
            || issuers.containsKey(name)) {
            throw new IllegalArgumentException("Invalid or duplicate scoreboard ownership for " + name);
        }
        names.put(id, name);
        issuers.put(name, issuer);
    }

    public Map<UUID, String> recordedNames() {
        return Collections.unmodifiableMap(names);
    }

    /** Also check reviewed players who have no rows of their own to move. */
    public void checkDestination(Entry entry) {
        if (holders.contains(entry.name) && !issuers.containsKey(entry.name)) {
            throw new IllegalArgumentException(
                "Scoreboard name " + entry.name + " is occupied. Choose a free name for " + entry.id);
        }
    }

    /** Apply the returned substitutions once per original row. This also handles swaps and longer cycles. */
    public Map<String, String> moves(Function<UUID, Entry> assigned) {
        Map<String, String> moves = new HashMap<>();
        Set<String> destinations = new HashSet<>();
        names.forEach((id, from) -> {
            Entry owner = assigned.apply(id);
            if (owner == null || !id.equals(owner.id)
                || !issuers.get(from)
                    .equals(owner.issuer)) {
                throw new IllegalArgumentException(
                    "Check the scoreboard owner and provider for " + from + " (" + id + ")");
            }
            checkDestination(owner);
            if (!destinations.add(owner.name))
                throw new IllegalArgumentException("Duplicate destination " + owner.name);
            if (!from.equals(owner.name)) moves.put(from, owner.name);
        });
        return moves;
    }
}
