package io.github.yuokada.quarkus.extension.fluency.fluentd.runtime;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.jboss.logging.Logger;
import org.komamitsu.fluency.Fluency;
import org.komamitsu.fluency.fluentd.FluencyBuilderForFluentd;
import org.komamitsu.fluency.fluentd.recordformat.FluentdRecordFormatter;
import io.quarkus.runtime.Startup;

/**
 * CDI bean that manages the lifecycle of a {@link Fluency} client.
 *
 * <p>The bean is eagerly initialized at startup ({@link Startup}) so that invalid configuration
 * causes a clear startup failure rather than a confusing runtime error.
 *
 * <p>Connection failures at startup are handled gracefully — the bean remains available but
 * silently drops events until Fluentd becomes reachable.
 */
@Startup
@ApplicationScoped
public class FluencyClient {

    private static final Logger LOG = Logger.getLogger(FluencyClient.class);

    @Inject
    FluencyConfig config;

    private Fluency fluency;

    @PostConstruct
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void init() {
        if (!config.enabled()) {
            LOG.info("Fluency client is disabled (quarkus.fluency.enabled=false)");
            return;
        }
        validateConfig();
        try {
            FluencyBuilderForFluentd builder = new FluencyBuilderForFluentd();
            builder.setSenderMaxRetryCount(config.senderMaxRetryCount());
            builder.setBufferChunkInitialSize(config.bufferChunkInitialSize());
            builder.setBufferChunkRetentionSize(config.bufferChunkRetentionSize());
            builder.setBufferChunkRetentionTimeMillis(config.bufferChunkRetentionTimeMillis());
            builder.setRecordFormatter(createRecordFormatter());
            fluency = builder.build(config.host(), config.port());
            LOG.infof("Fluency client initialized — target: %s:%d", config.host(), config.port());
        } catch (Exception e) {
            LOG.warnf("Failed to initialize Fluency client (%s). Log forwarding disabled.", e.getMessage());
        }
    }

    private static FluentdRecordFormatter createRecordFormatter() {
        SimpleModule javaTimeFormat = new SimpleModule("FluencyJavaTimeFormat") {
            @Override
            public void setupModule(SetupContext context) {
                super.setupModule(context);
                var stringFormat = JsonFormat.Value.forShape(JsonFormat.Shape.STRING);
                // Preserve the wire format of legacy Date and Calendar values.
                for (Class<?> type : List.of(
                        Duration.class,
                        Instant.class,
                        LocalDate.class,
                        LocalDateTime.class,
                        LocalTime.class,
                        MonthDay.class,
                        OffsetDateTime.class,
                        OffsetTime.class,
                        Year.class,
                        YearMonth.class)) {
                    context.configOverride(type).setFormat(stringFormat);
                }
                context.configOverride(ZonedDateTime.class)
                        .setFormat(stringFormat.withFeature(JsonFormat.Feature.WRITE_DATES_WITH_ZONE_ID));
            }
        };
        var formatterConfig = new FluentdRecordFormatter.Config();
        formatterConfig.setJacksonModules(List.of(new JavaTimeModule(), javaTimeFormat));
        return new FluentdRecordFormatter(formatterConfig);
    }

    private void validateConfig() {
        String host = config.host();
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("quarkus.fluency.host must not be blank (got: '" + host + "')");
        }
        int port = config.port();
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("quarkus.fluency.port must be between 1 and 65535 (got: " + port + ")");
        }
        int initialSize = config.bufferChunkInitialSize();
        if (initialSize <= 0) {
            throw new IllegalStateException(
                    "quarkus.fluency.bufferChunkInitialSize must be positive (got: " + initialSize + ")");
        }
        int retentionSize = config.bufferChunkRetentionSize();
        if (retentionSize <= 0) {
            throw new IllegalStateException(
                    "quarkus.fluency.bufferChunkRetentionSize must be positive (got: " + retentionSize + ")");
        }
        if (initialSize >= retentionSize) {
            throw new IllegalStateException("quarkus.fluency.buffer-chunk-initial-size ("
                    + initialSize
                    + ") must be less than quarkus.fluency.buffer-chunk-retention-size ("
                    + retentionSize
                    + ")");
        }
        int retryCount = config.senderMaxRetryCount();
        if (retryCount < 0) {
            throw new IllegalStateException(
                    "quarkus.fluency.sender-max-retry-count must be >= 0 (got: " + retryCount + ")");
        }
        int retentionTimeMillis = config.bufferChunkRetentionTimeMillis();
        if (retentionTimeMillis <= 0) {
            throw new IllegalStateException("quarkus.fluency.buffer-chunk-retention-time-millis must be positive (got: "
                    + retentionTimeMillis
                    + ")");
        }
    }

    /**
     * Emits a record to Fluentd.
     *
     * @param tag the Fluentd tag
     * @param data the record fields
     * @return {@code true} if the record was accepted into the buffer
     */
    public boolean emit(String tag, Map<String, Object> data) {
        if (fluency == null) {
            return false;
        }
        try {
            fluency.emit(tag, data);
            return true;
        } catch (IOException e) {
            LOG.debugf("Failed to emit record to Fluentd (tag=%s): %s", tag, e.getMessage());
            return false;
        }
    }

    /** Returns whether the client successfully connected to Fluentd. */
    public boolean isAvailable() {
        return fluency != null;
    }

    @PreDestroy
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void destroy() {
        if (fluency != null) {
            try {
                fluency.close();
                LOG.info("Fluency client closed");
            } catch (Exception e) {
                LOG.warnf("Error closing Fluency client: %s", e.getMessage());
            }
        }
    }
}
