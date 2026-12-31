package industries.angelic.wawelauth.client;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.gui.AccountNavigator;
import industries.angelic.wawelauth.client.gui.StandaloneServerDropScreen;

/** File drops go to the texture editor. Server URIs must be confirmed from a menu. */
@SideOnly(Side.CLIENT)
public final class WindowDropHandler {

    private static final String URI_SCHEME = "wawelauth-server";
    private static final String URI_ACTION = "add";

    private WindowDropHandler() {}

    public static void register() {
        if (!Loader.isModLoaded("lwjgl3ify")) return;
        try {
            Class.forName("org.lwjgl.sdl.SDL_EventFilterI", false, WindowDropHandler.class.getClassLoader());
            SdlDropEvents.register();
        } catch (ClassNotFoundException | LinkageError ignored) {
            // LWJGL 2 and older releases of lwjgl3ify do not have SDL3 drop events.
        }
    }

    static void begin() {
        if (!isOnServerAddScreen()) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayGuiScreen(new StandaloneServerDropScreen(mc.currentScreen));
    }

    static void pulse() {
        if (Minecraft.getMinecraft().currentScreen instanceof StandaloneServerDropScreen drop) drop.pulse();
    }

    static void complete(String text, String file) {
        if (!(Minecraft.getMinecraft().currentScreen instanceof StandaloneServerDropScreen drop)) {
            if (file != null) AccountNavigator.dropTexture(new java.io.File(file));
            return;
        }
        ServerAddRequest request = startsWithServerUri(text) ? parseServerUri(text) : null;
        if (request == null || !request.canDisplayAddress()) drop.dismissHint();
        else drop.confirm(request.name, request.address);
    }

    private static boolean isOnServerAddScreen() {
        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        return screen instanceof GuiMainMenu || screen instanceof GuiMultiplayer;
    }

    // -- URI parsing --

    static ServerAddRequest parseServerUri(String text) {
        try {
            URI uri = new URI(text.trim());
            if (!URI_SCHEME.equals(uri.getScheme())) return null;
            if (!URI_ACTION.equals(uri.getAuthority())) return null;

            Map<String, String> params = parseQuery(uri.getRawQuery());
            String name = params.get("name");
            String address = params.get("address");
            if (name == null || name.isEmpty() || address == null || address.isEmpty()) return null;

            return new ServerAddRequest(name, address);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean startsWithServerUri(String text) {
        return text != null && text.trim()
            .startsWith(URI_SCHEME + "://");
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        if (query == null || query.isEmpty()) return result;
        try {
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String key = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                result.put(key, value);
            }
        } catch (UnsupportedEncodingException e) {
            // UTF-8 is always supported
        }
        return result;
    }

    // -- Types --

    static final class ServerAddRequest {

        final String name;
        final String address;

        ServerAddRequest(String name, String address) {
            this.name = name;
            this.address = address;
        }

        /** Bound the confirmation's wrapped text to a handshake host and optional port, with no hidden formatting. */
        boolean canDisplayAddress() {
            if (address.length() > 255 + 6) return false;
            for (int i = 0; i < address.length(); i++) {
                char c = address.charAt(i);
                if (c == '\u00a7' || Character.isWhitespace(c) || Character.isISOControl(c)) return false;
            }
            return true;
        }
    }
}
