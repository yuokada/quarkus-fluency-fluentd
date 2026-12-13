package io.github.yuokada.quarkus.extension.fluency.fluentd.it;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.WaitingConsumer;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;

@QuarkusTest
@QuarkusTestResource(FluentdTestResource.class)
public class QuarkusFluencyFluentdResourceTest {

    GenericContainer<?> fluentd;

    @Test
    public void testHelloEndpoint() {
        given().when().get("/quarkus-fluency-fluentd").then().statusCode(200).body(is("Hello quarkus-fluency-fluentd"));
    }

    @Test
    public void testStatusEndpoint() {
        // No real Fluentd in tests — expect 200 (connected) or 503 (disconnected), not a 5xx crash
        int status = given().when()
                .get("/quarkus-fluency-fluentd/status")
                .then()
                .extract()
                .statusCode();
        Assertions.assertTrue(status == 200 || status == 503, "Expected 200 or 503 but got: " + status);
    }

    @Test
    public void testEmitDeliversJavaTimeValuesAsStrings() throws TimeoutException {
        WaitingConsumer output = new WaitingConsumer();
        fluentd.followOutput(output);

        given().when()
                .post("/quarkus-fluency-fluentd/emit?tag=test.java-time&message=hello")
                .then()
                .statusCode(200);

        output.waitUntil(
                frame -> {
                    String line = frame.getUtf8String();
                    return line.contains("test.java-time:")
                            && line.contains("\"instant\":\"2026-04-21T06:43:00.123456789Z\"")
                            && line.contains("\"calendar\":{\"date\":\"2026-04-21\"}")
                            && line.contains("\"zoned\":\"2026-04-21T15:43:00+09:00[Asia/Tokyo]\"")
                            && line.contains("\"duration\":\"PT30S\"")
                            && line.contains("\"legacyDate\":0");
                },
                10,
                TimeUnit.SECONDS);
    }

    @Test
    public void testValidatedEmitWithValidInput() {
        // No real Fluentd — 200 or 503 acceptable, but no 400
        int status = given().when()
                .post("/quarkus-fluency-fluentd/validated-emit?tag=myapp.events&message=hello")
                .then()
                .extract()
                .statusCode();
        Assertions.assertTrue(status == 200 || status == 503, "Expected 200 or 503 but got: " + status);
    }

    @Test
    public void testValidatedEmitWithNullTagReturnsBadRequest() {
        given().when()
                .post("/quarkus-fluency-fluentd/validated-emit?message=hello")
                .then()
                .statusCode(400)
                .body(containsString("Invalid validated-emit request"));
    }

    @Test
    public void testValidatedEmitWithInvalidTagFormatReturnsBadRequest() {
        given().when()
                .post("/quarkus-fluency-fluentd/validated-emit?tag=.invalid&message=hello")
                .then()
                .statusCode(400)
                .body(containsString("Invalid validated-emit request"));
    }

    @Test
    public void testReadinessHealthCheckIsRegistered() {
        // The health check must be present in the readiness endpoint. 200 (UP) or 503 (DOWN) both
        // indicate the check ran. Asserting on the JSON structure (checks[].name == "fluentd")
        // rather than a raw substring avoids false positives from other components that happen to
        // include the word "fluentd" in their output.
        given().when()
                .get("/q/health/ready")
                .then()
                .statusCode(anyOf(is(200), is(503)))
                .body("checks.name", hasItem("fluentd"));
    }
}
