package io.huahill.jfoundry.autoconfigure.jpa;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import jakarta.persistence.EntityManagerFactory;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JpaStoreAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JpaConnectionAutoConfiguration.class,
                    MybatisPlusConnectionAutoConfiguration.class, InboxJdbcAutoConfiguration.class,
                    OutboxJdbcAutoConfiguration.class))
            .withBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class));

    @Test
    void sharesTheJpaConnectionAdapterAcrossStores() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(JdbcConnectionAccess.class);
            assertThat(context.getBean(JdbcConnectionAccess.class)).isInstanceOf(JpaConnectionAccess.class);
            assertThat(context.getBean(InboxMessageStore.class)).isInstanceOf(JdbcInboxMessageStore.class);
            assertThat(context.getBean(OutboxMessageStore.class)).isInstanceOf(JdbcOutboxMessageStore.class);
        });
    }

    @Test
    void prefersMybatisWhenBothArePresent() {
        runner.withBean(SqlSessionFactory.class, () -> mock(SqlSessionFactory.class)).run(context -> {
            assertThat(context).hasSingleBean(JdbcConnectionAccess.class).hasBean("mybatisPlusConnectionAccess");
            assertThat(context).hasSingleBean(InboxMessageStore.class).hasSingleBean(OutboxMessageStore.class);
        });
    }

    @Test
    void backsOffWithoutSpringOrm() {
        runner.withClassLoader(new FilteredClassLoader(SharedEntityManagerCreator.class)).run(context ->
                assertThat(context).doesNotHaveBean(InboxMessageStore.class).doesNotHaveBean(OutboxMessageStore.class));
    }

    @Test
    void preservesUserStoresAndConnectionAccess() {
        var inbox = mock(InboxMessageStore.class);
        var outbox = mock(OutboxMessageStore.class);
        var access = mock(JdbcConnectionAccess.class);
        runner.withBean(InboxMessageStore.class, () -> inbox).withBean(OutboxMessageStore.class, () -> outbox)
                .withBean(JdbcConnectionAccess.class, () -> access).run(context -> {
                    assertThat(context.getBean(InboxMessageStore.class)).isSameAs(inbox);
                    assertThat(context.getBean(OutboxMessageStore.class)).isSameAs(outbox);
                    assertThat(context.getBean(JdbcConnectionAccess.class)).isSameAs(access);
                });
    }
}
