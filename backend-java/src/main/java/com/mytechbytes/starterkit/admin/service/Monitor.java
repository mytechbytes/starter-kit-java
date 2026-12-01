package com.mytechbytes.starterkit.admin.service;

import java.util.ArrayList;
import java.util.List;

import com.mytechbytes.starterkit.admin.dto.AdminViews.HealthItem;
import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.health.service.HealthService;
import com.mytechbytes.starterkit.notifications.service.WorkerBeat;
import org.springframework.stereotype.Component;

/**
 * Tells the dashboard how what the application depends on is doing: the checks that say whether it can serve, the
 * worker, and the sending of messages. Reasons are not given, only what is wrong in general words.
 */
@Component
class Monitor {

    private final HealthService health;
    private final WorkerBeat worker;
    private final AdminLists lists;

    Monitor(HealthService health, WorkerBeat worker, AdminLists lists) {
        this.health = health;
        this.worker = worker;
        this.lists = lists;
    }

    List<HealthItem> health() {
        var out = new ArrayList<HealthItem>();
        var checks = health.ready().checks();
        (checks == null ? java.util.Map.<String, String>of() : checks).forEach((name, result) -> out.add(result.equals("ok")
                ? new HealthItem(name, "ok", "")
                : new HealthItem(name, "down", "It does not answer as it should. The log says why.")));
        out.add(switch (worker.heard()) {
            case HEARD -> new HealthItem("worker", "ok", "");
            case SILENT -> new HealthItem("worker", "down",
                    "No worker has been heard from for a minute: messages wait and nothing is billed.");
            case UNKNOWN -> new HealthItem("worker", "degraded", "Whether a worker runs cannot be told.");
        });
        try {
            var state = lists.deliveryState();
            var waiting = ((Number) state[0]).longValue();
            var failed = ((Number) state[1]).longValue();
            out.add(waiting > 0 || failed > 0
                    ? new HealthItem("messages", "degraded",
                            waiting + " waiting longer than five minutes, " + failed + " given up in the last day.")
                    : new HealthItem("messages", "ok", ""));
        } catch (RuntimeException e) {
            out.add(new HealthItem("messages", "degraded", "How sending goes cannot be told."));
        }
        return out;
    }
}
