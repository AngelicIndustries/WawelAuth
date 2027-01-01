package industries.angelic.wawelauth.wawelclient;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import industries.angelic.wawelauth.client.gui.ServerBadge;
import industries.angelic.wawelauth.client.gui.ServerTooltipText;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

public class ServerTooltipTest {

    @Test
    public void badgeTargetsRemainDistinctWhenScrolledAndResized() {
        ServerBadge badge = new ServerBadge();
        for (int i : new int[] { 0, 17, 80 }) {
            badge.layout(10, 100 - i, 300 + i);
            Assert.assertTrue(badge.castle(276 + i, 110 - i));
            Assert.assertFalse(badge.castle(292 + i, 110 - i));
            Assert.assertTrue(badge.head(252 + i, 112 - i));
            Assert.assertFalse(badge.head(264 + i, 112 - i));
            Assert.assertTrue(badge.status(266 + i, 114 - i));
            Assert.assertFalse(badge.status(274 + i, 114 - i));
        }
    }

    @Test
    public void serverTextCannotInjectExtraLinesAndDetailsStayOptional() {
        UUID id = UUID.randomUUID();
        String name = "A\nB§4";
        Assert.assertEquals("§fA B 4", ServerTooltipText.head(name, id, null, false));
        Assert.assertTrue(
            ServerTooltipText.head(name, id, null, true)
                .contains(id.toString()));
        ServerTooltip tooltip = new ServerTooltip(
            ping("'acceptedAuthServerUrls':['" + AUTH + "']"),
            null,
            Collections.emptyList());
        for (boolean shift : new boolean[] { true, false }) {
            String label = ServerTooltipText.format(
                tooltip,
                name,
                id,
                null,
                null,
                false,
                false,
                shift,
                (line, width) -> line.substring(0, Math.min(line.length(), width)),
                100,
                240);
            Assert.assertEquals("§fA B 4", label.split("\n")[1]);
            Assert.assertEquals(shift, label.contains(AUTH));
        }
    }

    private static final String AUTH = "https://authserver.mojang.com";

    private static ServerCapabilities ping(String fields) {
        JsonObject payload = new JsonParser().parse("{" + fields.replace('\'', '"') + "}")
            .getAsJsonObject();
        return ServerCapabilities.fromPayload(payload, 1L);
    }

    private static ClientProvider provider(String name, String auth) {
        ClientProvider provider = new ClientProvider();
        provider.setName(name);
        provider.setAuthServerUrl(auth);
        return provider;
    }

    @Test
    public void sharedAuthUrlUsesAdvertisedSessionRegardlessOfProviderOrder() {
        String url = "https://example.org/drasl/authserver";
        String session = "https://example.org/drasl/sessionserver";
        ClientProvider microsoft = provider("Mojang", url);
        microsoft.setSessionServerUrl("https://sessionserver.mojang.com");
        ClientProvider drasl = provider("Angelic Drasl", url);
        drasl.setSessionServerUrl(session);
        ServerCapabilities ping = ping(
            "'acceptedProviderDescriptors':[{'name':'Drasl','authServerUrl':'" + url
                + "','sessionServerUrl':'"
                + session
                + "/'}]");
        for (List<ClientProvider> providers : Arrays
            .asList(Arrays.asList(microsoft, drasl), Arrays.asList(drasl, microsoft))) {
            ServerTooltip active = new ServerTooltip(ping, "Angelic Drasl", providers);
            Assert.assertEquals("Angelic Drasl", active.providers.get(0).name);
            Assert.assertTrue(active.providers.get(0).selected);
            Assert.assertFalse(new ServerTooltip(ping, "Mojang", providers).providers.get(0).selected);
            ServerTooltip ambiguous = new ServerTooltip(
                ping("'acceptedAuthServerUrls':['" + url + "']"),
                "Mojang",
                providers);
            Assert.assertFalse(ambiguous.providers.get(0).selected);
            Assert.assertEquals("example.org", ambiguous.providers.get(0).name);
        }
    }

