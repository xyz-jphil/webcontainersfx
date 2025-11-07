package com.example.webcontainersfx;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.*;
import org.littleshoot.proxy.*;
import org.littleshoot.proxy.impl.DefaultHttpProxyServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Session-aware HTTP/HTTPS proxy that routes cookies based on session ID embedded in User-Agent.
 * Supports MITM SSL interception for HTTPS traffic.
 */
public class SessionAwareProxy {
    private static final Logger log = LoggerFactory.getLogger(SessionAwareProxy.class);
    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("SessionID/([a-f0-9\\-]+)");

    private HttpProxyServer proxyServer;
    private final SessionCookieStore cookieStore;
    private final OkHttpMitmManager mitmManager;
    private int port;

    public SessionAwareProxy() {
        this.cookieStore = new SessionCookieStore();
        this.mitmManager = new OkHttpMitmManager();

        // Install the CA certificate in JVM trust store so JavaFX WebView trusts it
        CertificateTrustManager.installCertificate(mitmManager.getCaCertificate());

        log.info("MITM SSL interception enabled");
        log.info("CA Certificate location: test-logs/webcontainersfx-ca.pem");
    }

    public void start() {
        log.info("Starting SessionAwareProxy with MITM support...");

        proxyServer = DefaultHttpProxyServer.bootstrap()
            .withPort(0) // Use dynamic port
            .withAllowLocalOnly(true)
            .withManInTheMiddle(mitmManager) // Enable HTTPS MITM
            .withFiltersSource(new HttpFiltersSourceAdapter() {
                @Override
                public HttpFilters filterRequest(HttpRequest originalRequest, ChannelHandlerContext ctx) {
                    return new HttpFiltersAdapter(originalRequest) {
                        private String sessionId = "unknown";
                        private String domain = "unknown";

                        @Override
                        public HttpResponse clientToProxyRequest(HttpObject httpObject) {
                            if (httpObject instanceof HttpRequest) {
                                HttpRequest request = (HttpRequest) httpObject;

                                // Extract domain from request
                                String host = request.headers().get(HttpHeaderNames.HOST);
                                if (host != null) {
                                    domain = host.split(":")[0]; // Remove port if present
                                }

                                // Extract session ID from User-Agent
                                String userAgent = request.headers().get(HttpHeaderNames.USER_AGENT);
                                if (userAgent != null) {
                                    Matcher matcher = SESSION_ID_PATTERN.matcher(userAgent);
                                    if (matcher.find()) {
                                        sessionId = matcher.group(1);
                                    } else {
                                        log.warn("No SessionID found in User-Agent for request to: {}", host);
                                    }
                                } else {
                                    log.warn("No User-Agent header found in request to: {}", host);
                                }

                                log.debug("Request from session [{}] to domain: {} - {}",
                                    sessionId, domain, request.uri());

                                // Inject cookies for this session/domain
                                String cookieHeader = cookieStore.getCookieHeader(sessionId, domain);
                                if (cookieHeader != null) {
                                    request.headers().set(HttpHeaderNames.COOKIE, cookieHeader);
                                }
                            }
                            return null;
                        }

                        @Override
                        public HttpObject serverToProxyResponse(HttpObject httpObject) {
                            if (httpObject instanceof HttpResponse) {
                                HttpResponse response = (HttpResponse) httpObject;

                                // Extract and store Set-Cookie headers
                                for (String setCookieHeader : response.headers().getAll(HttpHeaderNames.SET_COOKIE)) {
                                    cookieStore.parseAndStoreSetCookie(sessionId, domain, setCookieHeader);
                                }

                                log.debug("Response for session [{}] from domain: {} - Status: {} {}",
                                    sessionId, domain, response.status().code(), response.status().reasonPhrase());
                            }
                            return httpObject;
                        }
                    };
                }
            })
            .start();

        InetSocketAddress address = proxyServer.getListenAddress();
        this.port = address.getPort();

        log.info("SessionAwareProxy started on port: {}", port);
        setJvmProxyProperties();
    }

    private void setJvmProxyProperties() {
        System.setProperty("http.proxyHost", "localhost");
        System.setProperty("http.proxyPort", String.valueOf(port));
        System.setProperty("https.proxyHost", "localhost");
        System.setProperty("https.proxyPort", String.valueOf(port));

        log.info("Set JVM proxy properties:");
        log.info("  -Dhttp.proxyHost=localhost -Dhttp.proxyPort={}", port);
        log.info("  -Dhttps.proxyHost=localhost -Dhttps.proxyPort={}", port);
    }

    public void stop() {
        if (proxyServer != null) {
            proxyServer.stop();
            log.info("SessionAwareProxy stopped");
        }
    }

    public int getPort() {
        return port;
    }

    public SessionCookieStore getCookieStore() {
        return cookieStore;
    }
}
