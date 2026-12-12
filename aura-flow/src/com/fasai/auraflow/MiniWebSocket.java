package com.fasai.auraflow;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Just enough of a WebSocket client (RFC 6455) for one wss:// connection: text frames out,
 * text frames in, ping/pong, close. Keeps the APK dependency-free (no OkHttp).
 */
class MiniWebSocket {
    interface Listener {
        void onText(String text);
        void onClosed(String reason);
    }

    private final SSLSocket socket;
    private final OutputStream out;
    private final DataInputStream in;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean closed;

    MiniWebSocket(String host, String pathAndQuery, Map<String, String> headers, Listener listener) throws IOException {
        socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket(host, 443);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(0);
        out = socket.getOutputStream();
        in = new DataInputStream(socket.getInputStream());

        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        StringBuilder req = new StringBuilder()
                .append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append("\r\n")
                .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                .append("Sec-WebSocket-Version: 13\r\n")
                .append("Sec-WebSocket-Key: ").append(Base64.getEncoder().encodeToString(nonce)).append("\r\n");
        for (Map.Entry<String, String> h : headers.entrySet()) req.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        String status = readLine();
        if (!status.contains(" 101 ")) {
            StringBuilder body = new StringBuilder(status);
            for (int i = 0; i < 30; i++) { String l = readLine(); if (l == null) break; body.append(" | ").append(l); }
            socket.close();
            throw new IOException("WebSocket upgrade failed: " + body);
        }
        while (!readLine().isEmpty()) { /* skip response headers */ }

        Thread reader = new Thread(() -> readLoop(listener), "websocket-read");
        reader.setDaemon(true);
        reader.start();
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString(StandardCharsets.UTF_8.name());
    }

    synchronized void sendText(String text) throws IOException {
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized void sendFrame(int opcode, byte[] payload) throws IOException {
        if (closed) throw new IOException("closed");
        ByteArrayOutputStream f = new ByteArrayOutputStream(payload.length + 14);
        f.write(0x80 | opcode);
        int len = payload.length;
        if (len < 126) {
            f.write(0x80 | len);
        } else if (len < 65536) {
            f.write(0x80 | 126); f.write(len >> 8); f.write(len);
        } else {
            f.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) f.write((int) ((long) len >> (8 * i)));
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        f.write(mask, 0, 4);
        for (int i = 0; i < len; i++) f.write(payload[i] ^ mask[i & 3]);
        out.write(f.toByteArray());
        out.flush();
    }

    private void readLoop(Listener listener) {
        String reason = "eof";
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        try {
            while (!closed) {
                int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte();
                int opcode = b0 & 0x0f;
                long len = b1 & 0x7f;
                if (len == 126) len = in.readUnsignedShort();
                else if (len == 127) len = in.readLong();
                byte[] payload = new byte[(int) len];
                in.readFully(payload); // server frames are never masked
                switch (opcode) {
                    case 0x0: case 0x1:
                        message.write(payload);
                        if ((b0 & 0x80) != 0) {
                            listener.onText(message.toString(StandardCharsets.UTF_8.name()));
                            message.reset();
                        }
                        break;
                    case 0x8:
                        reason = "server closed" + (payload.length > 2 ? ": " + new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8) : "");
                        closed = true;
                        break;
                    case 0x9: sendFrame(0xA, payload); break;
                    default: break; // pong, binary: ignore
                }
            }
        } catch (IOException e) {
            if (!closed) reason = e.getMessage();
        }
        close();
        listener.onClosed(reason);
    }

    void close() {
        if (closed && socket.isClosed()) return;
        try { if (!closed) sendFrame(0x8, new byte[0]); } catch (IOException ignored) {}
        closed = true;
        try { socket.close(); } catch (IOException ignored) {}
    }
}
