package com.mytechbytes.starterkit.monitoring.service;

import java.time.Duration;
import java.util.LinkedHashMap;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.integration.report.ErrorReporter;
import com.mytechbytes.starterkit.integration.report.Fault;
import com.mytechbytes.starterkit.monitoring.dto.BrowserFaultRequest;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Faults that happen in people's browsers. The browser tells the application, on its own address, and the application
 * tells the error service: no page loads anything from elsewhere, and what leaves is scrubbed here.
 */
@Service
public class BrowserFaultService {

    private static final Logger LOG = LoggerFactory.getLogger(BrowserFaultService.class);

    // Anyone may report, signed in or not, so how often is bounded: for a caller, and for everyone together.
    static final RateLimit FROM_ONE = new RateLimit("browser_fault_ip", 20, Duration.ofMinutes(10));
    static final RateLimit FROM_ALL = new RateLimit("browser_fault", 300, Duration.ofMinutes(1));

    private final RateLimiter limits;
    private final ErrorReporter reporter;
    private final MeterRegistry meters;

    BrowserFaultService(RateLimiter limits, ErrorReporter reporter, MeterRegistry meters) {
        this.limits = limits;
        this.reporter = reporter;
        this.meters = meters;
        // Counted from nothing, so that the figure is there before the first fault.
        meters.counter("starterkit.faults", "source", "browser");
    }

    /** Counts the caller's try. Called before the report is looked at, so that rubbish is limited too. */
    public void admit() {
        limits.hit(FROM_ONE, RequestInfo.current().map(RequestInfo::network).orElse("unknown"));
        limits.hit(FROM_ALL, "all");
    }

    public void receive(BrowserFaultRequest report) {
        var problems = new LinkedHashMap<String, Message>();
        longer(problems, "kind", report.kind(), 100);
        longer(problems, "message", report.message(), 2000);
        longer(problems, "stack", report.stack(), 8000);
        longer(problems, "page", report.page(), 200);
        if (report.message() == null || report.message().isBlank()) {
            problems.put("message", Message.SAY_WHAT_WENT_WRONG);
        }
        var page = report.page() == null ? "" : report.page();
        if (!page.isEmpty() && !page.startsWith("/")) {
            problems.put("page", Message.GIVE_PAGE_PATH);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        var path = page.split("[?#]", 2)[0];
        var kind = report.kind() == null || report.kind().isEmpty() ? "Error" : report.kind();
        var fault = new Fault(Fault.Source.BROWSER, kind, report.message(), report.stack(), path,
                RequestInfo.current().map(RequestInfo::requestId).orElse("")).cleaned();
        meters.counter("starterkit.faults", "source", "browser").increment();
        // A warning, not an error: the application's own faults are what the server logs as errors.
        LOG.atWarn().addKeyValue("kind", fault.kind()).addKeyValue("error", fault.message())
                .addKeyValue("page", fault.route()).log("browser fault");
        reporter.report(fault);
    }

    private static void longer(LinkedHashMap<String, Message> problems, String field, String value, int most) {
        if (value != null && value.codePointCount(0, value.length()) > most) {
            problems.put(field, Message.TOO_LONG);
        }
    }
}
