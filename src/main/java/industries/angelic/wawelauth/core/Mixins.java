package industries.angelic.wawelauth.core;

import java.io.IOException;
import java.util.Arrays;

import com.google.common.hash.Hashing;
import com.google.common.io.Files;
import com.gtnewhorizon.gtnhmixins.builders.IBaseTransformer.Phase;
import com.gtnewhorizon.gtnhmixins.builders.IMixins;
import com.gtnewhorizon.gtnhmixins.builders.MixinBuilder;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;

public enum Mixins implements IMixins {

    ACCESSORS(new MixinBuilder("Accessors to vanilla internals").setPhase(Phase.EARLY)
        .addCommonMixins("minecraft.AccessorPlayerProfileCache")
        .addClientMixins(
            "minecraft.AccessorMinecraft",
            "minecraft.AccessorGuiMainMenu",
            "minecraft.AccessorThreadDownloadImageData")
        .addServerMixins("minecraft.AccessorUserList", "minecraft.AccessorUserListEntry")),
    SERVER_AUTH(new MixinBuilder("Logins, player lists, commands and profiles through Wawel Auth").setPhase(Phase.EARLY)
        .addCommonMixins("minecraft.MixinEntityPlayer", "minecraft.MixinEntityPlayerMP")
        .addClientMixins("minecraft.MixinGameSettings")
        .addServerMixins(
            "minecraft.MixinCommandWhitelist",
            "minecraft.MixinCommandBase",
            "minecraft.MixinCommandOp",
            "minecraft.MixinCommandDeOp",
            "minecraft.MixinCommandBanPlayer",
            "minecraft.MixinCommandBanIp",
            "minecraft.MixinCommandDirectLookup",
            "minecraft.MixinCommandHandler",
            "minecraft.MixinCommandPardonPlayer",
            "minecraft.MixinServerConfigurationManagerJoinSync",
            "minecraft.MixinTileEntitySkull",
            "minecraft.MixinDedicatedServerStartup")),
    SESSION_HANDOFF(new MixinBuilder("Hand the session over when joining, and extend server data").setPhase(Phase.EARLY)
        .addClientMixins(
            "minecraft.MixinGuiConnecting",
            "minecraft.MixinFMLClientHandlerChooseAccount",
            "minecraft.MixinNetworkManagerGameplayProxy",
            "minecraft.MixinMinecraftSingleplayerAccount",
            "minecraft.MixinNetHandlerLoginClient",
            "minecraft.AccessorLoginSuccess",
            "minecraft.MixinPlayerControllerMP",
            "minecraft.MixinServerData",
            "minecraft.MixinServerListPersistence",
            "minecraft.MixinNetHandlerPlayClientJoinSync")),
    GUI(new MixinBuilder("Accounts in the server list, LAN games, worlds and chat").setPhase(Phase.EARLY)
        .addClientMixins(
            "minecraft.MixinServerListEntryNormal",
            "minecraft.MixinGuiMultiplayer",
            "minecraft.MixinGuiScreenToast",
            "minecraft.MixinServerConfigurationManagerHostData",
            "minecraft.MixinNetHandlerLoginServerAuthThreadLan",
            "minecraft.MixinServerConfigurationManagerLanSync",
            "minecraft.AccessorIntegratedServer",
            "minecraft.AccessorNetworkSystemEndpoints",
            "minecraft.AccessorServerConfigurationManagerGameType",
            "minecraft.MixinIntegratedServerLan",
            "minecraft.MixinGuiNewChatE4mc",
            "minecraft.MixinGuiShareToLan",
            "minecraft.MixinGuiIngameMenuLan",
            "minecraft.MixinNettyBootstrapBlockedServers",
            "minecraft.MixinGuiSelectWorld",
            "minecraft.MixinGuiSelectWorldList",
            "minecraft.MixinGuiCreateWorld",
            "minecraft.MixinGuiScreenWorldRowClick",
            "minecraft.MixinGuiChat",
            "minecraft.MixinImageBufferDownload",
            "minecraft.compat.ears.MixinImageBufferDownloadEars",
            "minecraft.MixinSkinManager")),
    SKINS(new MixinBuilder("Modern skins and 3D skin layers").setPhase(Phase.EARLY)
        .addClientMixins(
            "minecraft.compat.ears.MixinRenderPlayerEars",
            "minecraft.MixinAbstractClientPlayer",
            "minecraft.compat.ears.MixinLocalTextureLoaderEars")),
    AUTHLIB(new MixinBuilder("Texture verification and profile fetching in authlib").setPhase(Phase.EARLY)
        .addCommonMixins("authlib.MixinYggdrasilGameProfileRepository")
        .addClientMixins("authlib.MixinYggdrasilMinecraftSessionService")),
    EARS_FOAMFIX_EARLY(
        new MixinBuilder("Keep FoamFix's bundled Ears from loading beside standalone Ears").setPhase(Phase.EARLY)
            .addClientMixins("minecraft.compat.ears.MixinMinecraftFoamFix")),
    SERVER_UTILITIES(new MixinBuilder("Server Utilities' heads, player buttons and teams").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.SERVER_UTILITIES)
        .addClientMixins(
            "serverutilities.MixinPlayerHeadIcon",
            "serverutilities.AccessorGuiManagePlayersButtonBase",
            "serverutilities.MixinGuiManagePlayerButtons",
            "serverutilities.MixinGuiTransferOwnershipButton")
        .addServerMixins(
            "serverutilities.MixinUniverse",
            "serverutilities.MixinForgePlayer",
            "serverutilities.MixinForgeTeam")),
    BETTER_QUESTING(new MixinBuilder("Better Questing's names, parties and commands").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.BETTER_QUESTING)
        .addClientMixins("betterquesting.MixinGuiPartyInvite", "betterquesting.MixinGuiPartyManage")
        .addServerMixins(
            "betterquesting.MixinNetNameSync",
            "betterquesting.MixinNetPartySync",
            "betterquesting.MixinNetPartyAction",
            "betterquesting.MixinQuestCommandBase",
            "betterquesting.MixinBQCommandAdmin",
            "betterquesting.MixinBQCopyProgress")),
    GTNHLIB_TEAMS(new MixinBuilder("name@provider in GTNHLib's team commands").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.GTNHLIB_TEAMS)
        .addServerMixins("gtnhlib.MixinTeamCommands", "gtnhlib.MixinTeamCommand", "gtnhlib.MixinTeamCommandsUtils")),
    OPENMODS(new MixinBuilder("name@provider in OpenBlocks' commands").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.OPENMODS)
        .addServerMixins("openmods.MixinCommandUtils")),
    FTB_INVENTORIES(new MixinBuilder("FTB Utilities inventory commands by online UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.FTB_UTILITIES)
        .setApplyIf(Mixins::supportsFtbInventories)
        .addServerMixins("ftbutilities.MixinInventoryCommand")),
    STARTING_INVENTORY(new MixinBuilder("One starter kit per player UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.STARTING_INVENTORY)
        .addServerMixins("startinginventory.MixinStartingInventory")),
    GALACTICRAFT(new MixinBuilder("Galacticraft equipment saves and deferred restores by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.GALACTICRAFT)
        .setApplyIf(Mixins::supportsGalacticraftSaves)
        .addServerMixins(
            "galacticraft.AccessorCommandGCInv",
            "galacticraft.MixinCommandGCInv",
            "galacticraft.MixinGCPlayerStats",
            "galacticraft.MixinGCInvSaveData")),
    HQM_NAMES(new MixinBuilder("Review names from HQM 4.4.4 player and team saves").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.HQM)
        .addServerMixins("hqm.MixinQuestingData")),
    INFINITE_INVO(new MixinBuilder("InfiniteInvo slot unlocks by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.INFINITE_INVO)
        .addServerMixins(
            "infiniteinvo.MixinInvoServer",
            "infiniteinvo.MixinItemUnlockSlot",
            "infiniteinvo.MixinEventHandler")),
    MARICULTURE_MIRROR(new MixinBuilder("Mariculture jewelry and mirror caches by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.MARICULTURE)
        .setApplyIf(
            () -> matchesArtifact("Mariculture", "a46e14f4e6073fb7cf1f139826bf36c93a94a459ef10c103f0b0bf68ef0013b4"))
        .addServerMixins("mariculture.AccessorJewelryConfig", "mariculture.MixinMirrorHelper")),
    NEI_SAVES(new MixinBuilder("NEI player saves and inventory cache by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.NEI_SAVES)
        .setApplyIf(Mixins::supportsNeiSaves)
        .addServerMixins("nei.MixinNEIServerConfig", "nei.MixinPlayerSave")),
    OPENBLOCKS(new MixinBuilder("OpenBlocks' graves belong to player IDs").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.OPENBLOCKS)
        .addCommonMixins("openblocks.MixinTileEntityGrave")),
    OPENBLOCKS_DEATH(new MixinBuilder("Capture grave IDs from GTNH OpenBlocks death snapshots").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.OPENBLOCKS)
        .addRequiredMod(TargetMod.OPENBLOCKS_SNAPSHOT)
        .addServerMixins("openblocks.MixinGraveCallable")),
    BAUBLES_CLASSIC(new MixinBuilder("Baubles 1.0.1.10 equipment and player files by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.BAUBLES_CLASSIC)
        .addServerMixins("baubles.MixinPlayerHandler", "baubles.MixinClassicPlayerFiles")),
    BAUBLES_EXPANDED(new MixinBuilder("Baubles equipment and player files by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.BAUBLES_EXPANDED)
        .addServerMixins(
            "baubles.MixinPlayerHandler",
            "baubles.MixinExpandedPlayerHandler",
            "baubles.MixinEventHandlerEntity")),
    THAUMCRAFT_SAVES(new MixinBuilder("Thaumcraft research files by UUID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.THAUMCRAFT)
        .addServerMixins("thaumcraft.MixinPlayerFiles")),
    TWILIGHT_KEEPING(new MixinBuilder("Twilight Forest Charm of Keeping recovery by player ID").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.TWILIGHT_KEEPING)
        .addServerMixins(
            "twilightforest.MixinTFEventListener",
            "twilightforest.MixinTFPlayerHandler",
            "twilightforest.MixinTFBaublesIntegration")),
    TWILIGHT_KEEPING_2747(
        new MixinBuilder("Finish equipment-only respawns on Twilight Forest 2.7.47").setPhase(Phase.LATE)
            .addRequiredMod(TargetMod.TWILIGHT_KEEPING_2747)
            .addServerMixins("twilightforest.MixinTFRespawnEffect")),
    DIMENSIONAL_DOORS(new MixinBuilder("name@provider in Dimensional Doors' /dd-tp").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.DIMENSIONAL_DOORS)
        .addServerMixins("dimdoors.MixinCommandTeleportPlayer")),
    ET_FUTURUM_ELYTRA(new MixinBuilder("Et Futurum's elytra only with a shown cape").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.ET_FUTURUM)
        .addClientMixins("etfuturum.MixinLayerBetterElytra")),
    EARS(new MixinBuilder("Ears' skins for Wawel Auth profiles").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.EARS)
        .addClientMixins("ears.MixinEarsLegacyHelper")),
    FOAMFIX_EARS(new MixinBuilder("Ears' skins for Wawel Auth profiles in FoamFix's copy of Ears").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.FOAMFIX)
        .addClientMixins("foamfix.MixinFoamFixEarsLegacyHelper")),
    DYNMAP(new MixinBuilder("Dynmap's player faces").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.DYNMAP)
        .addServerMixins(
            "dynmap.MixinDynmapForgePlayer",
            "dynmap.AccessorPlayerFaces",
            "dynmap.MixinDynmapLoadPlayerImages")),
    ARMORED_ARMS(new MixinBuilder("Armored Arms' regular arm renderer").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.ARMORED_ARMS)
        .addClientMixins("armoredarms.MixinEventHandlerWA")),
    CHAT_BUBBLES(new MixinBuilder("Chat Bubbles without account previews").setPhase(Phase.LATE)
        .addRequiredMod(TargetMod.CHAT_BUBBLES)
        .addClientMixins("chatbubbles.MixinChatBubblesMod", "chatbubbles.MixinLiteModChatBubbles"));

    private final MixinBuilder builder;

    // The 1.0.18.3 jar reports 1.0.18.2. The version alone cannot distinguish those releases.
    private static boolean supportsFtbInventories() {
        return matchesArtifact("FTBU", "9784de3286db91b654c1f718dad8bf8b3e5f7940cd661aa3af688b6a98e5c5fe");
    }

    // Both Project Ozone jars declare 3.0.12. Pin the actual Core code that owns the ten-slot layout.
    private static boolean supportsGalacticraftSaves() {
        return matchesArtifact(
            "GalacticraftCore",
            "95498ff89095e492beacff1b34f05a107eec18985b6b2c5f368eca4f824dcd37", // 3.0.12.454
            "8c8b588e9f7199342308d53ad097275aa3999154da0854b4a178a71d65629282", // 3.0.12.498
            "32489c155276596798011f15f27b5ba52fa32272b7065d9707209a10f19a4888", // 3.4.41-GTNH
            "ad4daaf8e68e31c42c19f82e4108f98d83aa51068b603b98569c70d807e8c96f"); // 3.5.10-GTNH
    }

    private static boolean matchesArtifact(String id, String... hashes) {
        ModContainer mod = Loader.instance()
            .getIndexedModList()
            .get(id);
        if (mod == null || mod.getSource() == null
            || !mod.getSource()
                .isFile())
            return false;
        try {
            return Arrays.asList(hashes)
                .contains(
                    Files.asByteSource(mod.getSource())
                        .hash(Hashing.sha256())
                        .toString());
        } catch (IOException e) {
            return false;
        }
    }

    // NEI supplies a custom FML container, so the annotation-based testModVersion cannot see its version.
    private static boolean supportsNeiSaves() {
        ModContainer nei = Loader.instance()
            .getIndexedModList()
            .get("NotEnoughItems");
        if (nei == null || nei.getVersion() == null) return false;
        return switch (nei.getVersion()) {
            case "1.0.4.83", "1.0.4.102", "1.0.4.107", "1.0.5.120", "1.0.5.120-JADED_PATCHED" -> true;
            case "2.4.13-GTNH", "2.8.178-GTNH", "2.9.32-GTNH", "2.9.35-GTNH", "2.9.43-GTNH" -> true;
            default -> false;
        };
    }

    Mixins(MixinBuilder builder) {
        this.builder = builder;
    }

    @Override
    public MixinBuilder getBuilder() {
        return builder;
    }
}
