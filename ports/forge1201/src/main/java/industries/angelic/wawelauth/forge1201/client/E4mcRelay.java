package industries.angelic.wawelauth.forge1201.client;

import java.lang.reflect.Field;

import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelclient.lan.E4mcSession;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import net.minecraftforge.fml.ModList;

/** Optional Forge e4mc 5/6 bridge. The address belongs to a single QUIC connection, never to a world. */
public final class E4mcRelay {
    private static final AttributeKey<String> DOMAIN = AttributeKey.valueOf("wawelauth:e4mc_domain");
    private static final String ASSIGNMENT =
        "link.e4mc.QuiclimeSession$ControlMessageCodec$DomainAssignmentCompleteMessageClientbound";

    private E4mcRelay() {}

    public static void assigned(Channel channel, Object message) {
        if (!ASSIGNMENT.equals(message.getClass().getName())) return;
        try {
            String domain = (String) read(message, "domain");
            if (domain != null && domain.length() <= 253 && domain.matches("[a-zA-Z0-9.-]+")) {
                channel.attr(DOMAIN).set(domain);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogUtils.getLogger().warn("Cannot read the e4mc domain assignment", e);
        }
    }

    private static Object read(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    // 5.5 predates hidden domains. If a newer config cannot be read, keep the address private.
    private static boolean hidden() {
        if (!ModList.get().isLoaded("e4mc")) return false;
        try {
            var config = Class.forName("link.e4mc.Config");
            Field option = config.getField("hideDomainInChat");
            var value = option.get(config.getField("INSTANCE").get(null));
            return !Boolean.FALSE.equals(option.getType().getMethod("value").invoke(value));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    record Address(Channel channel, String domain, boolean hidden) {}

    static Address address() {
        try {
            if (!ModList.get().isLoaded("e4mc") && !ModList.get().isLoaded("e4mc_minecraft")) return null;
            Object session = E4mcSession.active();
            if (session == null) return null;
            if (!(read(session, "quicChannel") instanceof Channel channel) || !channel.isActive()) return null;
            String domain = channel.attr(DOMAIN).get();
            return domain == null ? null : new Address(channel, domain, hidden());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Mirror e4mc's ServerConnectionListener.stop hook without stopping the host's local transport. */
    public static boolean stop() {
        try {
            E4mcSession.stop();
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LogUtils.getLogger().warn("Cannot stop e4mc sharing", e);
            return false;
        }
    }
}
