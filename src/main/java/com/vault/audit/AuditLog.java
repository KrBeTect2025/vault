package com.vault.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Writes the audit trail. Two flavours, and the difference matters:
 *
 * <ul>
 *   <li>{@link #record}: part of the caller's transaction. Used for things that
 *       happened; if the action rolls back, so does its audit line.</li>
 *   <li>{@link #recordIndependently}: its own transaction (REQUIRES_NEW). Used for
 *       failures, like a wrong password: the login is about to throw and roll back,
 *       but the attempt must still be on record.</li>
 * </ul>
 */
@Service
public class AuditLog {

    private final AuditEventRepository events;
    private final Clock clock;

    public AuditLog(AuditEventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditAction action, Long actorUserId, Long targetUserId, String details) {
        events.save(new AuditEvent(clock.instant(), action, actorUserId, targetUserId, details));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(AuditAction action, Long actorUserId, Long targetUserId, String details) {
        events.save(new AuditEvent(clock.instant(), action, actorUserId, targetUserId, details));
    }
}
