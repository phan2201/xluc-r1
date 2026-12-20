package vn.r1.troly;

import java.io.ByteArrayInputStream;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Android 5.1 có kho chứng chỉ cũ (thiếu ISRG Root X1 của Let's Encrypt...) và chỉ có TLS 1.2 kiểu cũ.
 * - Tin cả chứng chỉ hệ thống lẫn các chứng chỉ gốc mới nhúng trong app.
 * - Dùng Conscrypt 2.5.2 (bộ TLS của Google, có TLS 1.3; R1BOX cũng dùng đúng bản này trên R1):
 *   YouTube nghi kết nối TLS cũ của Android 5.1 là robot và đòi xác minh.
 */
public final class Tls {
    public static X509TrustManager trustManager;
    public static SSLSocketFactory socketFactory;
    public static volatile String tlsInfo = "TLS của Android";

    /** Bật Conscrypt nếu có (gọi bằng reflection: trên máy tính khi kiểm thử thì không có thư viện gốc). */
    private static Provider conscrypt() {
        try {
            Provider p = (Provider) Class.forName("org.conscrypt.Conscrypt").getMethod("newProvider").invoke(null);
            Security.insertProviderAt(p, 1);
            return p;
        } catch (Throwable e) {
            L.i("Không bật được TLS mới (Conscrypt), dùng TLS của Android: " + e);
            return null;
        }
    }

    public static synchronized void install() {
        if (socketFactory != null) return;
        try {
            final X509TrustManager sys = tmFor(null);
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            int i = 0;
            for (String pem : CaCerts.PEM) {
                ks.setCertificateEntry("ca" + (i++), cf.generateCertificate(new ByteArrayInputStream(pem.getBytes("US-ASCII"))));
            }
            final X509TrustManager extra = tmFor(ks);
            trustManager = new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) throws CertificateException {
                    sys.checkClientTrusted(c, a);
                }
                @Override public void checkServerTrusted(X509Certificate[] c, String a) throws CertificateException {
                    try { sys.checkServerTrusted(c, a); }
                    catch (CertificateException e) { extra.checkServerTrusted(c, a); }
                }
                @Override public X509Certificate[] getAcceptedIssuers() {
                    X509Certificate[] a = sys.getAcceptedIssuers(), b = extra.getAcceptedIssuers();
                    X509Certificate[] r = new X509Certificate[a.length + b.length];
                    System.arraycopy(a, 0, r, 0, a.length);
                    System.arraycopy(b, 0, r, a.length, b.length);
                    return r;
                }
            };
            Provider p = conscrypt();
            SSLContext ctx = p != null ? SSLContext.getInstance("TLS", p) : SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{trustManager}, null);
            try {
                StringBuilder v = new StringBuilder(p != null ? "Conscrypt " : "Android ");
                for (String s : ctx.getDefaultSSLParameters().getProtocols()) v.append(s.replace("TLSv", "")).append(' ');
                tlsInfo = v.toString().trim();
            } catch (Throwable ignored) { }
            socketFactory = ctx.getSocketFactory();
            HttpsURLConnection.setDefaultSSLSocketFactory(socketFactory);
            L.i("Đã nạp " + CaCerts.PEM.length + " chứng chỉ gốc bổ sung · TLS: " + tlsInfo);
        } catch (Exception e) {
            L.e("Không nạp được chứng chỉ bổ sung", e);
        }
    }

    private static X509TrustManager tmFor(KeyStore ks) throws Exception {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(ks);
        for (TrustManager t : f.getTrustManagers()) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        throw new IllegalStateException("Không có X509TrustManager");
    }
}
