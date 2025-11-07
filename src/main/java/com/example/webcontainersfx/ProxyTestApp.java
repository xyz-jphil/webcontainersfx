package com.example.webcontainersfx;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Main application to test multi-session isolation in JavaFX WebView.
 *
 * Theory: Different WebEngine instances can maintain separate sessions by using:
 * - Unique User-Agent per WebEngine (with embedded session ID)
 * - Local proxy that routes requests based on session ID extracted from User-Agent
 * - Per-session cookie stores maintained by the proxy
 */
public class ProxyTestApp extends Application {
    private static final Logger log = LoggerFactory.getLogger(ProxyTestApp.class);

    private SessionAwareProxy proxy;
    private TabPane tabPane;
    private TextArea consoleArea;
    private Label proxyStatusLabel;

    @Override
    public void init() throws Exception {
        // CRITICAL: Start proxy and set JVM proxy properties BEFORE JavaFX Platform starts
        log.info("=== Initializing ProxyTestApp ===");

        proxy = new SessionAwareProxy();
        proxy.start();

        super.init();
    }

    @Override
    public void start(Stage primaryStage) {
        log.info("=== Starting ProxyTestApp UI ===");

        // Main layout
        BorderPane root = new BorderPane();

        // Tab pane for browser tabs
        tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);

        // Console area for logs
        consoleArea = new TextArea();
        consoleArea.setEditable(false);
        consoleArea.setWrapText(false);
        consoleArea.setStyle("-fx-font-family: 'Courier New'; -fx-font-size: 11px;");
        consoleArea.setPrefHeight(150);

        // Console with label
        VBox consoleBox = new VBox(5);
        Label consoleLabel = new Label("Proxy Activity Log:");
        consoleLabel.setStyle("-fx-font-weight: bold;");
        consoleBox.getChildren().addAll(consoleLabel, consoleArea);
        VBox.setVgrow(consoleArea, Priority.ALWAYS);

        // Split pane
        SplitPane splitPane = new SplitPane();
        splitPane.setOrientation(Orientation.VERTICAL);
        splitPane.getItems().addAll(tabPane, consoleBox);
        splitPane.setDividerPositions(0.7);

        root.setCenter(splitPane);

        // Toolbar
        ToolBar toolbar = createToolbar();
        root.setTop(toolbar);

        // Status bar
        HBox statusBar = createStatusBar();
        root.setBottom(statusBar);

        // Scene
        Scene scene = new Scene(root, 1200, 800);
        primaryStage.setScene(scene);
        primaryStage.setTitle("WebContainersFX - Multi-Session Test");
        primaryStage.setOnCloseRequest(e -> cleanup());

        // Maximize window
        primaryStage.setMaximized(true);

        // Create initial tabs
        createNewTab("Tab 1");
        createNewTab("Tab 2");

        primaryStage.show();

