package io.huahill.jfoundry.integration.support;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;

@SpringBootConfiguration
@EnableAutoConfiguration(exclude = io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration.class)
public class JpaOutboxInboxDatabaseConfig {
}
