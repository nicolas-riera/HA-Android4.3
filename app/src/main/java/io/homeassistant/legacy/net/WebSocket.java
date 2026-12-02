package io.homeassistant.legacy.net;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;

/**
 * Small RFC 6455 WebSocket client.
 *
 * <p>Written from scratch to avoid a networking library on 512 MB devices. One reader thread per connection;
 * sending is synchronized and may be done from any thread except the main one.</p>
 */
public final class WebSocket {
    private static final String TAG = "WebSocket";
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int OP_CONT = 0, OP_TEXT = 1, OP_BINARY = 2, OP_CLOSE = 8, OP_PING = 9, OP_PONG = 10;

    public interface Listener {
        void onOpen(WebSocket ws);

        /** Called on the reader thread. */
        void onText(WebSocket ws, String text);

        /** Called once, on the reader thread, whatever the reason. */
        void onClosed(WebSocket ws, Throwable error);
    }

    private final Context context;
    private final URI uri;
    private final Listener listener;
    private final SecureRandom random = new SecureRandom();
    private final byte[] maskKey = new byte[4];
    private volatile Socket socket;
    private OutputStream out;
    private volatile boolean closed;

    public WebSocket(Context context, String url, Listener listener) {
        this.context = context.getApplicationContext();
        this.uri = URI.create(url);
        this.listener = listener;
    }

    public void connect() {
        Thread reader = new Thread(this::run, "ws-reader");
        reader.start();
    }

    private void run() {
        Throwable error = null;
        try {
            InputStream in = open();
            listener.onOpen(this);
            readLoop(in);
        } catch (Throwable t) {
            if (!closed) error = t;
        } finally {
            closed = true;
            closeSocket();
            listener.onClosed(this, error);
        }
    }

