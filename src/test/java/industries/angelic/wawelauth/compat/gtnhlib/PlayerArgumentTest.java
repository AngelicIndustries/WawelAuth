package industries.angelic.wawelauth.compat.gtnhlib;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

public class PlayerArgumentTest {

    @Test
    public void readsUpToTheNextSpace() throws CommandSyntaxException {
        assertRead("jack", "jack", "");
        assertRead("jack rest", "jack", " rest");
        assertRead("jack@local rest", "jack@local", " rest");
        assertRead("jack@Ely.by", "jack@Ely.by", "");
        assertRead("", "", "");
    }

    @Test
    public void readsQuotedNames() throws CommandSyntaxException {
        assertRead("\"jack@My Provider\" rest", "jack@My Provider", " rest");
        try {
            new PlayerArgument().parse(new StringReader("\"jack"));
        } catch (CommandSyntaxException expected) {
            return;
        }
        fail("An unclosed quote is an error");
    }

    private static void assertRead(String input, String name, String remaining) throws CommandSyntaxException {
        StringReader reader = new StringReader(input);
        assertEquals(name, new PlayerArgument().parse(reader));
        assertEquals(remaining, reader.getRemaining());
    }
}
