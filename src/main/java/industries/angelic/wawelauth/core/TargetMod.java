package industries.angelic.wawelauth.core;

import com.gtnewhorizon.gtnhmixins.builders.ITargetMod;
import com.gtnewhorizon.gtnhmixins.builders.TargetModBuilder;

/** Optional targets of the late mixins, identified by mod ID without loading their classes. */
public enum TargetMod implements ITargetMod {

    ARMORED_ARMS(new TargetModBuilder().setModId("armoredarms")),
    /** Found by class too, as some builds use the mod ID BetterQuesting. */
    BETTER_QUESTING(new TargetModBuilder().setModId("betterquesting")
        .setTargetClass("betterquesting.network.handlers.NetNameSync")),
    CHAT_BUBBLES(new TargetModBuilder().setModId("chatbubbles")),
    /** Found by class, as other forks have the same mod ID and other commands. */
    DIMENSIONAL_DOORS(new TargetModBuilder().setTargetClass("org.dimdev.dimdoors.commands.CommandTeleportPlayer")),
    /** Found by class too, as Dynmap's builds use the mod IDs Dynmap and gtnh-web-map as well. */
    DYNMAP(new TargetModBuilder().setModId("dynmap")
        .setTargetClass("org.dynmap.PlayerFaces")),
    EARS(new TargetModBuilder().setModId("ears")),
    ET_FUTURUM(new TargetModBuilder().setModId("etfuturum")),
    FOAMFIX(new TargetModBuilder().setModId("foamfix")),
    /** Found by class, as older versions have no teams. */
    GTNHLIB_TEAMS(new TargetModBuilder().setTargetClass("com.gtnewhorizon.gtnhlib.teams.TeamCommandsUtils")),
    OPENBLOCKS(new TargetModBuilder().setTargetClass("openblocks.common.tileentity.TileEntityGrave")),
    OPENBLOCKS_SNAPSHOT(new TargetModBuilder().setTargetClass("openblocks.common.GraveInventorySnapshot")),
    OPENMODS(new TargetModBuilder().setTargetClass("openmods.utils.CommandUtils")),
    /** Found by class too, as some builds use the mod ID ServerUtilities. */
    SERVER_UTILITIES(new TargetModBuilder().setModId("serverutilities")
        .setTargetClass("serverutils.lib.data.Universe"));

    private final TargetModBuilder builder;

    TargetMod(TargetModBuilder builder) {
        this.builder = builder;
    }

    @Override
    public TargetModBuilder getBuilder() {
        return builder;
    }
}