        // Log to console
        logToConsole("=== ProxyTestApp Started ===");
        logToConsole("Proxy running on port: " + proxy.getPort());
        logToConsole("Created 2 tabs with unique session IDs");
        logToConsole("Ready to test multi-session isolation!");
        logToConsole("");
    }

    private ToolBar createToolbar() {
        ToolBar toolbar = new ToolBar();

        Button newTabBtn = new Button("+ New Tab");
        newTabBtn.setOnAction(e -> createNewTab("Tab " + (tabPane.getTabs().size() + 1)));

        Separator sep1 = new Separator();

        Button runTestBtn = new Button("▶ Run Test");
        runTestBtn.setStyle("-fx-font-weight: bold; -fx-background-color: #4CAF50; -fx-text-fill: white;");
        runTestBtn.setOnAction(e -> runAutomatedTest());

        Button clearConsoleBtn = new Button("Clear Console");
        clearConsoleBtn.setOnAction(e -> consoleArea.clear());

        Separator sep2 = new Separator();

        Button aboutBtn = new Button("About");
        aboutBtn.setOnAction(e -> showAboutDialog());

        toolbar.getItems().addAll(
            newTabBtn, sep1,
            runTestBtn, clearConsoleBtn, sep2,
            aboutBtn
        );

        return toolbar;
    }

    private HBox createStatusBar() {
        HBox statusBar = new HBox(10);
        statusBar.setPadding(new Insets(5));
        statusBar.setStyle("-fx-background-color: #e0e0e0;");

        proxyStatusLabel = new Label("Proxy: Running on port " + proxy.getPort() + " (LittleProxy)");
        proxyStatusLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: green;");

        statusBar.getChildren().addAll(proxyStatusLabel);

        return statusBar;
    }

    private void createNewTab(String title) {
        BrowserTab tab = new BrowserTab(title);
        tabPane.getTabs().add(tab);
        tabPane.getSelectionModel().select(tab);

        logToConsole("Created new tab: " + title + " [Session: " +
            tab.getSessionId().substring(0, 8) + "...]");
    }

    private void runAutomatedTest() {
        logToConsole("\n=== STARTING AUTOMATED TEST ===");
        logToConsole("Testing multi-session cookie isolation...");

        // Ensure we have at least 2 tabs
        while (tabPane.getTabs().size() < 2) {
            createNewTab("Tab " + (tabPane.getTabs().size() + 1));
        }

        BrowserTab tab1 = (BrowserTab) tabPane.getTabs().get(0);
        BrowserTab tab2 = (BrowserTab) tabPane.getTabs().get(1);

        logToConsole("Tab 1 Session ID: " + tab1.getSessionId());
        logToConsole("Tab 2 Session ID: " + tab2.getSessionId());
        logToConsole("");

        // Run test sequence
        CompletableFuture.runAsync(() -> {
            try {
                // ===== TEST 1: HTTP (should work with User-Agent) =====
                logToConsole("");
                logToConsole("========================================");
                logToConsole("TEST 1: HTTP (User-Agent should be visible to proxy)");
                logToConsole("========================================");

                // Step 1: Set cookie in tab 1 via HTTP
                logToConsole("[HTTP Test Step 1] Setting cookie 'httptest1=valueA' in Tab 1...");
                Platform.runLater(() -> tab1.navigate("http://httpbin.org/cookies/set?httptest1=valueA"));
                waitForPageLoad(tab1, 10000);
                Thread.sleep(2000);

                // Step 2: Set cookie in tab 2 via HTTP
                logToConsole("[HTTP Test Step 2] Setting cookie 'httptest2=valueB' in Tab 2...");
                Platform.runLater(() -> tab2.navigate("http://httpbin.org/cookies/set?httptest2=valueB"));
                waitForPageLoad(tab2, 10000);
                Thread.sleep(2000);

                // Step 3: Check cookies in tab 1
                logToConsole("[HTTP Test Step 3] Checking cookies in Tab 1...");
                Platform.runLater(() -> tab1.navigate("http://httpbin.org/cookies"));
                waitForPageLoad(tab1, 10000);
                Thread.sleep(2000);

                String tab1ContentHttp = getContentOnFxThread(tab1);
                boolean tab1HasOwnHttp = tab1ContentHttp.contains("httptest1") && tab1ContentHttp.contains("valueA");
                boolean tab1HasOtherHttp = tab1ContentHttp.contains("httptest2") || tab1ContentHttp.contains("valueB");

                logToConsole("Tab 1 HTTP cookies: " + (tab1HasOwnHttp ? "✓ Has httptest1=valueA" : "✗ Missing httptest1=valueA"));
                logToConsole("Tab 1 HTTP isolation: " + (tab1HasOtherHttp ? "✗ FAILED - sees Tab2 cookie!" : "✓ PASS - no Tab2 cookie"));

                // Step 4: Check cookies in tab 2
                logToConsole("[HTTP Test Step 4] Checking cookies in Tab 2...");
                Platform.runLater(() -> tab2.navigate("http://httpbin.org/cookies"));
                waitForPageLoad(tab2, 10000);
                Thread.sleep(2000);

                String tab2ContentHttp = getContentOnFxThread(tab2);
                boolean tab2HasOwnHttp = tab2ContentHttp.contains("httptest2") && tab2ContentHttp.contains("valueB");
                boolean tab2HasOtherHttp = tab2ContentHttp.contains("httptest1") || tab2ContentHttp.contains("valueA");

                logToConsole("Tab 2 HTTP cookies: " + (tab2HasOwnHttp ? "✓ Has httptest2=valueB" : "✗ Missing httptest2=valueB"));
                logToConsole("Tab 2 HTTP isolation: " + (tab2HasOtherHttp ? "✗ FAILED - sees Tab1 cookie!" : "✓ PASS - no Tab1 cookie"));

                boolean httpTestPassed = tab1HasOwnHttp && !tab1HasOtherHttp && tab2HasOwnHttp && !tab2HasOtherHttp;

                logToConsole("");
                logToConsole("=== HTTP TEST RESULT: " + (httpTestPassed ? "✓ PASSED" : "✗ FAILED") + " ===");
                if (httpTestPassed) {
                    logToConsole("SUCCESS! HTTP session isolation works!");
                } else {
                    logToConsole("FAILURE: HTTP session isolation failed.");
                }

                Thread.sleep(2000);

                // ===== TEST 2: HTTPS (with MITM now working) =====
                logToConsole("");
                logToConsole("========================================");
                logToConsole("TEST 2: HTTPS (with MITM SSL interception)");
                logToConsole("========================================");

                // Step 1: Set cookie in tab 1 via HTTPS
                logToConsole("[HTTPS Test Step 1] Setting cookie 'httpstest1=valueX' in Tab 1...");
                Platform.runLater(() -> tab1.navigate("https://httpbin.org/cookies/set?httpstest1=valueX"));
                waitForPageLoad(tab1, 10000);
                Thread.sleep(2000);

                // Step 2: Set cookie in tab 2 via HTTPS
                logToConsole("[HTTPS Test Step 2] Setting cookie 'httpstest2=valueY' in Tab 2...");
                Platform.runLater(() -> tab2.navigate("https://httpbin.org/cookies/set?httpstest2=valueY"));
                waitForPageLoad(tab2, 10000);
                Thread.sleep(2000);

                // Step 3: Check cookies in tab 1
                logToConsole("[HTTPS Test Step 3] Checking cookies in Tab 1...");
                Platform.runLater(() -> tab1.navigate("https://httpbin.org/cookies"));
                waitForPageLoad(tab1, 10000);
                Thread.sleep(2000);

                String tab1ContentHttps = getContentOnFxThread(tab1);
                boolean tab1HasOwnHttps = tab1ContentHttps.contains("httpstest1") && tab1ContentHttps.contains("valueX");
                boolean tab1HasOtherHttps = tab1ContentHttps.contains("httpstest2") || tab1ContentHttps.contains("valueY");

                logToConsole("Tab 1 HTTPS cookies: " + (tab1HasOwnHttps ? "✓ Has httpstest1=valueX" : "✗ Missing httpstest1=valueX"));
                logToConsole("Tab 1 HTTPS isolation: " + (tab1HasOtherHttps ? "✗ FAILED - sees Tab2 cookie!" : "✓ PASS - no Tab2 cookie"));

                // Step 4: Check cookies in tab 2
                logToConsole("[HTTPS Test Step 4] Checking cookies in Tab 2...");
                Platform.runLater(() -> tab2.navigate("https://httpbin.org/cookies"));
                waitForPageLoad(tab2, 10000);
                Thread.sleep(2000);

                String tab2ContentHttps = getContentOnFxThread(tab2);
                boolean tab2HasOwnHttps = tab2ContentHttps.contains("httpstest2") && tab2ContentHttps.contains("valueY");
                boolean tab2HasOtherHttps = tab2ContentHttps.contains("httpstest1") || tab2ContentHttps.contains("valueX");

                logToConsole("Tab 2 HTTPS cookies: " + (tab2HasOwnHttps ? "✓ Has httpstest2=valueY" : "✗ Missing httpstest2=valueY"));
                logToConsole("Tab 2 HTTPS isolation: " + (tab2HasOtherHttps ? "✗ FAILED - sees Tab1 cookie!" : "✓ PASS - no Tab1 cookie"));

                boolean httpsTestPassed = tab1HasOwnHttps && !tab1HasOtherHttps && tab2HasOwnHttps && !tab2HasOtherHttps;

                logToConsole("");
                logToConsole("=== HTTPS TEST RESULT: " + (httpsTestPassed ? "✓ PASSED" : "✗ FAILED") + " ===");
                if (httpsTestPassed) {
                    logToConsole("SUCCESS! HTTPS session isolation works!");
                } else {
                    logToConsole("EXPECTED FAILURE: HTTPS User-Agent not visible without MITM.");
                }

                // ===== FINAL SUMMARY =====
                logToConsole("");
                logToConsole("========================================");
                logToConsole("FINAL SUMMARY");
                logToConsole("========================================");
                logToConsole("HTTP Test:  " + (httpTestPassed ? "✓ PASSED" : "✗ FAILED"));
                logToConsole("HTTPS Test: " + (httpsTestPassed ? "✓ PASSED" : "✗ FAILED"));
                logToConsole("");

                if (httpTestPassed && httpsTestPassed) {
                    logToConsole("✓✓ FULL SUCCESS! Both HTTP and HTTPS working!");
                    logToConsole("  ✓ mitmJavaProxy MITM successfully intercepting SSL traffic");
                    logToConsole("  ✓ CA certificate properly trusted by JavaFX WebView");
                    logToConsole("  ✓ User-Agent + Proxy = Session Isolation validated");
                    logToConsole("");
                    logToConsole("Next step: Implement per-session cookie routing in proxy");
                } else if (httpsTestPassed && !httpTestPassed) {
                    logToConsole("⚠ HTTPS works but HTTP failed");
                    logToConsole("  Further investigation needed for HTTP");
                } else if (httpTestPassed && !httpsTestPassed) {
                    logToConsole("⚠ HTTP works but HTTPS failed");
                    logToConsole("  Check MITM certificate trust setup");
                } else {
                    logToConsole("✗✗ Both HTTP and HTTPS failed");
                    logToConsole("  Critical issues with proxy setup");
                }
                logToConsole("");

            } catch (Exception e) {
                logToConsole("ERROR during test: " + e.getMessage());
                log.error("Test failed with exception", e);
            }
        });
    }

    private void waitForPageLoad(BrowserTab tab, long timeoutMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            // Check state on FX thread
            CompletableFuture<Worker.State> stateFuture = new CompletableFuture<>();
            Platform.runLater(() -> {
                try {
                    stateFuture.complete(tab.getWebEngine().getLoadWorker().getState());
                } catch (Exception e) {
                    stateFuture.completeExceptionally(e);
                }
            });

            try {
                Worker.State state = stateFuture.get(1, TimeUnit.SECONDS);
                if (state == Worker.State.SUCCEEDED || state == Worker.State.FAILED) {
                    return;
                }
            } catch (Exception e) {
                // Continue waiting
            }

            Thread.sleep(100);
        }
    }

    private String getContentOnFxThread(BrowserTab tab) {
        CompletableFuture<String> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                future.complete(tab.getContentHtml());
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });

        try {
            return future.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.error("Failed to get content", e);
            return "";
        }
    }

    private void logToConsole(String message) {
        Platform.runLater(() -> {
            consoleArea.appendText(message + "\n");
            // Auto-scroll to bottom
            consoleArea.setScrollTop(Double.MAX_VALUE);
        });
    }

    private void showAboutDialog() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("About WebContainersFX");
        alert.setHeaderText("Multi-Session JavaFX WebView Test");
        alert.setContentText(
            "This application tests the theory that JavaFX WebView can maintain\n" +
            "separate sessions per tab using:\n\n" +
            "• Unique User-Agent per WebEngine (with embedded session ID)\n" +
            "• Local proxy server that extracts session ID from User-Agent\n" +
            "• Per-session cookie stores in the proxy\n\n" +
            "Test website: httpbin.org\n" +
            "Proxy port: " + proxy.getPort()
        );
        alert.showAndWait();
    }

    private void cleanup() {
        log.info("=== Shutting down ProxyTestApp ===");
        if (proxy != null) {
            proxy.stop();
        }
    }

    @Override
    public void stop() throws Exception {
        cleanup();
        super.stop();
    }

    public static void main(String[] args) {
        // Configure logging to show INFO level
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "info");

        launch(args);
    }
}
