package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InboxSqlTemplateClasspathTest {

    @Test
    void exposesTheDocumentedInboxTemplate() {
        assertThat(getClass().getClassLoader().getResource("jfoundry/sql/inbox/common/create_inbox_message.sql"))
                .isNotNull();
    }
}
