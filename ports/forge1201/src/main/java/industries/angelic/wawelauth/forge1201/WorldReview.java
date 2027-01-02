package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelcore.identity.PlayerReview;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;

/** Vanilla saves identify players by UUID but do not record which service verified them. */
final class WorldReview extends PlayerReview {
    static final String PATH = "data/wawelauth-names-review.json";
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final String instructions = "Back up the world. Verify each UUID independently. Choose a provider key "
        + "from providers, fill original with the player's provider username and name with the unique in-game name. "
        + "The hints are not proof of ownership. Set approved to true and restart. "
        + "To regenerate, move this review aside and restart.";

    static Map<String, String> apply(Path world, Path root, WorldNames store, List<FallbackServer> providers,
                                     LocalHost host, AccessBindings bindings) throws IOException {
        var missing = new TreeMap<UUID, Player>();
        collect(world.resolve("playerdata"), ".dat", store, missing);
        collect(world.resolve("playerdata"), ".dat_old", store, missing);
        collect(world.resolve("advancements"), ".json", store, missing);
        collect(world.resolve("stats"), ".json", store, missing);
        // An issuer pin belongs to one saved list. A ban cannot vouch for an imported op entry.
        var lists = Map.of(ProviderAwareUserListType.BANS, "banned-players.json",
            ProviderAwareUserListType.OPS, "ops.json", ProviderAwareUserListType.WHITELIST, "whitelist.json");
        ServerNames directory = new ServerNames(store);
        for (var list : lists.entrySet()) {
            var rows = readProfiles(root.resolve(list.getValue()));
            bindings.retain(list.getKey(), rows.keySet());
            for (var id : rows.keySet()) {
                if (store.contains(id)) continue;
                if (!bindings.pinned(list.getKey(), id)) missing.computeIfAbsent(id, key -> new Player(key, null));
                hint(missing.get(id), rows.get(id));
            }
        }
        var board = ScoreboardData.read(world);
        board.recordedNames().forEach((id, name) -> {
            if (!store.contains(id)) missing.computeIfAbsent(id, key -> new Player(key, null)).hints.add(name);
        });
        try {
            for (var owner : directory.entries()) {
                bindings.require(owner.id, owner.issuer);
                board.checkDestination(owner);
            }
            if (missing.isEmpty()) return board.moves(directory::find);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Check scoreboard.dat and the WA name directory. " + invalid.getMessage(), invalid);
        }
        readProfiles(root.resolve("usercache.json")).forEach((id, name) -> hint(missing.get(id), name));
        var plan = new WorldReview();
        var local = new HashMap<UUID, String>();
        if (host != null) {
            plan.providers.put("local", "local");
            for (var id : missing.keySet()) {
                String name = host.localName(id);
                if (name != null) local.put(id, name);
            }
        }
        for (var provider : providers) {
            String key = provider.getName();
            if (key == null || key.isBlank() || plan.providers.containsKey(key)) key = provider.getSessionServerUrl();
            if (plan.providers.putIfAbsent(key, provider.getSessionServerUrl()) != null)
                throw new IOException("Use distinct provider names for the ownership review");
        }
        plan.prepare(directory, missing, local, Set.of());
        Path file = world.resolve(PATH);
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, JSON.toJson(plan), StandardOpenOption.CREATE_NEW);
        }
        Map<String, String> moves;
        try {
            var review = JSON.fromJson(Files.readString(file), WorldReview.class);
            var approved = plan.validate(review, directory, missing, local, LoginDirectory::validName);
            var proposed = new HashMap<UUID, ServerNames.Entry>();
            for (var entry : approved) {
                bindings.require(entry.id, entry.issuer);
                board.checkDestination(entry);
                proposed.put(entry.id, entry);
            }
            moves = board.moves(id -> proposed.getOrDefault(id, directory.find(id)));
            store.importReviewed(approved);
        } catch (JsonParseException | IllegalArgumentException invalid) {
            throw new IOException("Review existing player ownership in " + file + " and restart. " + invalid.getMessage(), invalid);
        }
        Files.move(file, file.resolveSibling("wawelauth-names-imported-" + System.currentTimeMillis() + ".json"));
        return moves;
    }

    private static void collect(Path folder, String suffix, WorldNames store, Map<UUID, Player> missing) throws IOException {
        if (Files.notExists(folder)) return;
        try (var files = Files.newDirectoryStream(folder, "*" + suffix)) {
            for (Path path : files) {
                String file = path.getFileName().toString();
                UUID id = parse(file.substring(0, file.length() - suffix.length()), path);
                if (!store.contains(id)) missing.computeIfAbsent(id, key -> new Player(key, null));
            }
        }
    }

    private record Profile(String uuid, String name) {}

    private static void hint(Player player, String name) {
        if (player != null && LoginDirectory.validName(name)) player.hints.add(name);
    }

    private static Map<UUID, String> readProfiles(Path file) throws IOException {
        if (Files.notExists(file)) return Map.of();
        var names = new HashMap<UUID, String>();
        try {
            Profile[] rows = JSON.fromJson(Files.readString(file), Profile[].class);
            if (rows == null) throw new IOException("Invalid player list in " + file);
            for (Profile row : rows) {
                if (row == null) throw new IOException("Invalid player in " + file);
                names.put(parse(row.uuid, file), row.name);
            }
            return names;
        } catch (JsonParseException failure) {
            throw new IOException("Invalid player list in " + file, failure);
        }
    }

    private static UUID parse(String text, Path file) throws IOException {
        try {
            UUID id = UUID.fromString(text == null ? "" : text);
            if (id.toString().equalsIgnoreCase(text)) return id;
        } catch (IllegalArgumentException ignored) {}
        throw new IOException("Unrecognized player UUID in " + file);
    }
}
