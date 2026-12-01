package com.mytechbytes.starterkit.health.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.mytechbytes.starterkit.health.dto.HealthReport;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class HealthService {

    private static final Logger LOG = LoggerFactory.getLogger(HealthService.class);
    private static final Duration WITHIN = Duration.ofSeconds(3);

    private final List<HealthCheck> checks;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    HealthService(List<HealthCheck> checks) {
        this.checks = checks;
    }

    /** Runs every check at once. Reasons are logged, not sent: the address is open to anyone. */
    public HealthReport ready() {
        var tasks = checks.stream().<Callable<Void>>map(check -> () -> {
            check.check();
            return null;
        }).toList();
        var results = new LinkedHashMap<String, String>();
        var all = HealthReport.OK;
        try {
            var done = workers.invokeAll(tasks, WITHIN.toMillis(), TimeUnit.MILLISECONDS);
            for (var i = 0; i < done.size(); i++) {
                var name = checks.get(i).name();
                try {
                    done.get(i).get();
                    results.put(name, HealthReport.OK);
                } catch (Exception e) {
                    var reason = e.getCause() == null ? e : e.getCause();
                    LOG.atWarn().addKeyValue("check", name).addKeyValue("error", reason.toString()).log("not ready");
                    results.put(name, HealthReport.UNAVAILABLE);
                    all = HealthReport.UNAVAILABLE;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new HealthReport(HealthReport.UNAVAILABLE, null);
        }
        return new HealthReport(all, results);
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }
}
