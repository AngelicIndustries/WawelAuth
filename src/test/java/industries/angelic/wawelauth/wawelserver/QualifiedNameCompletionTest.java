package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QualifiedNameCompletionTest {

    @Test
    public void splitsAtTheLastAt() {
        assertEquals("jack", QualifiedNameCompletion.nameBeforeProvider("jack@"));
        assertEquals("jack", QualifiedNameCompletion.nameBeforeProvider("jack@dr"));
        assertNull(QualifiedNameCompletion.nameBeforeProvider("jack"));
        assertNull(QualifiedNameCompletion.nameBeforeProvider("@p"));
        assertNull(QualifiedNameCompletion.nameBeforeProvider(""));
    }

    @Test
    public void matchesPrefixesIgnoringCase() {
        assertTrue(QualifiedNameCompletion.startsWith("jack@Ely.by", "JACK@ely"));
        assertTrue(QualifiedNameCompletion.startsWith("jack", ""));
        assertFalse(QualifiedNameCompletion.startsWith("jack", "jack@"));
    }
}
