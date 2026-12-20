# JDBC 方言与契约测试

Workflow、Inbox 和 Outbox 通过 `JdbcConnectionAccess` 借用调用方的事务连接。默认解析器缓存方言注册信息，每次操作都根据当前连接的元数据匹配。因此同一个路由数据源在不同事务中可以连接不同数据库。应在取得事务连接前完成路由。同一事务内切换数据库无法保证跨库原子性。

## 注册方言

生产环境支持 MySQL（`mysql`）和 PostgreSQL（`postgresql`），本地测试可用 H2（`h2`）。沿用应用的驱动和迁移脚本即可，无需额外方言依赖。

接入其他数据库时，实现线程安全的 `JdbcDialect`，提供稳定且唯一的标识。在 `supports` 中匹配数据库产品和版本。`limit` 接收带排序的查询，返回包含 SQL 和按位置排列的绑定参数的 `JdbcQuery`。`selectForUpdate` 生成单表加锁查询，保持条件参数的绑定顺序。SQL 片段仅使用可信模板，外部值通过参数绑定。

在适配包的以下服务文件中写入实现类的全限定名。

```text
META-INF/services/io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect
```

默认注册表发现 SPI 类加载器可见的服务。没有匹配、标识重复或多项匹配时都会明确报错。使用自定义类加载器或原生镜像时，也可以跳过服务发现，显式向连接入口提供本次使用的全部方言。

```java
var access = hostAccess.withDialects(new JdbcDialectResolver(new VendorDialect()));
var workflow = new JdbcWorkflowStore(access, "jfoundry_");
```

## 按需接入 Inbox

使用 Inbox 时，在以下文件中注册标识相同的 `InboxInsertStrategy`，也可以调用 `new JdbcInboxMessageStore(access, new VendorInboxInsert())`。显式构造时仅使用传入的策略。Workflow 和 Outbox 无需加载 Inbox 服务。

```text
META-INF/services/io.huahill.jfoundry.infrastructure.inbox.jdbc.InboxInsertStrategy
```

原子插入状态为 PROCESSING 的记录。消费者和消息标识重复时，完整保留已有记录。使用传入的记录标识和令牌，绑定领取时间、创建时间和更新时间。其他错误必须向上传播。即使驱动将重复插入报告为影响一行，存储仍会加锁核对领取权。租约到期、重试和令牌校验由存储负责。

## 验证目标数据库

在 Maven 的 test 作用域引入 `io.github.huahill:jfoundry-jdbc-tck`。提供驱动和**独立的空测试库**，用默认表名创建框架表，另执行 `CREATE TABLE jfoundry_tck_probe (id INTEGER PRIMARY KEY)`。新增数据库由适配方提供迁移脚本。测试会提交数据并发起竞争事务，需要多个独立连接。每轮完成后销毁测试库。

```java
JdbcFixture fixture = testDataSource::getConnection;
fixture.verifyAll("vendor");
```

引入 `io.huahill.jfoundry.testing.jdbc.JdbcFixture`。显式注册时可以覆盖 `access(Connection)` 和按需覆盖 `inbox(Connection)`。也可以单独调用 `WorkflowStoreContract.verify(fixture)` 等契约。整套测试覆盖限行、锁释放、事务回滚、版本冲突、并发领取、失效令牌和批量清理。还需在目标环境验证建表迁移、驱动行为和原生镜像注册。

如需验证动态路由，请再用两个独立数据库运行以下检查。

```java
JdbcDialectContract.verifyRouting(JdbcDialectResolver.defaults(),
        mysql::getConnection, "mysql", postgres::getConnection, "postgresql");
```

## 升级

`JdbcDialect` 从枚举改为 SPI 接口。直接使用该类型的项目应重新编译。原先使用 `forProduct` 和枚举分支的代码改用 `JdbcDialectResolver.defaults().resolve(metadata)` 或 `JdbcStatements.dialect()`。原有 SQL 后缀拼接改用 `queryLimited` 和 `selectForUpdate`。已有存储构造方法、运行时启动器和业务表结构保持不变。
