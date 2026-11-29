package com.vault.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    @Query("""
            select a from AuditEvent a
            where (:userId is null or a.actorUserId = :userId or a.targetUserId = :userId)
            order by a.at desc, a.id desc""")
    Page<AuditEvent> recent(Long userId, Pageable pageable);
}
