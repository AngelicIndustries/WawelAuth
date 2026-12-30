package industries.angelic.wawelauth.wawelserver;

import java.util.Set;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent.CustomPacketRegistrationEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.relauncher.Side;
import io.netty.util.AttributeKey;
import io.netty.util.AttributeMap;

/** The client can use the login reply's name for its own player, including after respawn. */
public final class AssignedNameSupport {

    static final String CHANNEL = "WAUTH|NAME1";
    private static final AttributeKey<Boolean> SUPPORTED = new AttributeKey<>("wawelauth:assignedNameSupport");

    private AssignedNameSupport() {}

    public static void register(Side side) {
        if (side.isClient()) {
            // FML sends REGISTER before ClientHello. No custom packet or version comparison is needed.
            NetworkRegistry.INSTANCE.newEventDrivenChannel(CHANNEL);
        } else {
            FMLCommonHandler.instance()
                .bus()
                .register(new AssignedNameSupport());
        }
    }

    @SubscribeEvent
    public void onRegistration(CustomPacketRegistrationEvent<?> event) {
        if (event.side.isServer()) record(event.manager.channel(), event.operation, event.registrations);
    }

    static void record(AttributeMap channel, String operation, Set<String> registrations) {
        if (registrations.contains(CHANNEL)) {
            channel.attr(SUPPORTED)
                .set("REGISTER".equals(operation));
        }
    }

    static boolean supported(AttributeMap channel) {
        return Boolean.TRUE.equals(
            channel.attr(SUPPORTED)
                .get());
    }

    static String refusal(AttributeMap channel, String clientName, String assignedName) {
        if (assignedName.equals(clientName) || supported(channel)) return null;
        // Clients missing this feature also lack its translation keys.
        return "This server calls you " + assignedName + ". Install or update Wawel Auth to join with this name.";
    }
}