    @Test
    public void sessionOnlyIssuersAppearInOrderAndSharedAuthUrlsDoNotMergeThem() {
        String url = "https://example.org/authserver";
        String session = "https://example.org/South/session";
        ClientProvider known = provider("South", url);
        known.setSessionServerUrl(session);
        ServerCapabilities ping = ping(
            "'acceptedAuthServerUrls':['" + url
                + "'],'acceptedProviderDescriptors':["
                + "{'name':'North','authServerUrl':'"
                + url
                + "','sessionServerUrl':'https://example.org/North/session'},"
                + "{'name':'Studio','sessionServerUrl':'https://example.org/Studio/session'},"
                + "{'name':'South','authServerUrl':'"
                + url
                + "','sessionServerUrl':'"
                + session
                + "/'}]");
        ServerTooltip tooltip = new ServerTooltip(ping, "South", Collections.singletonList(known));
        Assert.assertEquals(3, tooltip.providers.size());
        Assert.assertEquals("North", tooltip.providers.get(0).name);
        Assert.assertFalse(tooltip.providers.get(0).selected);
        Assert.assertEquals("Studio", tooltip.providers.get(1).name);
        Assert.assertEquals("https://example.org/Studio/session", tooltip.providers.get(1).endpoint);
        Assert.assertTrue(tooltip.providers.get(2).selected);
    }

    @Test
    public void microsoftSelectionKeepsTheWholeAdvertisedList() {
        ServerCapabilities ping = ping(
            "'acceptedAuthServerUrls':['" + AUTH
                + "','https://example.org/authserver'],"
                + "'acceptedProviderDescriptors':[{'name':'Example','authServerUrl':'https://example.org/authserver/'}]");
        List<ClientProvider> known = Collections.singletonList(provider("Mojang", AUTH));
        ServerTooltip none = new ServerTooltip(ping, null, known);
        ServerTooltip selected = new ServerTooltip(ping, "Mojang", known);
        Assert.assertEquals(2, none.providers.size());
        Assert.assertEquals(2, selected.providers.size());
        Assert.assertFalse(none.providers.get(0).selected);
        Assert.assertTrue(selected.providers.get(0).selected);
        Assert.assertEquals("Example", selected.providers.get(1).name);
        Assert.assertFalse(selected.providers.get(1).selected);
        Assert.assertFalse(none.matches(ping, "Mojang"));
        Assert.assertFalse(selected.matches(ServerCapabilities.empty(), "Mojang"));
    }

    @Test
    public void sameHostDoesNotMergeOrHighlightDistinctProviders() {
        ServerCapabilities ping = ping(
            "'acceptedAuthServerUrls':['https://EXAMPLE.org/A','https://example.org/a',"
                + "'https://example.org:8443/b']");
        ServerTooltip tooltip = new ServerTooltip(
            ping,
            "Second",
            Arrays.asList(provider("First", "https://example.org/A/"), provider("Second", "https://example.org/a")));
        Assert.assertEquals(3, tooltip.providers.size());
        Assert.assertEquals("First", tooltip.providers.get(0).name);
        Assert.assertFalse(tooltip.providers.get(0).selected);
        Assert.assertTrue(tooltip.providers.get(1).selected);
        Assert.assertEquals("example.org:8443", tooltip.providers.get(2).name);
    }

    @Test
    public void localAuthIsListedOnceAndHasItsOwnSelection() {
        ServerCapabilities ping = ping(
            "'localAuthSupported':true,'localAuthApiRoot':'https://example.org/local/',"
                + "'localAuthPublicKeyFingerprint':'AaBb','acceptedAuthServerUrls':"
                + "['https://example.org/local/authserver','"
                + AUTH
                + "']");
        ClientProvider local = provider("Local", "https://example.org/local/authserver");
        local.setPublicKeyFingerprint("aabb");
        List<ClientProvider> known = Arrays.asList(local, provider("Mojang", AUTH));
        ServerTooltip other = new ServerTooltip(ping, "Mojang", known);
        Assert.assertEquals(2, other.providers.size());
        Assert.assertTrue(other.providers.get(0).local);
        Assert.assertFalse(other.providers.get(0).selected);
        Assert.assertTrue(other.providers.get(1).selected);
        Assert.assertTrue(new ServerTooltip(ping, "Local", known).providers.get(0).selected);
    }

    @Test
    public void neitherTheAccountNorSavedLocalMetadataAdvertisesProviders() {
        List<ClientProvider> known = Collections.singletonList(provider("Mojang", AUTH));
        for (ServerCapabilities ping : Arrays.asList(
            ServerCapabilities.empty(),
            ServerCapabilities.unadvertised(1),
            ServerCapabilities.persistedLocalAuth("https://example.org", "aa", null))) {
            Assert.assertTrue(new ServerTooltip(ping, "Mojang", known).providers.isEmpty());
        }
        ServerTooltip legacy = new ServerTooltip(ping("'acceptedProviderNames':['Example']"), null, known);
        Assert.assertEquals("Example", legacy.providers.get(0).name);
        Assert.assertNull(legacy.providers.get(0).endpoint);
    }
}
