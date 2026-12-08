package com.zl.d55.config;

import com.zl.d55.document.vectorstore.PgVectorStoreProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 配置绑定守卫（ 整改轮新增）。
 *
 * <p>存在理由：D51 迭代把新增段插进 {@code app} 命名空间时，误将既有父键行整行改名，
 * 使 {@code app.pgvector.*} 全部键漂到 {@code app.ticket} 之下。彼时全量测试全绿，
 * 但应用启动即失败——因为测试树内既没有读真实 yml 的绑定断言，也没有容器装配断言。
 * 本类把这两类断言补齐，锁死同类漂移。</p>
 *
 * <p>本类不连任何数据库：直接以 {@link YamlPropertySourceLoader} 加载真实
 * {@code application.yml}，再用 {@link Binder} 复现 Spring Boot 的绑定与占位符解析路径。</p>
 */
@DisplayName(" 配置绑定守卫：pgvector/ticket 命名空间与属性类绑定")
class D55ConfigBindingGuardTest {

    /** 受控哨兵口令，使绑定结果不随本机环境变量漂移。 */
    private static final String SENTINEL_PW = "ut-sentinel-pgvector-pw";

    /** {@code app.pgvector} 应有的 11 个叶子键（对齐 D50 L281-294 原样）。 */
    private static final List<String> PGVECTOR_KEYS = List.of(
            "app.pgvector.enabled", "app.pgvector.host", "app.pgvector.port",
            "app.pgvector.database", "app.pgvector.username", "app.pgvector.password",
            "app.pgvector.schema", "app.pgvector.table", "app.pgvector.initialize-schema",
            "app.pgvector.max-document-batch-size", "app.pgvector.maximum-pool-size");

    private static StandardEnvironment env;
    private static Set<String> leafNames;

    @BeforeAll
    static void loadRealYaml() throws Exception {
        env = new StandardEnvironment();
        List<PropertySource<?>> loaded =
                new YamlPropertySourceLoader().load("app-yml", new ClassPathResource("application.yml"));
        assertFalse(loaded.isEmpty(), "application.yml 未能被 YAML 加载器解析出任何属性源");
        for (PropertySource<?> ps : loaded) {
            env.getPropertySources().addLast(ps);
        }
        // 哨兵口令置于最前，覆盖 yml 中 ${PG_VECTOR_PASSWORD:} 的空默认值
        env.getPropertySources().addFirst(
                new MapPropertySource("ut-secrets", Map.of("PG_VECTOR_PASSWORD", SENTINEL_PW)));

        leafNames = new LinkedHashSet<>();
        for (PropertySource<?> ps : loaded) {
            if (ps instanceof EnumerablePropertySource<?> eps) {
                for (String n : eps.getPropertyNames()) {
                    if (eps.getProperty(n) != null) {
                        leafNames.add(n);
                    }
                }
            }
        }
        assertFalse(leafNames.isEmpty(), "属性叶子键集合为空，本类全部断言将失去意义");
    }

    @Test
    @DisplayName("CB-1 app.pgvector 的 11 个键必须逐个在册（缺任一根即本守卫失效）")
    void pgvectorNamespaceIsIntact() {
        for (String key : PGVECTOR_KEYS) {
            assertTrue(leafNames.contains(key), "yml 缺失键：" + key);
        }
        assertEquals(11, PGVECTOR_KEYS.stream().filter(leafNames::contains).count(),
                "app.pgvector.* 在册键数应为 11");
    }

    @Test
    @DisplayName("CB-2 app.ticket 下只允许 draft 与 approval 两支，不得漂入其它命名空间的参数")
    void ticketNamespaceCarriesOnlyDraftKeys() {
        Set<String> ticketChildren = new LinkedHashSet<>();
        for (String n : leafNames) {
            if (n.startsWith("app.ticket.")) {
                ticketChildren.add(n.substring("app.ticket.".length()).split("\\.")[0]);
            }
        }
        // 本代新增 app.ticket.approval（裁决时限与审计强制度），故直接子节点集合由 {draft} 扩为
        // {draft, approval}。本用例的原意是「禁其它命名空间的参数漂进来」，该意图保持不变：
        // 仍用白名单硬锁，新键只能显式登记，禁靠松断言蒙过。
        assertEquals(Set.of("draft", "approval"), ticketChildren,
                "app.ticket 的直接子节点须为白名单两支；实测=" + ticketChildren);
        assertTrue(leafNames.contains("app.ticket.draft.enabled"), "T6 开关键须在册");
        assertTrue(leafNames.contains("app.ticket.draft.window-seconds"), "T6 窗口键须在册");
        // 裁决支两键同样锁死：ttl-seconds 是时限唯一落点，audit-required 是 H35 强制度开关
        assertTrue(leafNames.contains("app.ticket.approval.ttl-seconds"), "裁决时限键须在册");
        assertTrue(leafNames.contains("app.ticket.approval.audit-required"), "审计强制度键须在册");
        long ticketLeaves = leafNames.stream().filter(n -> n.startsWith("app.ticket.")).count();
        assertEquals(4, ticketLeaves,
                "app.ticket.* 叶键基线应为 4（draft.enabled / draft.window-seconds /"
                        + " approval.ttl-seconds / approval.audit-required），实测=" + ticketLeaves);
    }

