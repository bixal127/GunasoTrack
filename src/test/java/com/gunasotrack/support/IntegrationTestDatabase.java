package com.gunasotrack.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The database the integration tests run against.
 *
 * <ul>
 *   <li>Default: a throwaway MySQL 8.4 in Docker (Testcontainers), started once for the whole test run.</li>
 *   <li>Without Docker, point the tests at an existing empty database instead:
 *       {@code ./mvnw verify -Dit.db.url=jdbc:mysql://localhost:3306/gunasotrack_it?createDatabaseIfNotExist=true
 *       -Dit.db.platform=org.hibernate.dialect.MariaDBDialect} (the last flag only for MariaDB;
 *       optional {@code -Dit.db.username} / {@code -Dit.db.password}).</li>
 *   <li>With neither, the integration tests are skipped (see {@link #available()}), and the unit tests still run.</li>
 * </ul>
 */
public final class IntegrationTestDatabase {

    private static final String EXTERNAL_URL = System.getProperty("it.db.url");

    private static MySQLContainer mysql;

    private IntegrationTestDatabase() {
    }

    /** Used by {@code @EnabledIf} on {@link IntegrationTest}. */
    public static boolean available() {
        return EXTERNAL_URL != null || DockerClientFactory.instance().isDockerAvailable();
    }

    static synchronized void register(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> System.getProperty("it.db.username", "root"));
            registry.add("spring.datasource.password", () -> System.getProperty("it.db.password", ""));
            String platform = System.getProperty("it.db.platform");
            if (platform != null) {
                registry.add("spring.jpa.database-platform", () -> platform);
            }
            return;
        }
        if (mysql == null) {
            mysql = new MySQLContainer(DockerImageName.parse("mysql:8.4"));
            mysql.start();
        }
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }
}
