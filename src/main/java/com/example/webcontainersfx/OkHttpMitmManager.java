package com.example.webcontainersfx;

import io.netty.handler.codec.http.HttpRequest;
import org.littleshoot.proxy.MitmManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSession;
import java.security.cert.X509Certificate;

/**
 * Custom MitmManager that uses OkHttp TLS (via Impersonation class) for certificate generation.
 * This bridges the clean OkHttp TLS approach with LittleProxy's MitmManager interface.
 */
public class OkHttpMitmManager implements MitmManager {
    private static final Logger log = LoggerFactory.getLogger(OkHttpMitmManager.class);

    private final Impersonation impersonation;
    private final SSLContext clientSslContext; // For connecting TO servers

    public OkHttpMitmManager() {
        this.impersonation = new Impersonation.Builder()
                .name("WebContainersFX MITM CA")
                .alias("webcontainersfx-ca")
                .basedir("test-logs")
                .build();

        // Create a trust-all SSL context for connecting to upstream servers
        // (We're a MITM proxy, so we need to accept any server certificate)
        try {
            this.clientSslContext = SSLContextBuilder.createTrustAllContext();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create SSL context", e);
        }

        log.info("OkHttpMitmManager initialized with CA certificate");
        log.info("To trust this proxy, import: test-logs/webcontainersfx-ca.pem");
    }

    /**
     * Get the CA certificate for installation in browsers/system trust store.
     */
    public X509Certificate getCaCertificate() {
        return impersonation.intermediateCertificate();
    }

    /**
     * Get the CA certificate as PEM string.
     */
    public String getCaCertificatePem() {
        return impersonation.intermediateCertificatePem();
    }

    @Override
    public SSLEngine serverSslEngine(String peerHost, int peerPort) {
        // This creates the SSL engine for connecting TO the upstream server
        SSLEngine engine = clientSslContext.createSSLEngine(peerHost, peerPort);
        engine.setUseClientMode(true);
        return engine;
    }

    @Override
    public SSLEngine serverSslEngine() {
        // This creates the SSL engine for connecting TO the upstream server (no SNI)
        SSLEngine engine = clientSslContext.createSSLEngine();
        engine.setUseClientMode(true);
        return engine;
    }

    @Override
    public SSLEngine clientSslEngineFor(HttpRequest httpRequest, SSLSession serverSslSession) {
        // This creates the SSL engine for the connection FROM the client (browser)
        // We need to impersonate the server by creating a certificate for the requested hostname

        try {
            // Extract hostname from the CONNECT request
            String uri = httpRequest.uri();
            String hostname = uri.split(":")[0]; // Remove port if present

            log.debug("Creating impersonated certificate for: {}", hostname);

            // Generate SSL context with certificate for this specific hostname
            SSLContext serverContext = impersonation.createSSLContext(hostname);

            // Create SSL engine in server mode (we're acting as the server to the client)
            SSLEngine engine = serverContext.createSSLEngine();
            engine.setUseClientMode(false);

            return engine;
        } catch (Exception e) {
            log.error("Failed to create client SSL engine", e);
            throw new RuntimeException("Failed to create SSL engine for client", e);
        }
    }

    /**
     * Helper class to create SSL contexts.
     */
    private static class SSLContextBuilder {
        static SSLContext createTrustAllContext() throws Exception {
            // Create a trust manager that accepts all certificates
            javax.net.ssl.TrustManager[] trustAllCerts = new javax.net.ssl.TrustManager[]{
                    new javax.net.ssl.X509TrustManager() {
                        public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                            return new java.security.cert.X509Certificate[0];
                        }

                        public void checkClientTrusted(
                                java.security.cert.X509Certificate[] certs, String authType) {
                        }

                        public void checkServerTrusted(
                                java.security.cert.X509Certificate[] certs, String authType) {
                        }
                    }
            };

            // Install the all-trusting trust manager
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAllCerts, new java.security.SecureRandom());
            return sslContext;
        }
    }
}
