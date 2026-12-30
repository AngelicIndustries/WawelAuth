package industries.angelic.wawelauth.wawelcore.admission;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.util.UUID;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;

/** Blocking backend calls. Run on admission workers, never on a game tick or Netty thread. */
public final class AdmissionClient {

    public static final String PROPERTY = "wawelauth:transfer";
    private final AdmissionTls tls;
    private final AdmissionLink link;

    public AdmissionClient(Path directory, AdmissionLink link) throws IOException, GeneralSecurityException {
        this.link = link;
        tls = new AdmissionTls(directory, false);
    }

    public boolean existingOwner(UUID attempt, UUID player, String name) throws IOException {
        int answer = exchange(attempt, player, name, AdmissionWire.INSPECT);
        if (answer != AdmissionWire.NEW && answer != AdmissionWire.RETURNING)
            throw new IOException("Missing inspection reply");
        return answer == AdmissionWire.RETURNING;
    }

    public boolean confirm(UUID attempt, UUID player, String name, boolean assignedNames) throws IOException {
        int operation = assignedNames ? AdmissionWire.CONFIRM_NAMES : AdmissionWire.CONFIRM;
        return exchange(attempt, player, name, operation) == AdmissionWire.ADMITTED;
    }

    private int exchange(UUID attempt, UUID player, String name, int operation) throws IOException {
        try (Socket socket = new Socket()) {
            socket.bind(new InetSocketAddress(link.listener, 0));
            socket.connect(new InetSocketAddress(link.proxy, tls.port), 1000);
            socket.setSoTimeout(2000);
            try (SSLSocket ssl = (SSLSocket) tls.context.getSocketFactory()
                .createSocket(socket, link.proxy.getHostAddress(), tls.port, true)) {
                SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                params.setProtocols(AdmissionTls.protocols(ssl.getEnabledProtocols()));
                ssl.setSSLParameters(params);
                ssl.startHandshake();
                tls.checkValidity(
                    (X509Certificate) ssl.getSession()
                        .getPeerCertificates()[0]);
                AdmissionWire.write(
                    new DataOutputStream(new BufferedOutputStream(ssl.getOutputStream())),
                    operation,
                    attempt,
                    player,
                    name);
                return ssl.getInputStream()
                    .read();
            }
        } catch (GeneralSecurityException invalid) {
            throw new IOException("Invalid proxy certificate", invalid);
        }
    }
}
