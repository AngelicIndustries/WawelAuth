package industries.angelic.wawelauth.forge1201.client;

import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import org.junit.Test;

import static industries.angelic.wawelauth.forge1201.client.ChatPolicy.Notice.*;
import static org.junit.Assert.*;

public class ChatPolicyTest {
    @Test
    public void onlyWarnForAccountsKnownToLackAKey() {
        var root = new JsonObject();
        assertEquals(NONE, Discovery.parse(root).chat().notice(true));
        root.addProperty("enforcesSecureChat", true);
        root.addProperty("preventsChatReports", false);
        var chat = Discovery.parse(root).chat();
        assertEquals(MISSING_KEY, chat.notice(true));
        assertEquals(NONE, chat.notice(false));
    }

    @Test
    public void serverAnnouncementIsIndependentOfProviderDiscovery() {
        var root = new JsonObject();
        root.addProperty("preventsChatReports", true);
        root.addProperty("enforcesSecureChat", true);
        var plain = Discovery.parse(root);
        assertFalse(plain.providers().isWawelAuthAdvertised());
        assertEquals(BOTH, plain.chat().notice(true));
        assertEquals(REPORTS_OFF, plain.chat().notice(false));

        var envelope = new JsonObject();
        envelope.add("wawelauth", WawelPingPayload.buildExternalPayload(List.of()));
        root.add("angellib", envelope);
        var marked = Discovery.parse(root);
        assertTrue(marked.providers().isWawelAuthAdvertised());
        assertEquals(plain.chat(), marked.chat());

        root.addProperty("enforcesSecureChat", false);
        assertEquals(REPORTS_OFF, Discovery.parse(root).chat().notice(true));
    }

    @Test
    public void malformedOrNestedAdvertisementsCannotChangeTheNotice() {
        var root = JsonParser.parseString("""
            {"description":{"preventsChatReports":true},"enforcesSecureChat":true}
            """).getAsJsonObject();
        for (var value : List.of("null", "1", "\"true\"", "[true]", "{}")) {
            root.add("preventsChatReports", JsonParser.parseString(value));
            assertEquals(MISSING_KEY, Discovery.parse(root).chat().notice(true));
        }
        root.addProperty("enforcesSecureChat", "true");
        assertEquals(NONE, Discovery.parse(root).chat().notice(true));
    }
}
