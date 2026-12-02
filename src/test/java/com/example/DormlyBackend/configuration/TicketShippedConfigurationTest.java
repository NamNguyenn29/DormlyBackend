package com.example.DormlyBackend.configuration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.scheduling.support.CronExpression;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the configuration the application ships with, which the test profile would otherwise mask. */
class TicketShippedConfigurationTest {

    /** Resolves a property the way a deployment without any ticket environment variable would. */
    private String shipped(String key, String... profileFiles) throws IOException {
        Properties merged = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        for (String file : profileFiles) {
            merged.putAll(PropertiesLoaderUtils.loadProperties(new ClassPathResource(file)));
        }
        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new PropertiesPropertySource("shipped", merged));
        return new PropertySourcesPropertyResolver(sources).getProperty(key);
    }

    @Test
    @DisplayName("The current ticket flow is on by default, with and without the docker profile")
    void ticketModeDefaultsToActive() throws IOException {
        assertEquals("ACTIVE", shipped("ticket.phase3.mode"));
        assertEquals("ACTIVE", shipped("ticket.phase3.mode", "application-docker.properties"));
    }

    @Test
    @DisplayName("Overdue tickets are checked every five minutes")
    void overdueCheckRunsEveryFiveMinutes() throws IOException {
        for (String cron : new String[]{
                shipped("ticket.scheduler.overdue-cron"),
                shipped("ticket.scheduler.overdue-cron", "application-docker.properties")}) {
            CronExpression expression = CronExpression.parse(cron);
            LocalDateTime first = expression.next(LocalDateTime.of(2026, 1, 1, 12, 1));
            assertEquals(Duration.ofMinutes(5), Duration.between(first, expression.next(first)));
        }
    }

    @Test
    @DisplayName("Compose and the example environment file expose the ticket mode")
    void deploymentFilesPassTicketMode() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        assertEquals(2, compose.split("TICKET_PHASE3_MODE: \\$\\{TICKET_PHASE3_MODE:-ACTIVE}", -1).length - 1,
                "backend and backend-dev must both receive the mode");
        assertTrue(Files.readString(Path.of(".env.example")).lines()
                .anyMatch("TICKET_PHASE3_MODE=ACTIVE"::equals));
    }
}