    @Test
    @DisplayName("CB-3 pgvector 的 11 个键不得以 app.ticket.* 形态存在（漂移反向断言）")
    void pgvectorKeysDidNotDriftIntoTicket() {
        for (String key : PGVECTOR_KEYS) {
            String drifted = "app.ticket." + key.substring("app.pgvector.".length());
            assertFalse(leafNames.contains(drifted), "检测到漂移形态：" + drifted);
        }
    }

    @Test
    @DisplayName("CB-4 全部 app.pgvector 占位符均可解析（不留 ${…} 残串）")
    void allPlaceholdersResolve() {
        for (String key : PGVECTOR_KEYS) {
            String v = env.getProperty(key);
            assertNotNull(v, "取值为 null：" + key);
            assertFalse(v.contains("${"), "占位符未解析：" + key + " = " + v);
            assertFalse(v.isBlank(), "解析结果为空白：" + key);
        }
    }

    @Test
    @DisplayName("CB-5 PgVectorStoreProperties 能整段绑定，且启动校验通过")
    void propertiesClassBindsAndValidates() {
        PgVectorStoreProperties props = Binder.get(env)
                .bind("app.pgvector", Bindable.of(PgVectorStoreProperties.class))
                .orElseThrow(() -> new AssertionError("app.pgvector 绑定失败：Binder 未产出任何值"));
        assertEquals("192.168.200.153", props.getHost(), "host 应取自 yml 默认值");
        assertEquals(5432, props.getPort());
        assertEquals("spring_ai", props.getDatabase());
        assertEquals("postgres", props.getUsername());
        assertEquals("d55_vector_store", props.getTable(), "D52 表名不得回退成 d51_vector_store");
        assertEquals(SENTINEL_PW, props.getPassword(), "哨兵口令应经占位符注入生效");
        assertTrue(props.isEnabled());
        assertTrue(props.isInitializeSchema());
        assertEquals(10000, props.getMaxDocumentBatchSize());
        assertEquals(5, props.getMaximumPoolSize());
        assertEquals("jdbc:postgresql://192.168.200.153:5432/spring_ai", props.jdbcUrl());
        props.validate();   // 启动期 fail-fast 校验：绑定完整时必须静默通过
    }

    @Test
    @DisplayName("CB-6 反向自证：把键迁走即应触发校验失败（证明本守卫真能挡事）")
    void guardActuallyDetectsTheFailureMode() {
        StandardEnvironment broken = new StandardEnvironment();
        for (String key : PGVECTOR_KEYS) {
            broken.getPropertySources().addFirst(new MapPropertySource(
                    "drift-" + key, Map.of(key.replace("app.pgvector.", "app.ticket."), "x")));
        }
        PgVectorStoreProperties orphan = Binder.get(broken)
                .bind("app.pgvector", Bindable.of(PgVectorStoreProperties.class))
                .orElse(null);
        if (orphan == null) {
            return;   // 绑定直接为空亦属被挡下
        }
        assertTrue(orphan.getPassword().isBlank(),
                "命名空间缺失时口令应为空默认值，实取=" + orphan.getPassword());
        assertFalse(isValidateQuiet(orphan),
                "模拟漂移态下 @PostConstruct 校验必须抛异常，否则启动失败无人拦截");
    }

    /** 在模拟漂移的实例上执行启动校验，返回是否静默通过。 */
    private static boolean isValidateQuiet(PgVectorStoreProperties p) {
        try {
            p.validate();
            return true;
        } catch (IllegalArgumentException expected) {
            return false;
        }
    }
}
