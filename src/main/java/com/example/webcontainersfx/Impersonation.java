package com.example.webcontainersfx;

import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import java.io.*;
import java.nio.file.Files;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Certificate impersonation for MITM proxy using OkHttp TLS.
 * Based on: https://github.com/ganskef/MoCuishle/blob/master/mocuishle-okproxy/src/main/java/de/ganskef/okproxy/Impersonation.java
 *
 * Generates and manages CA certificate and dynamically creates server certificates for HTTPS interception.
 */
public class Impersonation {

    private static final Logger logger = LoggerFactory.getLogger(Impersonation.class);

    private static final long ROOT_VALIDITY_DAYS = 100 * 365; // ~100 years
    private static final long SERVER_VALIDITY_DAYS = 365; // 1 year

    private final HeldCertificate intermediate;

    private Impersonation(String name, String basedir, String alias, char[] password)
            throws GeneralSecurityException, IOException {
        File keystoreFile = new File(basedir + "/" + alias + ".p12").getCanonicalFile();

        if (keystoreFile.exists()) {
            // Load existing certificate
            KeyStore loaded = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(keystoreFile.toPath())) {
                loaded.load(input, password);
            }
            X509Certificate cert = (X509Certificate) loaded.getCertificate(alias);
            PrivateKey privateKey = (PrivateKey) loaded.getKey(alias, password);
            PublicKey publicKey = cert.getPublicKey();
            KeyPair keyPair = new KeyPair(publicKey, privateKey);
            this.intermediate = new HeldCertificate(keyPair, cert);
            logger.info("Loaded existing CA certificate from: {}", keystoreFile);
        } else {
            // Generate new certificate
            long ms = System.currentTimeMillis();

            // Create root CA
            HeldCertificate root =
                    new HeldCertificate.Builder()
                            .certificateAuthority(1)
                            .duration(ROOT_VALIDITY_DAYS, TimeUnit.DAYS)
                            .commonName(name)
                            .organizationalUnit(name + " Root CA")
                            .build();

            // Create intermediate CA (this is what we'll use to sign server certs)
            this.intermediate =
                    new HeldCertificate.Builder()
                            .certificateAuthority(0)
                            .duration(ROOT_VALIDITY_DAYS, TimeUnit.DAYS)
                            .commonName(name)
                            .organizationalUnit(name + " CA")
                            .signedBy(root)
                            .build();

            // Save to PKCS12 keystore
            KeyStore keystore = KeyStore.getInstance("PKCS12");
            keystore.load(null, null);
            Certificate[] chain = {intermediate.certificate()};
            keystore.setKeyEntry(alias, intermediate.keyPair().getPrivate(), password, chain);

            // Ensure directory exists
            File dir = new File(basedir);
            if (!dir.exists()) {
                dir.mkdirs();
            }

            try (OutputStream outputStream = Files.newOutputStream(keystoreFile.toPath())) {
                keystore.store(outputStream, password);
            }

            // Also save as PEM for easy import into browsers/systems
            try (Writer writer = new FileWriter(new File(basedir, alias + ".pem"))) {
                writer.write(intermediate.certificatePem());
            }

            logger.info("Generated new CA certificate in {}ms: {} -> {}.p12 and {}.pem",
                    System.currentTimeMillis() - ms, name, alias, alias);
        }
    }

    /**
     * Create an SSLContext for a specific server hostname.
     * This generates a server certificate on-the-fly signed by our CA.
     */
    public SSLContext createSSLContext(String securedAddress) {
        Objects.requireNonNull(securedAddress);
        long ms = System.currentTimeMillis();

        // Generate server certificate for this specific host
        HeldCertificate server =
                new HeldCertificate.Builder()
                        .commonName(securedAddress)
                        .addSubjectAlternativeName(securedAddress)
                        .duration(SERVER_VALIDITY_DAYS, TimeUnit.DAYS)
                        .signedBy(intermediate)
                        .serialNumber(initRandomSerial())
                        .build();

        // Build handshake certificates with server cert + intermediate CA
        HandshakeCertificates hc =
                new HandshakeCertificates.Builder()
                        .heldCertificate(server, intermediate.certificate())
                        .build();

        SSLContext sslContext = hc.sslContext();
        logger.debug("Generated server certificate for {} in {}ms (serial: {})",
                securedAddress, System.currentTimeMillis() - ms, server.certificate().getSerialNumber());
        return sslContext;
    }

    /**
     * Generate random serial number for server certificates.
     * Prevents browser certificate cache issues.
     */
    private long initRandomSerial() {
        Random rnd = new Random();
        rnd.setSeed(System.currentTimeMillis());
        // Using 48-bit random number
        long sl = ((long) rnd.nextInt()) << 32 | (rnd.nextInt() & 0xFFFFFFFFL);
        // Reserve 16 bits for increasing, serials must be positive
        sl = sl & 0x0000FFFFFFFFFFFFL;
        return sl;
    }

    /**
     * Get the intermediate CA certificate (to install in browser/system trust store).
     */
    public X509Certificate intermediateCertificate() {
        return intermediate.certificate();
    }

    /**
     * Get the intermediate CA certificate as PEM string.
     */
    public String intermediateCertificatePem() {
        return intermediate.certificatePem();
    }

    /**
     * Builder for creating Impersonation instances.
     */
    public static class Builder {
        private String alias = "webcontainersfx-ca";
        private String basedir = "test-logs"; // Store in test-logs directory
        private String name = "WebContainersFX MITM CA";
        private char[] password = "".toCharArray();

        /**
         * Formal name to use in the certificates.
         */
        public Builder name(String name) {
            Objects.requireNonNull(name, "Given name must not be null.");
            if (name.trim().length() == 0) {
                throw new IllegalArgumentException("Given name must not be empty: '" + name + "'");
            }
            this.name = name;
            return this;
        }

        /**
         * Technical name used in certificate alias and files.
         */
        public Builder alias(String alias) {
            Objects.requireNonNull(alias, "Given alias must not be null.");
            if (!alias.matches("\\w[\\w-]*")) {
                throw new IllegalArgumentException("Given alias must be an identifier: '" + alias + "'");
            }
            this.alias = alias;
            return this;
        }

        /**
         * Directory to store certificate files.
         */
        public Builder basedir(String basedir) {
            Objects.requireNonNull(basedir, "Given basedir must not be null.");
            this.basedir = basedir;
            return this;
        }

        /**
         * Password for the keystore.
         */
        public Builder password(char[] password) {
            Objects.requireNonNull(password, "Given password must not be null.");
            this.password = password;
            return this;
        }

        public Impersonation build() {
            try {
                return new Impersonation(name, basedir, alias, password);
            } catch (GeneralSecurityException | IOException e) {
                throw new IllegalStateException("Failed to create Impersonation", e);
            }
        }
    }
}
