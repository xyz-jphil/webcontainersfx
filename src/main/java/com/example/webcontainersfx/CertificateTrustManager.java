package com.example.webcontainersfx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.*;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

/**
 * Utility to programmatically trust the MITM proxy CA certificate.
 * This allows JavaFX WebView to accept SSL connections through the MITM proxy.
 */
public class CertificateTrustManager {
    private static final Logger log = LoggerFactory.getLogger(CertificateTrustManager.class);

    /**
     * Install a CA certificate into the JVM's default SSL context.
     * This must be called BEFORE any SSL connections are made.
     *
     * @param caCert The CA certificate to trust
     */
    public static void installCertificate(X509Certificate caCert) {
        try {
            log.info("Installing CA certificate into JVM trust store...");
            log.info("CA certificate: {}", caCert.getSubjectDN());

            // Create a KeyStore containing our trusted CA certificate
            KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
            keyStore.load(null, null); // Initialize empty keystore
            keyStore.setCertificateEntry("mitmProxy-CA", caCert);

            // Create a TrustManager that trusts the CA in our KeyStore
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(keyStore);

            // Get the default TrustManagers
            TrustManagerFactory defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            defaultTmf.init((KeyStore) null); // Use system defaults

            // Combine our custom TrustManager with the default ones
            TrustManager[] defaultTrustManagers = defaultTmf.getTrustManagers();
            TrustManager[] customTrustManagers = tmf.getTrustManagers();

            // Create a composite TrustManager
            TrustManager[] compositeTrustManagers = new TrustManager[]{
                new CompositeX509TrustManager(defaultTrustManagers, customTrustManagers)
            };

            // Install the all-trusting trust manager
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, compositeTrustManagers, new java.security.SecureRandom());

            // Set as default
            SSLContext.setDefault(sslContext);
            HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.getSocketFactory());

            log.info("✓ MITM CA certificate installed successfully");
            log.info("  JavaFX WebView should now trust HTTPS connections through the proxy");

        } catch (Exception e) {
            log.error("Failed to install MITM CA certificate", e);
            throw new RuntimeException("Failed to install MITM CA certificate", e);
        }
    }

    /**
     * Composite TrustManager that combines default system trust with our custom CA.
     * This ensures we don't break normal HTTPS connections while trusting MITM certs.
     */
    private static class CompositeX509TrustManager implements X509TrustManager {
        private final X509TrustManager[] trustManagers;

        public CompositeX509TrustManager(TrustManager[]... trustManagerArrays) {
            // Count total trust managers
            int count = 0;
            for (TrustManager[] array : trustManagerArrays) {
                for (TrustManager tm : array) {
                    if (tm instanceof X509TrustManager) {
                        count++;
                    }
                }
            }

            // Collect all X509TrustManagers
            trustManagers = new X509TrustManager[count];
            int index = 0;
            for (TrustManager[] array : trustManagerArrays) {
                for (TrustManager tm : array) {
                    if (tm instanceof X509TrustManager) {
                        trustManagers[index++] = (X509TrustManager) tm;
                    }
                }
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
            throws java.security.cert.CertificateException {
            // Try each trust manager until one succeeds
            java.security.cert.CertificateException lastException = null;
            for (X509TrustManager tm : trustManagers) {
                try {
                    tm.checkClientTrusted(chain, authType);
                    return; // Success
                } catch (java.security.cert.CertificateException e) {
                    lastException = e;
                }
            }
            // All failed, throw the last exception
            if (lastException != null) {
                throw lastException;
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
            throws java.security.cert.CertificateException {
            // Try each trust manager until one succeeds
            java.security.cert.CertificateException lastException = null;
            for (X509TrustManager tm : trustManagers) {
                try {
                    tm.checkServerTrusted(chain, authType);
                    return; // Success
                } catch (java.security.cert.CertificateException e) {
                    lastException = e;
                }
            }
            // All failed, throw the last exception
            if (lastException != null) {
                throw lastException;
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            // Combine accepted issuers from all trust managers
            int totalLength = 0;
            for (X509TrustManager tm : trustManagers) {
                totalLength += tm.getAcceptedIssuers().length;
            }

            X509Certificate[] allIssuers = new X509Certificate[totalLength];
            int index = 0;
            for (X509TrustManager tm : trustManagers) {
                X509Certificate[] issuers = tm.getAcceptedIssuers();
                System.arraycopy(issuers, 0, allIssuers, index, issuers.length);
                index += issuers.length;
            }

            return allIssuers;
        }
    }
}
