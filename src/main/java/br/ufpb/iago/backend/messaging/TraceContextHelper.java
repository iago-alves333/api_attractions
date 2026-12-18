package br.ufpb.iago.backend.messaging;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Propagates W3C traceparent context across PostgreSQL Outbox and RabbitMQ AMQP headers.
 */
@Component
public class TraceContextHelper {

    private static final Pattern TRACEPARENT_PATTERN = Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$");

    private Tracer tracer;

    @Autowired(required = false)
    public void setTracer(Tracer tracer) {
        this.tracer = tracer;
    }

    public String currentTraceparent() {
        if (tracer == null) {
            return null;
        }
        Span current = tracer.currentSpan();
        if (current == null || current.context() == null) {
            return null;
        }
        String traceId = padLeftHex(current.context().traceId(), 32);
        String spanId = padLeftHex(current.context().spanId(), 16);
        String sampled = Boolean.TRUE.equals(current.context().sampled()) ? "01" : "00";
        return "00-" + traceId + "-" + spanId + "-" + sampled;
    }

    public void runInChildSpan(String traceparent, String spanName, Runnable action) {
        if (tracer == null) {
            action.run();
            return;
        }

        Span.Builder builder = tracer.spanBuilder().name(spanName);
        TraceContext parent = parseTraceparent(traceparent);
        if (parent != null) {
            builder.setParent(parent);
        }

        Span span = builder.start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            action.run();
        } catch (RuntimeException ex) {
            span.error(ex);
            throw ex;
        } finally {
            span.end();
        }
    }

    private TraceContext parseTraceparent(String traceparent) {
        if (traceparent == null || traceparent.isBlank() || tracer == null) {
            return null;
        }
        var matcher = TRACEPARENT_PATTERN.matcher(traceparent.trim().toLowerCase());
        if (!matcher.matches()) {
            return null;
        }
        String traceId = matcher.group(1);
        String spanId = matcher.group(2);
        boolean sampled = "01".equals(matcher.group(3));
        return tracer.traceContextBuilder()
                .traceId(traceId)
                .spanId(spanId)
                .sampled(sampled)
                .build();
    }

    private String padLeftHex(String hex, int length) {
        if (hex == null) {
            return "0".repeat(length);
        }
        String clean = hex.toLowerCase();
        if (clean.length() >= length) {
            return clean.substring(clean.length() - length);
        }
        return "0".repeat(length - clean.length()) + clean;
    }
}
