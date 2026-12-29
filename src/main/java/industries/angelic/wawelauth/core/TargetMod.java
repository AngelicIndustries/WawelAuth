package industries.angelic.wawelauth.core;

import com.gtnewhorizon.gtnhmixins.builders.ITargetMod;
import com.gtnewhorizon.gtnhmixins.builders.TargetModBuilder;

/** Optional targets of the late mixins, identified by mod ID without loading their classes. */
public enum TargetMod implements ITargetMod {

    ARMORED_ARMS(new TargetModBuilder().setModId("armoredarms")),
    BAUBLES_CLASSIC(new TargetModBuilder().setTargetClass("baubles.common.Baubles")
        .testModVersion("Baubles", "1.0.1.10")),
    BAUBLES_EXPANDED(new TargetModBuilder().setTargetClass("baubles.common.Baubles")
        .testModVersion("Baubles", version -> "2.2.30-GTNH".equals(version) || "2.3.2-GTNH".equals(version))),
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
    FTB_UTILITIES(new TargetModBuilder().setTargetClass("ftb.utils.mod.FTBU")
        .testModVersion("FTBU", "1.0.18.2")),
    /** Found by class, as older versions have no teams. */
    GTNHLIB_TEAMS(new TargetModBuilder().setTargetClass("com.gtnewhorizon.gtnhlib.teams.TeamCommandsUtils")),
    GALACTICRAFT(new TargetModBuilder().setTargetClass("micdoodle8.mods.galacticraft.core.GalacticraftCore")
        .testModVersion("GalacticraftCore", version -> "3.4.41-GTNH".equals(version) || "3.5.10-GTNH".equals(version))),
    HQM(new TargetModBuilder().setTargetClass("hardcorequesting.HardcoreQuesting")
        .testModVersion("HardcoreQuesting", "4.4.4")),
    INFINITE_INVO(new TargetModBuilder().setTargetClass("infiniteinvo.core.InfiniteInvo")
        .testModVersion("infiniteinvo", "1.0.52")),
    MARICULTURE(new TargetModBuilder().setTargetClass("mariculture.Mariculture")),
    NEI_SAVES(new TargetModBuilder().setTargetClass("codechicken.nei.NEIServerConfig")),
    OPENBLOCKS(new TargetModBuilder().setTargetClass("openblocks.common.tileentity.TileEntityGrave")),
    OPENBLOCKS_SNAPSHOT(new TargetModBuilder().setTargetClass("openblocks.common.GraveInventorySnapshot")),
    OPENMODS(new TargetModBuilder().setTargetClass("openmods.utils.CommandUtils")),
    /** Found by class too, as some builds use the mod ID ServerUtilities. */
    SERVER_UTILITIES(new TargetModBuilder().setModId("serverutilities")
        .setTargetClass("serverutils.lib.data.Universe")),
    STARTING_INVENTORY(new TargetModBuilder().setTargetClass("bspkrs.startinginventory.fml.StartingInventoryMod")
        .testModVersion("StartingInventory", "1.7.10.r03")),
    THAUMCRAFT(new TargetModBuilder().setTargetClass("thaumcraft.common.Thaumcraft")
        .testModVersion("Thaumcraft", "4.2.3.5")),
    TWILIGHT_KEEPING(new TargetModBuilder().setTargetClass("twilightforest.TwilightForestMod")
        .testModVersion(
            "TwilightForest",
            version -> "2.7.47".equals(version) || "2.8.8".equals(version) || "2.8.10".equals(version))),
    TWILIGHT_KEEPING_2747(new TargetModBuilder().setTargetClass("twilightforest.TwilightForestMod")
        .testModVersion("TwilightForest", "2.7.47"));

    private final TargetModBuilder builder;

    TargetMod(TargetModBuilder builder) {
        this.builder = builder;
    }

    @Override
    public TargetModBuilder getBuilder() {
        return builder;
    }
}
