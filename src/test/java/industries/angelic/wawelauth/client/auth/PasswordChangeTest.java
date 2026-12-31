package industries.angelic.wawelauth.client.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PasswordChangeTest {

    @Test
    public void bothManagersUseTheSameLocalChecksWithoutChangingUserInput() {
        String prefix = "wawelauth.gui.credentials.error.";
        assertEquals(prefix + "current_required", PasswordChange.error(null, "", ""));
        assertEquals(prefix + "new_required", PasswordChange.error("old", "", ""));
        assertEquals(prefix + "mismatch", PasswordChange.error("old", "next ", "next"));
        assertEquals(prefix + "same_password", PasswordChange.error("old", "old", "old"));
        assertNull(PasswordChange.error("old", "next ", "next "));
    }
}
