package com.capdi.backend;

import org.flywaydb.core.Flyway;

import java.util.Arrays;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

public final class FlywayAssertions {
    private FlywayAssertions() {}

    public static void assertSchemaUpToDate(Flyway flyway) {
        var info = flyway.info();
        assertThat(info.pending()).isEmpty();
        var versions = Arrays.stream(info.applied())
                .filter(migration -> migration.getVersion() != null)
                .map(migration -> migration.getVersion().getVersion())
                .toList();
        // V53 adds electrical announcements. Later versions may extend the sequence.
        assertThat(versions).hasSizeGreaterThanOrEqualTo(53)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, versions.size()).mapToObj(String::valueOf).toList());
    }
}
