package com.nitt.orderaudit.config;

import com.nitt.orderaudit.service.SeedService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class StartupSeeder implements ApplicationRunner {
    private final SeedService seed;
    private final boolean enabled;

    public StartupSeeder(SeedService seed, @Value("${app.seed.enabled}") boolean enabled) {
        this.seed = seed; this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (enabled && seed.isEmpty()) seed.seed();
    }
}
