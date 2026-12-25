package industries.angelic.wawelauth.compat.gtnhlib;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/**
 * A player in GTNHLib's commands: everything up to the next space, or a quoted string. Brigadier's own stop at an @.
 */
public final class PlayerArgument implements ArgumentType<String> {

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        if (reader.canRead() && reader.peek() == '"') return reader.readQuotedString();
        int start = reader.getCursor();
        while (reader.canRead() && reader.peek() != ' ') reader.skip();
        return reader.getString()
            .substring(start, reader.getCursor());
    }
}
