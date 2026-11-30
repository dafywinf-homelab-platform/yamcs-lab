package com.example.myproject;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Smoke test of the release image: builds the yamcs-server image from the bundle that {@code package} just made,
 * and the simulator image from ../simulator, runs both on one network as they run in Kubernetes, and checks that
 * telemetry flows in and commands flow out. Runs in {@code verify} (failsafe), so it needs Docker.
 */
class YamcsSmokeIT {

    private static final String INSTANCE = "myproject";
    private static final Duration PATIENCE = Duration.ofSeconds(60);

    private static Network network;
    private static GenericContainer<?> yamcs;
    private static GenericContainer<?> simulator;
    private static final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() throws IOException {
        Path server = Path.of("").toAbsolutePath();
        Path bundle;
        try (Stream<Path> files = Files.list(server.resolve("target"))) {
            bundle = files.filter(f -> f.getFileName().toString().endsWith("-bundle.tar.gz")).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No bundle in target/: run mvn verify, not test"));
        }
        Path sim = Path.of(System.getProperty("simulator.dir", "../simulator")).toAbsolutePath();

        network = Network.newNetwork();

        // The simulator starts first: Yamcs resolves the command host (YAMCS_TC_HOST) once, when the link starts, and
        // if the name doesn't resolve then, udp-out drops every command while still reporting status OK. In
        // Kubernetes the simulator's Service exists before Yamcs starts (sync wave). The simulator copes with Yamcs
        // not being up yet.
        simulator = new GenericContainer<>(new ImageFromDockerfile("yamcs-lab/simulator-it", true)
                .withFileFromPath("Dockerfile", sim.resolve("Dockerfile"))
                .withFileFromPath("simulator.py", sim.resolve("simulator.py"))
                .withFileFromPath("testdata.ccsds", sim.resolve("testdata.ccsds")))
                .withNetwork(network)
                .withNetworkAliases("simulator")
                .withCommand("--tm_host", "yamcs", "--tc_host", "0.0.0.0", "--rate", "5")
                .waitingFor(Wait.forLogMessage("Using playback rate.*\\n", 1));
        simulator.start();

        yamcs = new GenericContainer<>(new ImageFromDockerfile("yamcs-lab/yamcs-server-it", true)
                .withFileFromPath("Dockerfile", server.resolve("docker/Dockerfile"))
                .withFileFromPath("target/" + bundle.getFileName(), bundle))
                .withNetwork(network)
                .withNetworkAliases("yamcs")
                .withEnv("YAMCS_TC_HOST", "simulator")
                .withEnv("YAMCS_SECRET_KEY", "smoke-test")
                .withExposedPorts(8090)
                .waitingFor(Wait.forHttp("/api").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(2)));
        yamcs.start();
    }

    @AfterAll
    static void stop() {
        if (simulator != null) {
            simulator.stop();
        }
        if (yamcs != null) {
            yamcs.stop();
        }
        if (network != null) {
            network.close();
        }
    }

    @Test
    void loadsTheMissionDatabase() throws Exception {
        JsonObject parameters = get("/api/mdb/" + INSTANCE + "/parameters?limit=1");

        assertThat(parameters.get("totalSize").getAsInt()).isPositive();
    }

    @Test
    void receivesTelemetryFromTheSimulator() throws Exception {
        eventually("udp-in has received packets", () -> link("udp-in", "dataInCount") > 0);

        // A parameter from the MDB has a value, so the packets were decoded, not just counted
        eventually("Height has a value", () -> {
            JsonObject value = getQuietly("/api/processors/" + INSTANCE + "/realtime/parameters/" + INSTANCE + "/Height");
            return value != null && value.has("engValue");
        });
    }

    @Test
    void checksBatteryVoltageAgainstItsAlarmLimits() throws Exception {
        String parameter = "/" + INSTANCE + "/Battery1_Voltage";
        JsonObject definition = get("/api/mdb/" + INSTANCE + "/parameters" + parameter);

        assertThat(definition.toString()).contains("staticAlarmRange", "WATCH", "WARNING", "CRITICAL");

        // A live value carries a monitoring result only when it was checked against limits. The replay is too slow
        // to reach the limits here, so this checks the checking, not an alarm
        eventually("Battery1_Voltage has a monitoring result", () -> {
            JsonObject value = getQuietly("/api/processors/" + INSTANCE + "/realtime/parameters" + parameter);
            return value != null && value.has("monitoringResult");
        });
    }

    @Test
    void sendsACommandToTheSimulator() throws Exception {
        HttpResponse<String> issued = http.send(HttpRequest.newBuilder(url("/api/processors/" + INSTANCE
                + "/realtime/commands/" + INSTANCE + "/SwitchVoltageOn"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"args\": {\"Battery\": 1}}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(issued.statusCode()).as(issued.body()).isEqualTo(200);

        eventually("udp-out has sent the command", () -> link("udp-out", "dataOutCount") > 0);
        eventually("the simulator has counted it", () -> simulator.getLogs().contains("Received: 1 commands"));
    }

    @Test
    void keepsItsArchiveInTheDataVolume() throws Exception {
        // YAMCS_DATA_DIR (set by the image) is honoured, so the Kubernetes volume at /yamcs/data holds the archive
        var listing = yamcs.execInContainer("ls", "/yamcs/data");

        assertThat(listing.getStdout()).contains(INSTANCE);
    }

    private static long link(String name, String counter) {
        JsonObject link = getQuietly("/api/links/" + INSTANCE + "/" + name);
        return link == null || !link.has(counter) ? 0 : link.get(counter).getAsLong();
    }

    private static JsonObject get(String path) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(url(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + ": " + response.body()).isEqualTo(200);
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static JsonObject getQuietly(String path) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(url(path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 ? JsonParser.parseString(response.body()).getAsJsonObject() : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static URI url(String path) {
        return URI.create("http://" + yamcs.getHost() + ":" + yamcs.getMappedPort(8090) + path);
    }

    private static void eventually(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Not within " + PATIENCE.toSeconds() + " s: " + what
                        + "\n--- yamcs log ---\n" + tail(yamcs.getLogs())
                        + "\n--- simulator log ---\n" + tail(simulator.getLogs()));
            }
            Thread.sleep(500);
        }
    }

    private static String tail(String log) {
        return log.length() > 4000 ? log.substring(log.length() - 4000) : log;
    }
}
