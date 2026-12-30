package industries.angelic.wawelauth.core;

import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.launchwrapper.Launch;
import net.minecraftforge.common.ForgeVersion;

import cpw.mods.fml.relauncher.FMLInjectionData;
import cpw.mods.fml.relauncher.FMLLaunchHandler;
import industries.angelic.wawelauth.WawelAuth;

/** Resolve from loader evidence once, then check transformed classes before the server starts. */
public final class ServerPatches {

    public static final boolean PROXY_BACKEND = Boolean.getBoolean("wawelauth.proxyBackend");
    private static final String MARKER = "io/github/crucible/bootstrap/CrucibleMetadata.class";
    private static final Set<ServerPatchPlan.Hook> USED = ConcurrentHashMap.newKeySet();
    private static ServerPatchPlan selected;
    private static IllegalStateException unsupported;
    private static boolean crucible;

    public interface StartupGuard {
    }

    private ServerPatches() {}

    static List<String> select(List<String> base) {
        if (!FMLLaunchHandler.side()
            .isServer()) return base;
        URL marker = Launch.classLoader.getResource(MARKER);
        crucible = marker != null;
        boolean bukkit = Launch.classLoader.getResource("org/bukkit/craftbukkit/v1_7_R4/CraftServer.class") != null;
        try {
            selected = ServerPatchPlan.resolve(
                (String) FMLInjectionData.data()[4],
                ForgeVersion.getVersion(),
                bukkit,
                marker == null ? null : digest(marker));
            List<String> mixins = selected.install(base);
            if (PROXY_BACKEND) {
                mixins.add("minecraft.MixinBackendPeer");
                mixins.add("minecraft.MixinBackendLogin");
                mixins.add("minecraft.MixinBackendTick");
                mixins.add("minecraft.MixinBackendAdmission");
            }
            return mixins;
        } catch (IllegalStateException e) {
            // GTNHMixins can catch selection failures and discard the entire early list.
            // Keep the independent startup guard so the server can refuse before world load.
            unsupported = e;
            return base;
        }
    }

    public static void requireStartupGuard() {
        if (!StartupGuard.class.isAssignableFrom(net.minecraft.server.dedicated.DedicatedServer.class)) {
            throw new IllegalStateException("Missing required WA startup guard on DedicatedServer");
        }
    }

    public static void verify(boolean enabled) {
        // Only reviewed Crucible builds are supported, even when the WA module is off.
        if (unsupported != null && (crucible || enabled)) throw unsupported;
        if (!enabled) return;
        if (selected == null) throw new IllegalStateException("Missing dedicated server patch plan");
        for (ServerPatchPlan.Hook hook : selected.hooks) {
            hook.verify(Launch.classLoader);
            WawelAuth.LOG.info("[Patches] Verified {} {} on {}", selected.build, hook.id, hook.target);
        }
    }

    /** One receipt per operation per process. Class transformation alone cannot prove a worker actually ran. */
    public static void executed(ServerPatchPlan.Hook hook) {
        if (!USED.add(hook)) return;
        if (!selected.hooks.contains(hook)) throw new IllegalStateException("Unexpected dedicated patch " + hook);
        WawelAuth.LOG.info("[Patches] Executed {} {} on {}", selected.build, hook.id, hook.target);
    }

    private static String digest(URL resource) {
        try {
            URL jar = ((JarURLConnection) resource.openConnection()).getJarFileURL();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = Files.newInputStream(Paths.get(jar.toURI()))) {
                byte[] buffer = new byte[16384];
                int size;
                while ((size = stream.read(buffer)) != -1) digest.update(buffer, 0, size);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b & 255));
            return hex.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot verify the Crucible server jar", ex);
        }
    }
}
