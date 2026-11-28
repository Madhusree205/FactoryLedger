package com.nitt.orderaudit.web;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.config.JwtService;
import com.nitt.orderaudit.service.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthController(JdbcClient db, PasswordEncoder encoder, JwtService jwt) { this.db = db; this.encoder = encoder; this.jwt = jwt; }

    public record LoginReq(String username, String password) {}

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginReq r) {
        var row = opt(db, "select id, username, password_hash, full_name, role from app_user where username = :u and active = true", "u", r.username() == null ? "" : r.username().trim());
        if (row.isEmpty() || r.password() == null || !encoder.matches(r.password(), (String) row.get().get("password_hash"))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Wrong username or password");
        }
        AuthUser u = new AuthUser(lng(row.get().get("id")), (String) row.get().get("username"), (String) row.get().get("role"), (String) row.get().get("full_name"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", jwt.issue(u));
        out.put("user", u);
        return out;
    }

    @GetMapping("/me")
    public AuthUser me(@AuthenticationPrincipal AuthUser u) { return u; }
}
