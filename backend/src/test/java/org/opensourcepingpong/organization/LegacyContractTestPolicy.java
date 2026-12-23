package org.opensourcepingpong.organization;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Pre-multi-organization domain contract tests (including formerly public reads)
 * test the controllers in isolation from the new entry gate. The entry gate has
 * separate real-authentication, real-PostgreSQL integration tests.
 */
@TestConfiguration(proxyBeanMethods = false)
public class LegacyContractTestPolicy {
    @Bean @Primary
    OrganizationEntryPolicy legacyContractPolicy() {
        return (request, user) -> {};
    }
}
