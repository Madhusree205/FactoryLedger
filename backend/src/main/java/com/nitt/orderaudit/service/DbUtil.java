package com.nitt.orderaudit.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/** Tiny helpers over JdbcClient. Parameters are passed as name, value, name, value ... */
public final class DbUtil {
    private DbUtil() {}

    private static JdbcClient.StatementSpec bind(JdbcClient db, String sql, Object... kv) {
        JdbcClient.StatementSpec s = db.sql(sql);
        for (int i = 0; i < kv.length; i += 2) s = s.param((String) kv[i], kv[i + 1]);
        return s;
    }

    public static List<Map<String, Object>> rows(JdbcClient db, String sql, Object... kv) {
        return bind(db, sql, kv).query().listOfRows();
    }

    public static Optional<Map<String, Object>> opt(JdbcClient db, String sql, Object... kv) {
        List<Map<String, Object>> r = rows(db, sql, kv);
        return r.isEmpty() ? Optional.empty() : Optional.of(r.get(0));
    }

    public static Map<String, Object> one(JdbcClient db, String what, String sql, Object... kv) {
        return opt(db, sql, kv).orElseThrow(() -> ApiException.notFound(what + " not found"));
    }

    public static int update(JdbcClient db, String sql, Object... kv) {
        return bind(db, sql, kv).update();
    }

    public static long insert(JdbcClient db, String sql, Object... kv) {
        KeyHolder kh = new GeneratedKeyHolder();
        bind(db, sql, kv).update(kh);
        return kh.getKey().longValue();
    }

    public static BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }

    public static java.time.LocalDate date(Object o) {
        if (o == null) return null;
        if (o instanceof java.time.LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        if (o instanceof java.util.Date d) return new java.sql.Date(d.getTime()).toLocalDate();
        return java.time.LocalDate.parse(o.toString().substring(0, 10));
    }

    public static long lng(Object o) { return ((Number) o).longValue(); }

    public static String pad(String prefix, long id, int width) { return prefix + String.format("%0" + width + "d", id); }
}
