package industries.angelic.wawelauth.core;

import com.gtnewhorizon.gtnhmixins.builders.ITargetMod;
import com.gtnewhorizon.gtnhmixins.builders.TargetModBuilder;

/** Optional targets of the late mixins, identified by mod ID without loading their classes. */
public enum TargetMod implements ITargetMod {

    ARMORED_ARMS(new TargetModBuilder().setModId("armoredarms")),
    BAUBLES_CLASSIC(versioned("BAUBLES_CLASSIC", "baubles.common.Baubles")),
    BAUBLES_EXPANDED(versioned("BAUBLES_EXPANDED", "baubles.common.Baubles")),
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
    FTB_UTILITIES(versioned("FTB_INVENTORIES", "ftb.utils.mod.FTBU")),
    /** Found by class, as older versions have no teams. */
    GTNHLIB_TEAMS(new TargetModBuilder().setTargetClass("com.gtnewhorizon.gtnhlib.teams.TeamCommandsUtils")),
    GALACTICRAFT(new TargetModBuilder().setTargetClass("micdoodle8.mods.galacticraft.core.GalacticraftCore")),
    HQM(versioned("HQM_NAMES", "hardcorequesting.HardcoreQuesting")),
    INFINITE_INVO(versioned("INFINITE_INVO", "infiniteinvo.core.InfiniteInvo")),
    MARICULTURE(new TargetModBuilder().setTargetClass("mariculture.Mariculture")),
    NEI_SAVES(new TargetModBuilder().setTargetClass("codechicken.nei.NEIServerConfig")),
    OPENBLOCKS(new TargetModBuilder().setTargetClass("openblocks.common.tileentity.TileEntityGrave")),
    OPENBLOCKS_SNAPSHOT(new TargetModBuilder().setTargetClass("openblocks.common.GraveInventorySnapshot")),
    OPENMODS(new TargetModBuilder().setTargetClass("openmods.utils.CommandUtils")),
    /** Found by class too, as some builds use the mod ID ServerUtilities. */
    SERVER_UTILITIES(new TargetModBuilder().setModId("serverutilities")
        .setTargetClass("serverutils.lib.data.Universe")),
    STARTING_INVENTORY(versioned("STARTING_INVENTORY", "bspkrs.startinginventory.fml.StartingInventoryMod")),
    THAUMCRAFT(versioned("THAUMCRAFT_SAVES", "thaumcraft.common.Thaumcraft")),
    TWILIGHT_CLASSIC(versioned("TWILIGHT_CLASSIC", "twilightforest.TwilightForestMod")),
    TWILIGHT_KEEPING(versioned("TWILIGHT_KEEPING", "twilightforest.TwilightForestMod")),
    TWILIGHT_KEEPING_2747(versioned("TWILIGHT_KEEPING_2747", "twilightforest.TwilightForestMod"));

    private static TargetModBuilder versioned(String group, String target) {
        PatchCatalog spec = PatchCatalog.group(group);
        if (!spec.selector.equals("annotation") && !spec.selector.equals("both"))
            throw new IllegalStateException("Expected annotation selector for " + group);
        return new TargetModBuilder().setTargetClass(target)
            .testModVersion(spec.mod, spec::acceptsVersion);
    }

    private final TargetModBuilder builder;

    TargetMod(TargetModBuilder builder) {
        this.builder = builder;
    }

    @Override
    public TargetModBuilder getBuilder() {
        return builder;
    }
}
