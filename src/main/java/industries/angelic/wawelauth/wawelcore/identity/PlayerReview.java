package industries.angelic.wawelauth.wawelcore.identity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;

import industries.angelic.wawelauth.wawelcore.identity.ServerNames.Entry;

/** Shared review format. The host discovers records and commits the validated batch in one transaction. */
public class PlayerReview {

    public static final class Player {

        public final UUID uuid;
        public final Set<String> hints = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        String provider;
        String original = "";
        String name = "";
        public final List<String> issues = new ArrayList<>();

        public Player(UUID uuid, String provider) {
            this.uuid = uuid;
            this.provider = provider == null ? "" : provider;
        }
    }

    public boolean approved;
    public Map<String, String> providers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    public List<Player> players = new ArrayList<>();

    public void prepare(ServerNames directory, Map<UUID, Player> missing, Map<UUID, String> local, Set<String> held) {
        Map<String, Integer> claims = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Player player : missing.values()) {
            String profile = local.get(player.uuid);
            if (profile != null) {
                player.hints.add(profile);
                if (player.provider.isEmpty()) player.provider = "local";
            }
            for (String name : player.hints) claims.merge(directory.storageKey(name), 1, Integer::sum);
        }
        Set<String> reserved = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : held) reserved.add(directory.storageKey(name));
        for (Player player : missing.values()) {
            players.add(player);
            if (!providers.containsKey(player.provider)) player.issues.add("Choose a configured provider");
            if (local.containsKey(player.uuid) != "local".equalsIgnoreCase(player.provider))
                player.issues.add("Check the local profile and recorded provider");
            if (player.hints.size() == 1) {
                player.original = player.hints.iterator()
                    .next();
                player.name = player.original;
            } else {
                player.original = local.getOrDefault(player.uuid, "");
                player.issues.add(player.hints.isEmpty() ? "No recorded name" : "Different names on record");
            }
            for (String name : player.hints) {
                String key = directory.storageKey(name);
                if (directory.isAssignedOrReserved(name) || claims.get(key) > 1 || reserved.contains(key)) {
                    player.issues.add("Name already assigned, reserved or shared: " + name);
                    player.name = "";
                }
            }
        }
    }

    /** Compare with freshly collected evidence, never with the hints supplied by the edited file. */
    public List<Entry> validate(PlayerReview review, ServerNames directory, Map<UUID, Player> missing,
        Map<UUID, String> local, Predicate<String> validName) {
        if (review == null || !review.approved || review.players == null || review.providers == null)
            throw new IllegalArgumentException("Ownership review needs approval.");
        Map<UUID, Player> remaining = new HashMap<>(missing);
        if (!providers.equals(review.providers)) throw new IllegalArgumentException(
            "Providers changed. Move the review aside and restart to regenerate it.");
        List<Entry> result = new ArrayList<>();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Player player : review.players) {
            if (player == null || player.uuid == null || player.provider == null)
                throw new IllegalArgumentException("Incomplete player review");
            Player prior = remaining.remove(player.uuid);
            if (prior == null) throw new IllegalArgumentException("Unknown or repeated UUID " + player.uuid);
            String issuer = providers.get(player.provider);
            String recorded = providers.get(prior.provider);
            if (issuer == null || (recorded != null && !recorded.equals(issuer))
                || "local".equals(issuer) != local.containsKey(player.uuid))
                throw new IllegalArgumentException("Check provider for " + player.uuid);
            if (!validName.test(player.name) || !validName.test(player.original))
                throw new IllegalArgumentException("Check original and server name for " + player.uuid);
            if (directory.isAssignedOrReserved(player.name) || !names.add(directory.storageKey(player.name)))
                throw new IllegalArgumentException("Duplicate server name " + player.name);
            result.add(new Entry(player.uuid, issuer, player.original, player.name));
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException(
            "Review is missing players. Move it aside and restart to regenerate it.");
        return result;
    }
}
