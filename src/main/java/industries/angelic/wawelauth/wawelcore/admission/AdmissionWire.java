package industries.angelic.wawelauth.wawelcore.admission;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/** One request per TLS connection. The authenticated peer determines the destination. */
final class AdmissionWire {

    static final int VERSION = 0x574101; // WA v1
    static final int INSPECT = 1, CONFIRM = 2, CONFIRM_NAMES = 3;
    static final int NEW = 4, RETURNING = 5, ADMITTED = 6;

    private AdmissionWire() {}

    static void write(DataOutputStream out, int operation, UUID attempt, UUID player, String name) throws IOException {
        if (name.isEmpty() || name.length() > 16) throw new IOException("Invalid assigned name");
        out.writeInt(VERSION);
        out.writeByte(operation);
        out.writeLong(attempt.getMostSignificantBits());
        out.writeLong(attempt.getLeastSignificantBits());
        out.writeLong(player.getMostSignificantBits());
        out.writeLong(player.getLeastSignificantBits());
        out.writeByte(name.length());
        out.writeChars(name);
        out.flush();
    }

    static int handle(DataInputStream in, String backend, AdmissionServer.Authority authority) throws IOException {
        if (in.readInt() != VERSION) throw new IOException("Unknown admission protocol");
        int operation = in.readUnsignedByte();
        UUID attempt = new UUID(in.readLong(), in.readLong());
        UUID player = new UUID(in.readLong(), in.readLong());
        int length = in.readUnsignedByte();
        if (length == 0 || length > 16) throw new IOException("Invalid assigned name");
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) chars[i] = in.readChar();
        String name = new String(chars);
        if (operation == INSPECT) return authority.existingOwner(attempt, backend, player, name) ? RETURNING : NEW;
        if (operation != CONFIRM && operation != CONFIRM_NAMES) throw new IOException("Unknown admission operation");
        authority.commit(attempt, backend, player, name, operation == CONFIRM_NAMES);
        return ADMITTED;
    }
}
