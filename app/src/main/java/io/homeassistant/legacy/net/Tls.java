package io.homeassistant.legacy.net;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import io.homeassistant.legacy.R;

/**
 * TLS support for Android 4.3.
 *
 * <ul>
 *   <li>TLS 1.1 and 1.2 are supported by the platform since API 16 but disabled by default: they are enabled here.</li>
 *   <li>Modern root certificates (Let's Encrypt ISRG, Google Trust Services, ...) are missing from the 4.3 store:
 *       they are bundled in res/raw and trusted in addition to the system store.</li>
 *   <li>SNI is always set, which servers behind Cloudflare or a reverse proxy require.</li>
 * </ul>
 */
public final class Tls {
    private static final String TAG = "Tls";
    private static final int[] BUNDLED_ROOTS = {
            R.raw.isrg_root_x1, R.raw.isrg_root_x2,
            R.raw.gts_root_r1, R.raw.gts_root_r2, R.raw.gts_root_r3, R.raw.gts_root_r4,
            R.raw.digicert_global_root_g2,
    };

    private static volatile SSLSocketFactory factory;

    private Tls() {
    }

    public static SSLSocketFactory factory(Context context) {
        SSLSocketFactory f = factory;
        if (f == null) {
            synchronized (Tls.class) {
                if (factory == null) factory = build(context.getApplicationContext());
                f = factory;
            }
        }
        return f;
    }

    private static SSLSocketFactory build(Context context) {
        try {
            X509TrustManager system = defaultTrustManager(null);
            KeyStore bundled = KeyStore.getInstance(KeyStore.getDefaultType());
            bundled.load(null, null);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            for (int id : BUNDLED_ROOTS) {
                InputStream in = context.getResources().openRawResource(id);
                try {
                    X509Certificate cert = (X509Certificate) cf.generateCertificate(in);
                    bundled.setCertificateEntry("root" + id, cert);
                } finally {
                    in.close();
                }
            }
            X509TrustManager extra = defaultTrustManager(bundled);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new CompositeTrustManager(system, extra)}, null);
            return new CompatSocketFactory(ctx.getSocketFactory());
        } catch (Exception e) {
            Log.e(TAG, "TLS setup failed, falling back to platform defaults", e);
            return new CompatSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory());
        }
    }

    private static X509TrustManager defaultTrustManager(KeyStore ks) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) return (X509TrustManager) tm;
        }
        throw new IllegalStateException("No X509TrustManager");
    }

    /** Sets the SNI host name on platform (OpenSSL) sockets, which have no public API for it on 4.3. */
    static void setHostname(SSLSocket socket, String host) {
        try {
            Method m = socket.getClass().getMethod("setHostname", String.class);
            m.invoke(socket, host);
        } catch (Exception ignored) {
            // Not an OpenSSL socket: nothing to do.
        }
    }

    /** Trusts a chain when either the system store or the bundled roots trust it. */
    private static final class CompositeTrustManager implements X509TrustManager {
        private final X509TrustManager primary;
        private final X509TrustManager secondary;

        CompositeTrustManager(X509TrustManager primary, X509TrustManager secondary) {
            this.primary = primary;
            this.secondary = secondary;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            primary.checkClientTrusted(chain, authType);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                primary.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                secondary.checkServerTrusted(chain, authType);
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> all = new ArrayList<>();
            for (X509Certificate c : primary.getAcceptedIssuers()) all.add(c);
            for (X509Certificate c : secondary.getAcceptedIssuers()) all.add(c);
            return all.toArray(new X509Certificate[0]);
        }
    }

    /** Enables every supported protocol (TLS 1.1/1.2 included) and SNI on created sockets. */
    private static final class CompatSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;

        CompatSocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        private Socket patch(Socket s, String host) {
            if (s instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) s;
                ssl.setEnabledProtocols(ssl.getSupportedProtocols());
                if (host != null) setHostname(ssl, host);
            }
            return s;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws java.io.IOException {
            return patch(delegate.createSocket(s, host, port, autoClose), host);
        }

        @Override
        public Socket createSocket(String host, int port) throws java.io.IOException {
            return patch(delegate.createSocket(host, port), host);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws java.io.IOException {
            return patch(delegate.createSocket(host, port, localHost, localPort), host);
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws java.io.IOException {
            return patch(delegate.createSocket(host, port), null);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws java.io.IOException {
            return patch(delegate.createSocket(address, port, localAddress, localPort), null);
        }
    }
}
