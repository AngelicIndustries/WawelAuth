package industries.angelic.wawelauth.wawelclient;

import java.lang.reflect.Field;

import net.minecraft.client.Minecraft;

import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService;

final class LegacyLauncherProvider {

    private LegacyLauncherProvider() {}

    static String host() {
        String host = LauncherProvider.overrideHost();
        return host == null ? authlibSessionHost() : host;
    }

    /**
     * The session server the loaded authlib talks to, when it isn't Mojang's: some launchers ship an authlib with
     * another provider's addresses in it instead of using authlib-injector. Ely.by's authlib 1.5 keeps the address in
     * a static {@code BASE_URL}; the modern one Legacy Launcher puts on 1.7.10 keeps it on the session service.
     */
    private static String authlibSessionHost() {
        String url = stringField(YggdrasilMinecraftSessionService.class, null, "BASE_URL");
        if (url == null) {
            try {
                MinecraftSessionService service = Minecraft.getMinecraft()
                    .func_152347_ac();
                if (service instanceof YggdrasilMinecraftSessionService) {
                    url = stringField(YggdrasilMinecraftSessionService.class, service, "baseUrl");
                }
            } catch (RuntimeException | LinkageError ignored) {}
        }
        String host = LauncherProvider.extractHost(url);
        return host == null || host.equals("sessionserver.mojang.com") ? null : host;
    }

    private static String stringField(Class<?> owner, Object target, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(target);
            return value instanceof String ? (String) value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }
}
