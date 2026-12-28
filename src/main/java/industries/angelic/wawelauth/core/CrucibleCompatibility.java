package industries.angelic.wawelauth.core;

import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.launchwrapper.Launch;

/** Select the login worker and status handler together, before FML loads either target. */
final class CrucibleCompatibility {

    private static final String FORGE_WORKER = "minecraft.MixinNetHandlerLoginServerAuthThread";
    private static final String MARKER = "io/github/crucible/bootstrap/CrucibleMetadata.class";
    private static final String DEV_286 = "11987a29b1bd30c4443ad9681fa5aceac0d5e957bc8aae5aa9e597bab9864260";

    private CrucibleCompatibility() {}

    static List<String> select(List<String> mixins) {
        if (!mixins.contains(FORGE_WORKER)) return mixins;
        URL marker = Launch.classLoader.getResource(MARKER);
        if (marker == null) return mixins;
        if (!DEV_286.equals(digest(marker))) {
            throw new IllegalStateException("Unsupported Crucible build. Wawel Auth requires staging-945aae8 dev-286.");
        }
        List<String> selected = new ArrayList<>(mixins);
        selected.set(selected.indexOf(FORGE_WORKER), "crucible.MixinThreadPlayerLookupUUID");
        selected.add("crucible.MixinNetHandlerStatusServer");
        return selected;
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
