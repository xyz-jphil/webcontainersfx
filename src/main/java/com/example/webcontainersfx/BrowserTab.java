package com.example.webcontainersfx;

import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * A browser tab containing a WebView with a unique session ID embedded in the User-Agent.
 */
public class BrowserTab extends Tab {
    private static final Logger log = LoggerFactory.getLogger(BrowserTab.class);

    private final String sessionId;
    private final WebView webView;
    private final WebEngine webEngine;
    private final TextField addressBar;
    private final Label statusLabel;

    // Base User-Agent (Mozilla/5.0 compatible)
    private static final String BASE_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    public BrowserTab(String title) {
        super(title);

        // Generate unique session ID
        this.sessionId = UUID.randomUUID().toString();

        // Create WebView
        this.webView = new WebView();
        this.webEngine = webView.getEngine();

        // Set unique User-Agent with embedded session ID
        String userAgent = BASE_USER_AGENT + " SessionID/" + sessionId;
        webEngine.setUserAgent(userAgent);

        log.info("Created tab '{}' with sessionId: {} and User-Agent: {}",
            title, sessionId, userAgent);

        // Create UI components
        addressBar = new TextField();
        addressBar.setPromptText("Enter URL...");

        Button goButton = new Button("Go");
        Button backButton = new Button("←");
        Button forwardButton = new Button("→");
        Button refreshButton = new Button("⟳");

        statusLabel = new Label("Ready");
        statusLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: gray;");

        // Layout
        HBox toolbar = new HBox(5);
        toolbar.setPadding(new Insets(5));
        toolbar.getChildren().addAll(backButton, forwardButton, refreshButton, addressBar, goButton);
        HBox.setHgrow(addressBar, Priority.ALWAYS);

        HBox statusBar = new HBox();
        statusBar.setPadding(new Insets(2, 5, 2, 5));
        statusBar.setStyle("-fx-background-color: #f0f0f0;");
        statusBar.getChildren().add(statusLabel);

        BorderPane layout = new BorderPane();
        layout.setTop(toolbar);
        layout.setCenter(webView);
        layout.setBottom(statusBar);

        setContent(layout);
        setClosable(true);

        // Event handlers
        goButton.setOnAction(e -> navigate(addressBar.getText()));
        addressBar.setOnAction(e -> navigate(addressBar.getText()));
        backButton.setOnAction(e -> webEngine.executeScript("history.back()"));
        forwardButton.setOnAction(e -> webEngine.executeScript("history.forward()"));
        refreshButton.setOnAction(e -> webEngine.reload());

        // Update address bar and status on navigation
        webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            String location = webEngine.getLocation();
            if (location != null && !location.isEmpty()) {
                addressBar.setText(location);
            }

            statusLabel.setText("State: " + newState + " [Session: " + sessionId.substring(0, 8) + "...]");

            if (newState == Worker.State.SUCCEEDED) {
                log.info("Tab '{}' successfully loaded: {}", getText(), location);
            } else if (newState == Worker.State.FAILED) {
                log.error("Tab '{}' failed to load: {}", getText(), location);
                statusLabel.setText("Failed to load page [Session: " + sessionId.substring(0, 8) + "...]");
            }
        });

        // Update tab title from page title
        webEngine.titleProperty().addListener((obs, oldTitle, newTitle) -> {
            if (newTitle != null && !newTitle.isEmpty()) {
                setText(newTitle.length() > 30 ? newTitle.substring(0, 30) + "..." : newTitle);
            }
        });
    }

    /**
     * Navigate to a URL
     */
    public void navigate(String url) {
        if (url == null || url.trim().isEmpty()) {
            return;
        }

        // Add protocol if missing
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }

        log.info("Tab '{}' navigating to: {}", getText(), url);
        webEngine.load(url);
    }

    /**
     * Get the content HTML (for testing/validation)
     */
    public String getContentHtml() {
        try {
            return (String) webEngine.executeScript("document.documentElement.outerHTML");
        } catch (Exception e) {
            log.error("Failed to get content HTML", e);
            return "";
        }
    }

    /**
     * Get the current location
     */
    public String getLocation() {
        return webEngine.getLocation();
    }

    public String getSessionId() {
        return sessionId;
    }

    public WebEngine getWebEngine() {
        return webEngine;
    }

    public String getUserAgent() {
        return webEngine.getUserAgent();
    }
}
