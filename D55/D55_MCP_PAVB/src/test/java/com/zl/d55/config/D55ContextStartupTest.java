package com.zl.d55.config;

import com.zl.d55.document.vectorstore.PgVectorStoreProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.ConfigurableEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 容器装配守卫（整改轮新增）。
 *
 * <p>存在理由：迭代后全量测试 392 件全绿，应用却启不起来。缺口正好落在测试树没覆盖的
 * 一层——真实的 {@code ApplicationContext} 装配。属性类的 {@code @PostConstruct} 校验只在
 * 容器内执行，纯单元测试永远碰不到它，所以那次的命名空间漂移一路穿过了整套测试。</p>
 *
 * <p>本类的拦截原理：一旦 {@code app.pgvector.*} 再次消失，{@link PgVectorStoreProperties}
 * 的 {@code password} 会落回字段默认空值，其 {@code validate()} 在容器刷新期抛异常，
 * 本类即报错——不需要任何额外断言就能挡住同类事故。</p>
 *
 * <p>为什么必须连真库（不可改为假口令）：{@code PgVectorStore} 在容器刷新阶段即取得
 * JDBC 连接并做 schema 初始化，实测注入哨兵口令会得到
 * {@code FATAL: password authentication failed for user "postgres"}，容器直接起不来
 * 因此本类是<b>集成性质</b>的守卫，而非纯单测。</p>
 *
 * <p>环境前置：本机需注入 {@code PG_VECTOR_PASSWORD} 且 PostgreSQL 可达；不满足时本类
 * 以 {@link org.junit.jupiter.api.Assumptions} 跳过，计入 <b>NOT RUN</b>，
 * 禁把跳过当作通过（四码不互洗）。另需本机 MySQL 可达——
 * {@code PromptSeedInitializer} 是 {@code ApplicationRunner}，容器启动即执行，
 * 属幂等 UPSERT，实测「新增 0 条 / 跳过 8 条 / 失败 0 条」，不改写既有数据。
 * {@code app.ai.mode} 缺省 mock，不产生模型侧网络调用。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DisplayName("容器装配守卫：真实上下文可启动且 pgvector 属性完成绑定")
class D55ContextStartupTest {

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private PgVectorStoreProperties pgVectorStoreProperties;

    @BeforeAll
    static void requireLivePgCredential() {
        String pw = System.getenv("PG_VECTOR_PASSWORD");
        org.junit.jupiter.api.Assumptions.assumeTrue(pw != null && !pw.isBlank(),
                "本机未注入 PG_VECTOR_PASSWORD：容器装配守卫按 NOT RUN 处理，禁记为通过");
    }

    @Test
    @DisplayName("CS-1 ApplicationContext 装配完成（无未解析占位符、无 Bean 创建失败）")
    void contextLoads() {
        assertNotNull(environment, "环境未注入");
        assertNotNull(pgVectorStoreProperties, "属性类 Bean 未注册（@ConfigurationPropertiesScan 面）");
    }

    @Test
    @DisplayName("CS-2 属性 Bean 取自 app.pgvector 命名空间，且启动校验静默通过")
    void beanCarriesYamlValues() {
        assertFalse(pgVectorStoreProperties.getPassword().isBlank(),
                "口令为空说明 app.pgvector.password 未绑定成功（命名空间可能再次漂移）");
        assertEquals("192.168.200.153", pgVectorStoreProperties.getHost());
        assertEquals("d55_vector_store", pgVectorStoreProperties.getTable(),
                "D52 表名不得回退成 d51_vector_store");
        assertEquals("spring_ai", pgVectorStoreProperties.getDatabase());
        assertEquals(5432, pgVectorStoreProperties.getPort());
        assertEquals(5, pgVectorStoreProperties.getMaximumPoolSize());
        pgVectorStoreProperties.validate();   // 容器内等价校验，须静默通过
    }

    @Test
    @DisplayName("CS-3 两个命名空间在容器内均可解析，且 ticket 下无 pgvector 残串")
    void bothNamespacesResolveInContainer() {
        assertNotNull(environment.getProperty("app.pgvector.table"),
                "app.pgvector.table 容器内取不到");
        assertNotNull(environment.getProperty("app.ticket.draft.window-seconds"),
                "app.ticket.draft.window-seconds 容器内取不到");
        String window = environment.getProperty("app.ticket.draft.window-seconds");
        assertTrue(Long.parseLong(window) > 0L, "窗口秒数须为正，实取=" + window);
        assertNull(environment.getProperty("app.ticket.host"),
                "检测到 app.ticket.host，说明 pgvector 键又漂回 ticket 命名空间");
        assertNull(environment.getProperty("app.ticket.password"),
                "检测到 app.ticket.password，说明 pgvector 口令键仍漂在 ticket 下");
    }
}
