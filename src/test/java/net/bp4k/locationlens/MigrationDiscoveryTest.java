package net.bp4k.locationlens;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class MigrationDiscoveryTest {

    @Test
    void productionMigrationsHaveUniqueVersions() {
        // Most application tests disable Flyway and use Hibernate-created H2
        // tables. Explicit discovery catches collisions in the production scripts.
        assertDoesNotThrow(() -> Flyway.configure()
                .dataSource("jdbc:h2:mem:migration_discovery", "sa", "")
                .locations("classpath:db/migration")
                .load()
                .info());
    }
}
