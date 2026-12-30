package industries.angelic.wawelauth.wawelcore.admission;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

public class AdmissionWireTest implements AdmissionServer.Authority {

    private final UUID attempt = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private int calls;
    private boolean capability;

    @Override
    public boolean existingOwner(UUID transfer, String backend, UUID id, String name) {
        calls++;
        Assert.assertEquals(attempt, transfer);
        Assert.assertEquals(player, id);
        Assert.assertEquals("Jack_2", name);
        return backend.equals("survival");
    }

    @Override
    public void commit(UUID transfer, String backend, UUID id, String name, boolean supported) throws IOException {
        if (!existingOwner(transfer, backend, id, name)) throw new IOException("Refused");
        capability = supported;
    }

    private byte[] request(int operation) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        AdmissionWire.write(new DataOutputStream(bytes), operation, attempt, player, "Jack_2");
        return bytes.toByteArray();
    }

    private int apply(byte[] message, String destination) throws IOException {
        return AdmissionWire.handle(new DataInputStream(new ByteArrayInputStream(message)), destination, this);
    }

    @Test
    public void destinationComesFromThePeerAndCapabilityOnlyFromConfirmation() throws Exception {
        byte[] inspection = request(AdmissionWire.INSPECT);
        Assert.assertEquals(AdmissionWire.NEW, apply(inspection, "lobby"));
        Assert.assertEquals(AdmissionWire.RETURNING, apply(inspection, "survival"));
        Assert.assertEquals(AdmissionWire.ADMITTED, apply(request(AdmissionWire.CONFIRM_NAMES), "survival"));
        Assert.assertTrue(capability);
        Assert.assertEquals(AdmissionWire.ADMITTED, apply(request(AdmissionWire.CONFIRM), "survival"));
        Assert.assertFalse(capability);
        Assert.assertThrows(IOException.class, () -> apply(request(AdmissionWire.CONFIRM), "lobby"));
        Assert.assertEquals(5, calls);
    }

    @Test
    public void incompleteOrUnknownRequestsCannotCallTheAuthority() throws Exception {
        byte[] message = request(AdmissionWire.CONFIRM);
        for (int length = 0; length < message.length; length++) {
            byte[] shortMessage = Arrays.copyOf(message, length);
            Assert.assertThrows(IOException.class, () -> apply(shortMessage, "survival"));
        }
        message[0]++;
        Assert.assertThrows(IOException.class, () -> apply(message, "survival"));
        Assert.assertThrows(IOException.class, () -> apply(request(255), "survival"));
        Assert.assertEquals(0, calls);
    }
}
