package com.mytechbytes.starterkit.common.retention;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Removes the records that have been kept long enough. The audit log, invoices, payments and consents are kept for
 * good, so no module offers them.
 */
@Service
public class Retention {

    private static final Logger LOG = LoggerFactory.getLogger(Retention.class);

    private final List<Prunable> kept;
    private final TransactionTemplate transaction;
    private final Clock clock;

    Retention(List<Prunable> kept, TransactionTemplate transaction, Clock clock) {
        this.kept = kept;
        this.transaction = transaction;
        this.clock = clock;
    }

    /**
     * Removes what is due and says how many of each kind went. A kind that fails does not stop the others; what is left
     * goes the next time.
     */
    public Map<String, Integer> prune() {
        var now = clock.instant();
        var removed = new LinkedHashMap<String, Integer>();
        for (var module : kept) {
            module.expired(now).forEach((kind, remove) -> {
                try {
                    removed.put(kind, transaction.execute(status -> remove.getAsInt()));
                } catch (RuntimeException e) {
                    LOG.error("old {} not removed: {}", kind, e.getClass().getSimpleName());
                }
            });
        }
        return removed;
    }
}