    private InputStream open() throws IOException {
        boolean secure = "wss".equals(uri.getScheme()) || "https".equals(uri.getScheme());
        String host = uri.getHost();
        int port = uri.getPort() != -1 ? uri.getPort() : (secure ? 443 : 80);
        Socket s = new Socket();
        s.setTcpNoDelay(true);
        s.setKeepAlive(true);
        socket = s;
        s.connect(new InetSocketAddress(host, port), 10000);
        if (secure) {
            SSLSocket ssl = (SSLSocket) Tls.factory(context).createSocket(s, host, port, true);
            ssl.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.getSession())) {
                throw new IOException("Certificate does not match " + host);
            }
            s = ssl;
            socket = s;
        }
        if (closed) throw new IOException("Closed");
        s.setSoTimeout(15000);
        OutputStream o = s.getOutputStream();
        InputStream in = new BufferedInputStream(s.getInputStream(), 16384);

        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = Base64.encodeToString(nonce, Base64.NO_WRAP);
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        String hostHeader = uri.getPort() != -1 ? host + ":" + port : host;
        String req = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "User-Agent: HomeAssistantLegacy/1.0\r\n\r\n";
        o.write(req.getBytes("ISO-8859-1"));
        o.flush();

        String status = readLine(in);
        if (status == null || !status.startsWith("HTTP/1.1 101")) {
            throw new IOException("Unexpected handshake response: " + status);
        }
        String accept = null;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Sec-WebSocket-Accept")) {
                accept = line.substring(colon + 1).trim();
            }
        }
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            String expected = Base64.encodeToString(sha1.digest((key + GUID).getBytes("ISO-8859-1")), Base64.NO_WRAP);
            if (!expected.equals(accept)) throw new IOException("Bad Sec-WebSocket-Accept");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e.toString());
        }
        // Home Assistant may stay silent for a long time: no read timeout once open (app-level pings detect drops).
        s.setSoTimeout(0);
        synchronized (this) {
            out = o;
        }
        return in;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                int len = sb.length();
                if (len > 0 && sb.charAt(len - 1) == '\r') sb.setLength(len - 1);
                return sb.toString();
            }
            sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("Header line too long");
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * Largest message decoded. Decoding means a byte buffer, a String twice its size and the JSON tree: a
     * bigger message (a whole day of logbook...) would exhaust the 48 MB heap of these devices and kill the
     * connection. It is skipped instead, and answered with an error result so its request does not hang.
     */
    private static final int MAX_MESSAGE = 3 * 1024 * 1024;
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*(\\d+)");

    private void readLoop(InputStream in) throws IOException {
        byte[] message = new byte[64 * 1024];
        int messageLength = 0;
        int messageOp = -1;
        boolean discarding = false;
        String discardedHead = null;
        byte[] header = new byte[8];
        while (!closed) {
            readFully(in, header, 0, 2);
            boolean fin = (header[0] & 0x80) != 0;
            int op = header[0] & 0x0F;
            boolean masked = (header[1] & 0x80) != 0;
            long len = header[1] & 0x7F;
            if (len == 126) {
                readFully(in, header, 0, 2);
                len = ((header[0] & 0xFF) << 8) | (header[1] & 0xFF);
            } else if (len == 127) {
                readFully(in, header, 0, 8);
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | (header[i] & 0xFF);
            }
            if (len > 64L * 1024 * 1024) throw new IOException("Frame too large");
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(in, mask, 0, 4);
            }
            int n = (int) len;
            if (op >= 8) {
                // Control frame (at most 125 bytes), may arrive in the middle of a fragmented message.
                byte[] payload = new byte[n];
                readFully(in, payload, 0, n);
                if (op == OP_PING) {
                    sendFrame(OP_PONG, payload, 0, n);
                } else if (op == OP_CLOSE) {
                    try {
                        sendFrame(OP_CLOSE, payload, 0, Math.min(n, 2));
                    } catch (IOException ignored) {
                    }
                    throw new EOFException("Closed by server");
                }
                continue;
            }
            if (op != OP_CONT) {
                messageOp = op;
                messageLength = 0;
                discarding = false;
            }
            if (!discarding && messageLength + n > MAX_MESSAGE) {
                // Keep the start of the message (where the id is), drop the rest.
                discarding = true;
                if (messageLength >= 64) {
                    discardedHead = new String(message, 0, Math.min(messageLength, 256), "UTF-8");
                } else {
                    byte[] head = new byte[Math.min(n, 256)];
                    readFully(in, head, 0, head.length);
                    if (mask != null) for (int i = 0; i < head.length; i++) head[i] ^= mask[i & 3];
                    discardedHead = new String(head, "UTF-8");
                    n -= head.length;
                }
                messageLength = 0;
                if (message.length > 256 * 1024) message = new byte[64 * 1024];
            }
            if (discarding) {
                skipFully(in, n);
                if (fin) {
                    Log.w(TAG, "message over " + MAX_MESSAGE + " bytes skipped");
                    java.util.regex.Matcher m = ID.matcher(discardedHead == null ? "" : discardedHead);
                    if (messageOp == OP_TEXT && m.find()) {
                        listener.onText(this, "{\"id\":" + m.group(1) + ",\"type\":\"result\",\"success\":false,"
                                + "\"error\":{\"code\":\"too_large\",\"message\":\"Response too large\"}}");
                    }
                    discarding = false;
                    discardedHead = null;
                }
                continue;
            }
            if (messageLength + n > message.length) {
                int size = message.length;
                while (size < messageLength + n) size *= 2;
                byte[] bigger = new byte[size];
                System.arraycopy(message, 0, bigger, 0, messageLength);
                message = bigger;
            }
            readFully(in, message, messageLength, n);
            if (mask != null) {
                for (int i = 0; i < n; i++) message[messageLength + i] ^= mask[i & 3];
            }
            messageLength += n;
            if (fin) {
                if (messageOp == OP_TEXT) {
                    listener.onText(this, new String(message, 0, messageLength, "UTF-8"));
                }
                // Do not keep a huge buffer (the initial state dump) alive for the whole session.
                if (message.length > 256 * 1024) message = new byte[64 * 1024];
                messageLength = 0;
            }
        }
    }

    private static void skipFully(InputStream in, int len) throws IOException {
        byte[] scratch = new byte[8192];
        while (len > 0) {
            int n = in.read(scratch, 0, Math.min(len, scratch.length));
            if (n < 0) throw new EOFException();
            len -= n;
        }
    }

    private static void readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            int n = in.read(b, off, len);
            if (n < 0) throw new EOFException();
            off += n;
            len -= n;
        }
    }

    public boolean sendText(String text) {
        try {
            byte[] data = text.getBytes("UTF-8");
            sendFrame(OP_TEXT, data, 0, data.length);
            return true;
        } catch (IOException e) {
            Log.w(TAG, "send failed: " + e);
            close();
            return false;
        }
    }

    public boolean sendBinary(byte[] data, int off, int len) {
        try {
            sendFrame(OP_BINARY, data, off, len);
            return true;
        } catch (IOException e) {
            close();
            return false;
        }
    }

    private synchronized void sendFrame(int op, byte[] data, int off, int len) throws IOException {
        if (out == null) throw new IOException("Not connected");
        int headerLen = len < 126 ? 2 : (len < 65536 ? 4 : 10);
        byte[] frame = new byte[headerLen + 4 + len];
        frame[0] = (byte) (0x80 | op);
        if (len < 126) {
            frame[1] = (byte) (0x80 | len);
        } else if (len < 65536) {
            frame[1] = (byte) (0x80 | 126);
            frame[2] = (byte) (len >> 8);
            frame[3] = (byte) len;
        } else {
            frame[1] = (byte) (0x80 | 127);
            for (int i = 0; i < 8; i++) frame[2 + i] = (byte) (i < 4 ? 0 : (len >> (8 * (7 - i))));
        }
        random.nextBytes(maskKey);
        System.arraycopy(maskKey, 0, frame, headerLen, 4);
        int p = headerLen + 4;
        for (int i = 0; i < len; i++) frame[p + i] = (byte) (data[off + i] ^ maskKey[i & 3]);
        out.write(frame);
        out.flush();
    }

    /** Closes the connection; {@link Listener#onClosed} follows on the reader thread. */
    public void close() {
        if (closed) return;
        closed = true;
        new Thread(() -> {
            try {
                sendFrame(OP_CLOSE, new byte[]{0x03, (byte) 0xE8}, 0, 2);
            } catch (IOException ignored) {
            }
            closeSocket();
        }, "ws-close").start();
    }

    private void closeSocket() {
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    public boolean isClosed() {
        return closed;
    }
}
