package industries.angelic.wawelauth.compat;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.core.PatchCatalog;

/** HQM loads the overworld before FMLServerStarting. Keep its live views for operator previews. */
public final class HqmLegacyNames {

    private static File loadedWorld;
    private static Set<String> players;
    private static List<?> teams;

    private HqmLegacyNames() {}

    public static void loaded(File world, boolean failed, Set<String> names, List<?> roster) {
        loadedWorld = world;
        players = failed ? null : names;
        teams = failed ? null : roster;
    }

    public static void clear() {
        loadedWorld = null;
        players = null;
        teams = null;
    }

    public static void collect(File world, Consumer<String> found) throws IOException {
        if (loadedWorld == null) {
            if (!new File(world, "HardcoreQuesting/players.dat").exists()) return;
            ModContainer hqm = Loader.instance()
                .getIndexedModList()
                .get("HardcoreQuesting");
            if (hqm != null && PatchCatalog.acceptsVersion("HQM_NAMES", hqm.getVersion()))
                throw new IOException("HQM did not supply the player roster for " + world);
            WawelAuth.LOG.warn(
                "HQM progress found without a supported HQM version. Review it manually before admitting players.");
            return;
        }
        if (!world.getCanonicalFile()
            .equals(loadedWorld.getCanonicalFile()))
            throw new IOException("HQM loaded " + loadedWorld + " instead of " + world);
        if (players == null) throw new IOException("HQM could not read HardcoreQuesting/players.dat");
        players.forEach(found);
        try {
            for (Object team : teams) {
                List<?> members = (List<?>) team.getClass()
                    .getMethod("getPlayers")
                    .invoke(team);
                for (Object member : members) {
                    // Outstanding invitations carry no progress.
                    if ((Boolean) member.getClass()
                        .getMethod("isInTeam")
                        .invoke(member)) {
                        found.accept(
                            (String) member.getClass()
                                .getMethod("getName")
                                .invoke(member));
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IOException("Cannot read the HQM team roster", e);
        }
    }
}
