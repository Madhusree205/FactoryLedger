package com.nitt.orderaudit.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
    private final JdbcClient db;

    public AuditService(JdbcClient db) { this.db = db; }

    public void log(String entityType, Long entityId, String action, String details, String username) {
        db.sql("insert into audit_log(entity_type, entity_id, action, details, username) values (:t,:i,:a,:d,:u)")
          .param("t", entityType).param("i", entityId).param("a", action).param("d", details).param("u", username)
          .update();
    }
}
