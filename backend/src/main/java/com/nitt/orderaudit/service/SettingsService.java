package com.nitt.orderaudit.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SettingsService {
    private final JdbcClient db;

    public SettingsService(JdbcClient db) { this.db = db; }

    public String get(String key, String dflt) {
        return db.sql("select setting_value from setting where setting_key = :k").param("k", key)
                 .query(String.class).optional().orElse(dflt);
    }

    public BigDecimal tolerancePct() { return new BigDecimal(get("variance_tolerance_pct", "3")); }

    public String companyState() { return get("company_state_code", "33"); }

    public Map<String, String> all() {
        return db.sql("select setting_key, setting_value from setting").query().listOfRows().stream()
                 .collect(Collectors.toMap(r -> (String) r.get("setting_key"), r -> (String) r.get("setting_value")));
    }

    public void put(String key, String value) {
        db.sql("insert into setting(setting_key, setting_value) values (:k,:v) on duplicate key update setting_value = :v")
          .param("k", key).param("v", value).update();
    }
}
