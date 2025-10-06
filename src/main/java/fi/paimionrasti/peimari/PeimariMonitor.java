/*
 * Copyright 2025 Peimari Monitor Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package fi.paimionrasti.peimari;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class PeimariMonitor {

    private static final String DEFAULT_MONITOR_DIRECTORY = "c:\\Peimari";
    private static final long DEFAULT_CHECK_INTERVAL_SECONDS = 60;
    private static final int MAX_READ_RETRIES = 3;
    private static final long RETRY_DELAY_MS = 100;
    private static final String CONFIG_FILE = "peimari-monitor.properties";

    private static final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static String lastSentContentHash = null;
    private static String apiKey = null;
    private static String apiEndpoint = null;
    private static String monitorDirectory = DEFAULT_MONITOR_DIRECTORY;
    private static long checkIntervalSeconds = DEFAULT_CHECK_INTERVAL_SECONDS;

    public static void main(String[] args) {
        System.out.println("Peimari Monitor started");

        // Load configuration
        loadConfiguration(args);

        System.out.println("Monitoring directory: " + monitorDirectory);
        System.out.println("API endpoint: " + apiEndpoint);
        System.out.println("Check interval: " + checkIntervalSeconds + " seconds");
        System.out.println();

        // Run initial check immediately
        checkAndSendFile();

        // Schedule periodic checks
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
        scheduler.scheduleAtFixedRate(
            PeimariMonitor::checkAndSendFile,
            checkIntervalSeconds,
            checkIntervalSeconds,
            TimeUnit.SECONDS
        );

        // Add shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\n[" + currentTime() + "] Shutting down...");
            scheduler.shutdown();
        }));
    }

    private static void checkAndSendFile() {
        try {
            Path directory = Paths.get(monitorDirectory);

            if (!Files.exists(directory) || !Files.isDirectory(directory)) {
                System.out.println("[" + currentTime() + "] Directory not found: " + monitorDirectory);
                return;
            }

            // Find all JSON files recursively
            Optional<Path> lastModifiedFile;
            try (Stream<Path> files = Files.walk(directory)) {
                lastModifiedFile = files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().toLowerCase().endsWith(".json"))
                    .max(Comparator.comparing(PeimariMonitor::getLastModifiedTime));
            }

            if (lastModifiedFile.isEmpty()) {
                System.out.println("[" + currentTime() + "] No JSON files found");
                return;
            }

            Path file = lastModifiedFile.get();
            System.out.println("[" + currentTime() + "] Processing file: " + file.getFileName() +
                             " (modified: " + getLastModifiedTime(file) + ")");

            // Read file with retry logic
            String jsonContent = readFileWithRetry(file);

            // Calculate hash of content
            String contentHash = calculateHash(jsonContent);

            // Skip if this content was already sent
            if (contentHash.equals(lastSentContentHash)) {
                System.out.println("[" + currentTime() + "] Content unchanged, skipping send");
                return;
            }

            // Send to API
            boolean success = sendToApi(jsonContent);

            if (success) {
                lastSentContentHash = contentHash;
                System.out.println("[" + currentTime() + "] Successfully sent file to API");
            } else {
                System.out.println("[" + currentTime() + "] Failed to send file to API");
            }

        } catch (Exception e) {
            System.out.println("[" + currentTime() + "] Error: " + e.getMessage());
        }
    }

    private static String readFileWithRetry(Path file) throws IOException, InterruptedException {
        IOException lastException = null;

        for (int i = 0; i < MAX_READ_RETRIES; i++) {
            try {
                return Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                lastException = e;
                if (i < MAX_READ_RETRIES - 1) {
                    Thread.sleep(RETRY_DELAY_MS);
                }
            }
        }

        throw new IOException("Failed to read file after " + MAX_READ_RETRIES + " attempts", lastException);
    }

    private static boolean sendToApi(String jsonContent) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiEndpoint))
                .header("Content-Type", "application/json")
                .header("X-API-Key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(jsonContent, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body();
            System.out.println("[" + currentTime() + "] API response: " + response.statusCode() + " - " + body);
            return response.statusCode() >= 200 && response.statusCode() < 300;

        } catch (Exception e) {
            System.out.println("[" + currentTime() + "] API error: " + e.getMessage());
            return false;
        }
    }

    private static String calculateHash(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).toUpperCase();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }

    private static String getLastModifiedTime(Path file) {
        try {
            return Files.getLastModifiedTime(file).toString();
        } catch (IOException e) {
            return "unknown";
        }
    }

    private static String currentTime() {
        return LocalDateTime.now().format(timeFormatter);
    }

    private static void loadConfiguration(String[] args) {
        // Try to load from properties file
        Path configFile = Paths.get(CONFIG_FILE);
        if (Files.exists(configFile)) {
            try {
                var props = new java.util.Properties();
                try (var reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }

                // Load monitor directory
                String directory = props.getProperty("monitor.directory");
                if (directory != null && !directory.trim().isEmpty()) {
                    monitorDirectory = directory.trim();
                }

                // Load check interval
                String interval = props.getProperty("monitor.interval.seconds");
                if (interval != null && !interval.trim().isEmpty()) {
                    try {
                        checkIntervalSeconds = Long.parseLong(interval.trim());
                    } catch (NumberFormatException e) {
                        System.err.println("Warning: Invalid monitor.interval.seconds value, using default: " + DEFAULT_CHECK_INTERVAL_SECONDS);
                    }
                }

                // Load API endpoint
                String endpoint = props.getProperty("api.endpoint");
                if (endpoint != null && !endpoint.trim().isEmpty()) {
                    apiEndpoint = endpoint.trim();
                }

                // Load API key
                String key = props.getProperty("api.key");
                if (key != null && !key.trim().isEmpty()) {
                    apiKey = key.trim();
                }

                System.out.println("Configuration loaded from " + CONFIG_FILE);
            } catch (IOException e) {
                System.err.println("Warning: Failed to read " + CONFIG_FILE + ": " + e.getMessage());
            }
        }

        // Command line argument overrides properties file for API key
        if (args.length > 0 && !args[0].trim().isEmpty()) {
            apiKey = args[0].trim();
            System.out.println("API key overridden from command line argument");
        }

        // Validate that API key is set
        if (apiKey == null || apiKey.isEmpty()) {
            System.err.println("ERROR: API key not configured!");
            System.err.println("Please provide API key either:");
            System.err.println("  1. As command line argument: java -jar peimari-monitor.jar YOUR_API_KEY");
            System.err.println("  2. In " + CONFIG_FILE + " file (api.key=YOUR_API_KEY)");
            System.exit(1);
        }
    }
}
