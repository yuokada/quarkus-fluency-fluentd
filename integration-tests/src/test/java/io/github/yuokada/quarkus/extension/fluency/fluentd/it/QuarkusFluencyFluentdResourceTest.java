package io.github.yuokada.quarkus.extension.fluency.fluentd.it;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

import io.github.yuokada.quarkus.extension.fluency.fluentd.it.FluentdTestResource.InjectFluentdContainer;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;

@QuarkusTest
@QuarkusTestResource(FluentdTestResource.class)
public class QuarkusFluencyFluentdResourceTest {

    @InjectFluentdContainer
    GenericContainer<?> fluentd;

    @Test
    public void testHelloEndpoint() {
        given().when().get("/quarkus-fluency-fluentd").then().statusCode(200).body(is("Hello quarkus-fluency-fluentd"));
    }

    @Test
    public void testJacksonJsonEndpoint() {
        given().when()
                .get("/quarkus-fluency-fluentd/json")
                .then()
                .statusCode(200)
                .body("status", is("ok"));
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
    public void testEmitDeliversJavaTimeValuesAsStrings() throws Exception {
        String message = UUID.randomUUID().toString();
        var receivedRecord = new CompletableFuture<String>();
        fluentd.followOutput(frame -> {
            String line = frame.getUtf8String();
            if (line.contains("test.java-time:") && line.contains("\"message\":\"" + message + "\"")) {
                receivedRecord.complete(line);
            }
        });

        given().when()
                .post("/quarkus-fluency-fluentd/emit?tag=test.java-time&message=" + message)
                .then()
                .statusCode(200);

        assertThat(
                receivedRecord.get(10, TimeUnit.SECONDS),
                allOf(
                        containsString("\"instant\":\"2026-04-21T06:43:00.123456789Z\""),
                        containsString("\"calendar\":[{\"date\":\"2026-04-21\"}]"),
                        containsString("\"zoned\":\"2026-04-21T15:43:00+09:00[Asia/Tokyo]\""),
                        containsString("\"legacyDate\":0")));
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
