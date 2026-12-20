package com.gunasotrack.support;

import org.junit.jupiter.api.condition.EnabledIf;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Skips a test class when there is neither Docker nor an external test database (see {@link IntegrationTestDatabase}). */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@EnabledIf(value = "com.gunasotrack.support.IntegrationTestDatabase#available",
        disabledReason = "No Docker and no -Dit.db.url: integration tests need a real database")
public @interface NeedsDatabase {
}
