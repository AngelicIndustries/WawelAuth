package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

import io.netty.util.AttributeMap;
import io.netty.util.DefaultAttributeMap;

public class AssignedNameSupportTest {

    private final AttributeMap channel = new DefaultAttributeMap();

    @Test
    public void unchangedNamesRequireNoClientMod() {
        assertNull(AssignedNameSupport.refusal(channel, "Jack", "Jack"));
        assertNull(AssignedNameSupport.refusal(channel, "Jack_2", "Jack_2"));
    }

    @Test
    public void missingSupportExplainsTheAssignedNameAndHowToJoin() {
        AssignedNameSupport.record(channel, "REGISTER", Collections.singleton("WAWELAUTH"));
        String refusal = AssignedNameSupport.refusal(channel, "Jack", "Jack_2");
        assertTrue(refusal.contains("Jack_2"));
        assertTrue(refusal.contains("Install or update Wawel Auth"));
        assertNotNull(AssignedNameSupport.refusal(channel, "NewAccountName", "Jack"));
        assertNotNull(AssignedNameSupport.refusal(channel, "jack", "Jack"));
    }

    @Test
    public void capabilityBelongsOnlyToThisConnection() {
        AssignedNameSupport.record(channel, "REGISTER", Collections.singleton(AssignedNameSupport.CHANNEL));
        AssignedNameSupport.record(channel, "REGISTER", Collections.singleton("SomeMod"));
        assertNull(AssignedNameSupport.refusal(channel, "Jack", "Jack_2"));
        assertNotNull(AssignedNameSupport.refusal(new DefaultAttributeMap(), "Jack", "Jack_2"));
        AssignedNameSupport.record(channel, "UNREGISTER", Collections.singleton(AssignedNameSupport.CHANNEL));
        assertNotNull(AssignedNameSupport.refusal(channel, "Jack", "Jack_2"));
    }
}
