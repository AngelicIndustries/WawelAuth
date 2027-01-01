package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.GameplayProxy;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelcore.ping.WawelPingPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;

/** The vanilla status codec drops extension fields. Request one raw status when opening the picker. */
final class Discovery {
    private Discovery() {}

    record Result(ServerCapabilities providers, ChatPolicy chat) {}

    static Result query(String address, ProviderProxySettings route) throws IOException {
        ServerAddress host = ServerAddress.parseString(address);
        var endpoint = ServerNameResolver.DEFAULT.resolveAddress(host).orElseThrow(IOException::new);
        try (Socket socket = GameplayProxy.open(endpoint.asInetSocketAddress(), route, 4000)) {
            socket.setSoTimeout(4000);
            var request = new FriendlyByteBuf(Unpooled.buffer());
            try {
                request.writeVarInt(0);
                new ClientIntentionPacket(host.getHost(), 0, ConnectionProtocol.STATUS).write(request);
                var out = socket.getOutputStream();
                int size = request.readableBytes();
                if (size >= 128) out.write(size | 128);
                out.write(size >= 128 ? size >>> 7 : size);
                request.readBytes(out, size);
                out.write(new byte[]{1, 0});
                out.flush();
            } finally {
                request.release();
            }
            return read(socket.getInputStream());
        }
    }

    static Result read(InputStream in) throws IOException {
        int length = 0;
        for (int shift = 0; shift <= 14; shift += 7) {
            int b = in.read();
            if (b < 0) throw new IOException("Truncated status");
            length |= (b & 127) << shift;
            if (b < 128) break;
            if (shift == 14) throw new IOException("Invalid frame");
        }
        if (length < 2 || length > 98308) throw new IOException("Invalid status length");
        byte[] packet = in.readNBytes(length);
        if (packet.length != length) throw new IOException("Truncated status");
        var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(packet));
        try {
            if (buf.readVarInt() != 0) throw new IOException("Expected status");
            var root = JsonParser.parseString(buf.readUtf()).getAsJsonObject();
            if (buf.isReadable()) throw new IOException("Trailing data");
            return parse(root);
        } finally {
            buf.release();
        }
    }

    static Result parse(JsonObject root) {
        long now = System.currentTimeMillis();
        var chat = ChatPolicy.fromStatus(root);
        var envelope = root.get("angellib");
        if (envelope != null && envelope.isJsonObject()) {
            var payload = envelope.getAsJsonObject().get("wawelauth");
            if (payload != null && payload.isJsonObject()) {
                JsonObject data = payload.getAsJsonObject();
                var version = data.get("version");
                if (version != null && version.isJsonPrimitive() && version.getAsJsonPrimitive().isNumber()
                    && Integer.toString(WawelPingPayload.VERSION).equals(version.getAsString())) {
                    return new Result(ServerCapabilities.fromPayload(data, now), chat);
                }
            }
        }
        return new Result(ServerCapabilities.unadvertised(now), chat);
    }
}
