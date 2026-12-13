package io.github.yuokada.quarkus.extension.fluency.fluentd.it;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

import io.github.yuokada.quarkus.extension.fluency.fluentd.runtime.FluencyClient;

/** Verifies that Instant payloads serialize without requiring caller-side conversion. */
@QuarkusTest
@QuarkusTestResource(FluentdTestResource.class)
public class FluencyClientInstantSerializationTest {

    private static final Instant FIXED = Instant.parse("2026-04-21T06:43:00Z");

    @Inject
    FluencyClient fluencyClient;

    @Test
    public void emitAcceptsInstantAsEpochMillis() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "instant-millis");
        data.put("timestamp_ms", FIXED.toEpochMilli());

        Assertions.assertTrue(fluencyClient.emit("it.instant.millis", data), "long epoch millis must always serialize");
    }

    @Test
    public void emitAcceptsInstantAsIsoString() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "instant-iso");
        data.put("timestamp_iso", FIXED.toString());

        Assertions.assertTrue(fluencyClient.emit("it.instant.iso", data), "ISO-8601 String must always serialize");
    }

    @Test
    public void emitAcceptsRawInstantValue() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "instant-raw");
        data.put("timestamp", FIXED);

        Assertions.assertTrue(fluencyClient.emit("it.instant.raw", data), "raw Instant must serialize");
    }
}
