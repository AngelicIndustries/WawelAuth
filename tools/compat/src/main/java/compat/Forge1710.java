package compat;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.tree.MethodInsnNode;

/** Forge production (SRG) and development (MCP) names. Match the complete call signature. */
final class Forge1710 {
    private static final String PLAYER = "net/minecraft/entity/player/EntityPlayer";
    private static final String SENDER = "net/minecraft/command/ICommandSender";
    private static final String PROFILE = "com/mojang/authlib/GameProfile";
    private static final String SKIN = "net/minecraft/client/resources/SkinManager";
    private static final String TEXTURE = "Lcom/mojang/authlib/minecraft/MinecraftProfileTexture";
    private static final String DISPATCHER = "com/mojang/brigadier/CommandDispatcher";
    private static final String COMMAND = "Lnet/minecraft/command/ICommand;";
    private static final Map<String, String> CALLS = new HashMap<>();

    static {
        for (String owner : Set.of(PLAYER, PLAYER + "MP", SENDER, "net/minecraft/client/entity/EntityPlayerSP",
                "net/minecraft/client/entity/EntityClientPlayerMP", "net/minecraft/client/entity/AbstractClientPlayer",
                "net/minecraftforge/common/util/FakePlayer")) {
            call("name", owner, "()Ljava/lang/String;", "getCommandSenderName", "func_70005_c_");
            call("uuid", owner, "()Ljava/util/UUID;", "getUniqueID", "func_110124_au");
        }
        call("name", PROFILE, "()Ljava/lang/String;", "getName");
        call("uuid", PROFILE, "()Ljava/util/UUID;", "getId");
        call("profile.create", PROFILE, "(Ljava/util/UUID;Ljava/lang/String;)V", "<init>");
        call("player.lookup", "net/minecraft/server/management/ServerConfigurationManager",
                "(Ljava/lang/String;)L" + PLAYER + "MP;", "getPlayerByUsername", "func_152612_a");
        call("player.lookup", "net/minecraft/server/management/PlayerProfileCache",
                "(Ljava/lang/String;)L" + PROFILE + ";", "getGameProfileForUsername", "func_152655_a");
        call("player.lookup", "net/minecraft/command/CommandBase",
                "(L" + SENDER + ";Ljava/lang/String;)L" + PLAYER + "MP;", "getPlayer", "func_82359_c");
        for (String world : Set.of("World", "WorldServer")) {
            call("player.lookup", "net/minecraft/world/" + world, "(Ljava/lang/String;)L" + PLAYER + ";",
                    "getPlayerEntityByName", "func_72924_a");
        }
        call("skin.resolve", SKIN, "(L" + PROFILE + ";)Ljava/util/Map;", "func_152788_a", "loadSkinFromCache");
        String callback = "L" + SKIN + "$SkinAvailableCallback;";
        call("skin.resolve", SKIN, "(L" + PROFILE + ";" + callback + "Z)V", "func_152790_a", "loadProfileTextures");
        String textureArgs = "(" + TEXTURE + ";" + TEXTURE + "$Type;";
        String resource = ")Lnet/minecraft/util/ResourceLocation;";
        call("skin.resolve", SKIN, textureArgs + resource, "loadSkin", "func_152792_a");
        call("skin.resolve", SKIN, textureArgs + callback + resource, "loadSkin", "func_152789_a");
        call("skin.resolve", "net/minecraft/client/entity/AbstractClientPlayer", "(Ljava/lang/String;" + resource,
                "getLocationSkin", "func_110311_f");
        call("command.forge", "cpw/mods/fml/common/event/FMLServerStartingEvent", "(" + COMMAND + ")V",
                "registerServerCommand");
        for (String owner : Set.of("CommandHandler", "ServerCommandManager")) {
            call("command.forge", "net/minecraft/command/" + owner, "(" + COMMAND + ")" + COMMAND,
                    "registerCommand", "func_71560_a");
        }
        call("dispatcher", "com/gtnewhorizon/gtnhlib/brigadier/BrigadierApi", "()L" + DISPATCHER + ";",
                "getCommandDispatcher");
        call("dispatcher.root", DISPATCHER, "()Lcom/mojang/brigadier/tree/RootCommandNode;", "getRoot");
        call("command.brigadier", DISPATCHER, "(Lcom/mojang/brigadier/builder/LiteralArgumentBuilder;)"
                + "Lcom/mojang/brigadier/tree/LiteralCommandNode;", "register");
    }

    private static void call(String rule, String owner, String descriptor, String... names) {
        for (String name : names) CALLS.put(owner + "." + name + descriptor, rule);
    }

    static String match(MethodInsnNode call) {
        return CALLS.get(call.owner + "." + call.name + call.desc);
    }

    static boolean writesTag(MethodInsnNode call) {
        if (!call.owner.equals("net/minecraft/nbt/NBTTagCompound")) return false;
        return switch (call.name) {
            case "setString", "func_74778_a" -> call.desc.equals("(Ljava/lang/String;Ljava/lang/String;)V");
            case "setLong", "func_74772_a" -> call.desc.equals("(Ljava/lang/String;J)V");
            default -> false;
        };
    }
}
