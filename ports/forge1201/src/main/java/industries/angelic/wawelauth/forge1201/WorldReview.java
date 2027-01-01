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

    static void apply(Path world, Path root, WorldNames store, List<FallbackServer> providers,
                      LocalHost host) throws IOException {
        var missing = new TreeMap<UUID, Player>();
        collect(world.resolve("playerdata"), ".dat", store, missing);
        collect(world.resolve("playerdata"), ".dat_old", store, missing);
        collect(world.resolve("advancements"), ".json", store, missing);
        collect(world.resolve("stats"), ".json", store, missing);
        readProfiles(root.resolve("banned-players.json"), store, missing, true);
        var grants = new TreeMap<UUID, Player>();
        readProfiles(root.resolve("ops.json"), store, grants, true);
        readProfiles(root.resolve("whitelist.json"), store, grants, true);
        grants.forEach((id, player) -> {
            if (host == null || host.access.issuer(id) == null || missing.containsKey(id))
                missing.computeIfAbsent(id, key -> new Player(key, null)).hints.addAll(player.hints);
        });
        if (missing.isEmpty()) return;
        readProfiles(root.resolve("usercache.json"), store, missing, false);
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
        ServerNames directory = new ServerNames(store);
        plan.prepare(directory, missing, local, Set.of());
        Path file = world.resolve(PATH);
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, JSON.toJson(plan), StandardOpenOption.CREATE_NEW);
        }
        try {
            var review = JSON.fromJson(Files.readString(file), WorldReview.class);
            var approved = plan.validate(review, directory, missing, local, LoginDirectory::validName);
            if (host != null) for (var entry : approved) host.access.require(entry.id, entry.issuer);
            store.importReviewed(approved);
        } catch (JsonParseException | IllegalArgumentException invalid) {
            throw new IOException("Review existing player ownership in " + file + " and restart. " + invalid.getMessage(), invalid);
        }
        Files.move(file, file.resolveSibling("wawelauth-names-imported-" + System.currentTimeMillis() + ".json"));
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

    private static void readProfiles(Path file, WorldNames store, Map<UUID, Player> missing, boolean owners) throws IOException {
        if (Files.notExists(file)) return;
        try {
            Profile[] rows = JSON.fromJson(Files.readString(file), Profile[].class);
            if (rows == null) throw new IOException("Invalid player list in " + file);
            for (Profile row : rows) {
                if (row == null) throw new IOException("Invalid player in " + file);
                UUID id = parse(row.uuid, file);
                if (store.contains(id)) continue;
                Player player = owners ? missing.computeIfAbsent(id, key -> new Player(key, null)) : missing.get(id);
                if (player != null && LoginDirectory.validName(row.name)) player.hints.add(row.name);
            }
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
