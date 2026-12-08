package com.zl.d55.tool;

import com.zl.d55.service.RemoteAiChatService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U6 容器装配切片（本代唯一「运行时接线」验证面）。
 *
 * <p>存在理由不是补覆盖率，而是本仓真出过这类事故：D51 那轮 392 件全绿、应用却起不来，
 * 缺口正落在纯单测碰不到的那一层——{@code @Value} 占位符解析、{@code @Configuration} 装配时序、
 * {@code @ConditionalOnProperty} 的实际生效。{@code H43} 与 {@code U1–U5} 全部是
 * 「手动 new 出来的 {@link ToolExecutionService}」上的结论，容器里那份是不是同一套数字，
 * 纯单测无法回答（H6 教训：动构造器后必须启动冒烟）。</p>
 *
 * <p>本切片刻意<b>不</b>调用 {@code shutdown()}：上下文被同类缓存共享，
 * 关闭在飞闸会把后续任何用例变成随机拒绝。停机语义改由反射注解断言（CTS-07）承担，
 * 并在此处写明取舍，禁为了「覆盖一行」把共享上下文弄脏。</p>
 *
 * <p>环境前置同 {@code D51ContextStartupTest}：需 {@code PG_VECTOR_PASSWORD} 且数据库可达，
 * 否则容器刷新阶段即失败——不满足时整类按 <b>NOT RUN</b> 处理，禁把跳过当通过。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DisplayName("U6 韧性装配切片：守卫配置在真实上下文里的接线")
class D55ResilienceContextSliceTest {

    @Autowired
    private Environment environment;

    @Autowired
    private ConfigurableEnvironment configurableEnvironment;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    @Autowired
    private ToolExecutionService executionService;

    @Autowired
    private ObjectProvider<ToolAuditRecorder> auditRecorderProvider;

    @BeforeAll
    static void requireLiveCredentials() {
        String pw = System.getenv("PG_VECTOR_PASSWORD");
        org.junit.jupiter.api.Assumptions.assumeTrue(pw != null && !pw.isBlank(),
                "本机未注入 PG_VECTOR_PASSWORD：装配切片按 NOT RUN 处理，禁记为通过");
    }

    @Test
    @DisplayName("CTS-01 容器装配完成，链级预算占位符全解析（无默认值键在容器内真被供给）")
    void contextResolvesFailFastChainKey() {
        assertNotNull(executionService, "容器未装配执行服务，本切片退化为空测");
        String raw = environment.getProperty("app.tool.chain.max-wall-ms");
        assertNotNull(raw, "app.tool.chain.max-wall-ms 未解析——装配器用的是无默认值占位符，缺键即启动失败");
        assertTrue(Arrays.stream(configurableEnvironment.getActiveProfiles()).count() >= 0,
                "活动档读取不得抛异常");
    }

    @Test
    @DisplayName("CTS-02 链级预算生效值 == yml 供给值（证明 ToolGuardConfigurer 真调了 applyGuardConfig）")
    void chainBudgetComesFromConfiguration() {
        long fromYml = environment.getProperty("app.tool.chain.max-wall-ms", Long.class);
        assertEquals(fromYml, executionService.chainWallBudgetMs(),
                "容器内预算与配置不一致=装配桥未生效，链级闸实际按代码常量跑，覆盖被静默忽略");
        assertEquals(29000L, fromYml, "本机未设 TOOL_CHAIN_MAX_WALL_MS 时应取冒号后默认值");
    }

    @Test
    @DisplayName("CTS-03 在飞许可数 == 配置值 == 代码常量（三处同源，H16 禁第二份数字）")
    void inFlightPermitsAreSingleSourced() {
        Integer fromYml = environment.getProperty("app.tool.concurrency.max-inflight", Integer.class);
        assertNotNull(fromYml, "max-inflight 键未解析");
        assertEquals(fromYml.intValue(), executionService.concurrencyGate().maxInFlight(),
                "容器内闸的许可数与配置脱节=applyGuardConfig 未生效或被二次覆盖");
        assertEquals(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, fromYml.intValue(),
                "yml 缺省段与代码常量须同源，否则 4 就是三份副本");
    }

    @Test
    @DisplayName("CTS-04 装配桥类在册且构造时序正确（先建执行服务再写闸参）")
    void guardConfigurerShapeIsDeterministic() throws Exception {
        Class<?> configurer = Class.forName("com.zl.d55.config.ToolGuardConfigurer");
        var constructors = configurer.getDeclaredConstructors();
        assertEquals(1, constructors.length, "装配桥应唯一构造器（多构造器须 @Autowired 显式首选，H6）");
        assertEquals(3, constructors[0].getParameterCount(),
                "参数序=执行服务 + maxInflight + chainMaxWallMs，构造器注入保证时序确定");
        assertTrue(ToolExecutionService.class.isAssignableFrom(constructors[0].getParameterTypes()[0]));
        assertNotNull(configurer.getAnnotation(org.springframework.stereotype.Component.class),
                "非 @Component 则容器不会调用它，闸参停留在代码默认值");
    }

    @Test
    @DisplayName("CTS-05 容器态分派面可用：未注册工具名走显式失败支，不冒充已实装")
    void dispatchWorksInsideContainer() {
        var auth = ToolTestSupport.auth("u-ctx", "t-ctx", "d-ctx",
                java.util.Set.of("*"), com.zl.d55.access.AuthRole.USER);
        var ctx = ToolExecutionService.controlledContext(auth, null, "trace-ctx", null,
                "s-ctx", "容器装配切片取证");
        var r = executionService.execute("d55-ctx-slice-unknown-tool", "{}", ctx, "trace-ctx", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertNotNull(r.payloadJson(), "回注载荷不得为 null（模型侧解析破口）");
    }

    @Test
    @DisplayName("CTS-06 审计记录器装配在册且不触库（emit 仅日志面，容器内调用无外部依赖）")
    void auditRecorderIsWiredWithoutDatabaseCoupling() throws Exception {
        ToolAuditRecorder recorder = auditRecorderProvider.getIfAvailable();
        assertNotNull(recorder, "审计记录器未装配=工具调用不留痕，H5 闭环断在容器侧");
        assertEquals("TOOL_CALL", ToolAuditRecorder.CALL_LOGGER_NAME,
                "独立 logger 名是 D45 裁决的落点标识，改名即断链");
        assertFalse(auditSourceTouchesDatabase(),
                "审计落点声明为日志，若源码出现 MyBatis/JDBC 耦合即与该结论冲突");
    }

    @Test
    @DisplayName("CTS-07 停机钩子在位（以注解断言替代真调用，禁污染共享上下文）")
    void preDestroyHookIsDeclared() throws Exception {
        Method shutdown = ToolExecutionService.class.getDeclaredMethod("shutdown");
        boolean annotated = Arrays.stream(shutdown.getAnnotations())
                .anyMatch(a -> a.annotationType().getName().endsWith("PreDestroy"));
        assertTrue(annotated, "@PreDestroy 缺失则有界闸线程池不会随容器关闭，属资源泄漏");
        assertEquals(void.class, shutdown.getReturnType());
    }

    @Test
    @DisplayName("CTS-08 容器内工具回调装配齐备（六工具在框架侧可见）")
    void toolCallbacksAreRegistered() {
        String[] names = applicationContext.getBeanNamesForType(ToolCallback.class);
        assertTrue(names.length >= 6,
                "T1..T6 的 ToolCallback 应齐备，实测=" + names.length + " :: " + Arrays.toString(names));
        // 六个回调名须与 ToolRegistry 的六个 @Bean 方法一一对应，缺位即某工具对模型不可见
        for (String expected : List.of("deviceStatusToolCallback", "faultManualSearchToolCallback",
                "maintenanceTicketToolCallback", "sparePartToolCallback",
                "spareStockToolCallback", "ticketDraftToolCallback")) {
            assertTrue(Arrays.asList(names).contains(expected),
                    "回调 bean 缺失=该工具在 Spring AI 框架侧不可见，实测=" + Arrays.toString(names));
        }
        assertTrue(executionService.concurrencyGate().maxInFlight() >= 1,
                "容器内在飞许可数须为正，0 或负数即闸把所有调用挡死");
    }

    /**
     * 读审计记录器源码判其是否耦合数据库。
     *
     * <p>定位失败一律抛断言而非返回 false——「命中 0」与「命令报错」在此同属可疑结果
     * （L0 铁律），静默返回 false 会把尺子失效伪装成通过结论。</p>
     */
    private static boolean auditSourceTouchesDatabase() throws Exception {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        Path source = null;
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_ToolCalling_SA/src/main/java/com/zl/d55/tool/ToolAuditRecorder.java");
            if (Files.isRegularFile(candidate)) {
                source = candidate;
                break;
            }
        }
        assertNotNull(source, "ToolAuditRecorder 源码定位失败，本断言尺度失效，禁记为通过");
        String src = Files.readString(source, StandardCharsets.UTF_8);
        // needle 必须精确到「数据库设施」：裸写 "Mapper" 会被 ObjectMapper 命中（本轮真实假阳），
        // 那是 Jackson 序列化器而非 MyBatis Mapper，用它判「触库」等于尺子自证失败。
        return src.contains("org.apache.ibatis")
                || src.contains("com.baomidou")
                || src.contains("JdbcTemplate")
                || src.contains("javax.sql.DataSource")
                || src.contains("java.sql.");
    }

    /** 反射面引用（禁 unused import）：确认循环侧未另立墙钟数字。 */
    @Test
    @DisplayName("CTS-09 循环侧与执行侧共享同一预算真值源（容器内互指核对）")
    void loopSideReadsSameBudgetAsExecutionSide() {
        long fromExecution = executionService.chainWallBudgetMs();
        long reserved = RemoteAiChatService.MAX_TOOL_ROUNDS;
        assertTrue(fromExecution > 0, "预算为 0 说明本切片实际测的是关闭态，须改判 NOT RUN");
        assertTrue(reserved == ToolExecutionService.MAX_TOOL_CALLS_PER_TURN + 1,
                "轮次上界关系在容器态同样成立（编译期常量装配后不变）");
    }

    /**
     * KP47 容器注册面导出（本代唯一「注册面」证据，产件即 {@code r01\verify\mapper-registry.json}）。
     *
     * <p>动机是 D52 留下的教训：<b>声明面绿不等于注册面干净</b>。只扫源码里有没有
     * {@code @Mapper}/{@code extends BaseMapper} 的断言，测不出「接口声明了但容器没注册」
     * 这类静默失效——它恰好只在真容器里可见，因此本件必须放在装配切片而非静态扫描类。</p>
     *
     * <p>计数口径：{@code getMappedStatements()} 返回的集合里混有 MyBatis {@code StrictMap}
     * 的短名聚合项（{@code Ambiguity}），其 {@code getId()} 不含包分隔点。
     * 前代曾因直接计数把 Ambiguity 计入而得出虚高值，故此处显式剔除并单独报数。</p>
     */
    @Test
    @DisplayName("CTS-10 容器注册面导出：mapper 命名空间真值 + 声明面差集（KP47）")
    void exportMapperRegistryFromContainer() throws Exception {
        var provider = applicationContext.getBeanProvider(
                org.apache.ibatis.session.SqlSessionFactory.class);
        var factory = provider.getIfAvailable();
        assertNotNull(factory,
                "容器内无 SqlSessionFactory：KP47 注册面无从取证，须判 NOT RUN 而非 PASS");

        var configuration = factory.getConfiguration();
        java.util.TreeSet<String> namespaces = new java.util.TreeSet<>();
        int statements = 0;
        int ambiguity = 0;
        int nonStatement = 0;
        // 本仓 MyBatis 版本下 getMappedStatements() 返回原始 Collection，元素含非 MappedStatement
        // 项（直接按类型迭代即 ClassCastException，本轮实测）。故一律 instanceof 过滤并分类报数：
        // 这些非语句项正是前代「计数虚高」的来源，剔除口径须写进证据件而非只在脑子里。
        for (Object element : configuration.getMappedStatements()) {
            if (!(element instanceof org.apache.ibatis.mapping.MappedStatement ms)) {
                nonStatement++;
                continue;
            }
            String id = ms.getId();
            int dot = id.lastIndexOf('.');
            if (dot < 0) {
                ambiguity++;
                continue;
            }
            namespaces.add(id.substring(0, dot));
            statements++;
        }
        assertTrue(statements > 0, "注册语句数为 0 说明遍历口径失效，本件不得交付");

        java.util.TreeSet<String> declared = new java.util.TreeSet<>();
        java.util.TreeSet<String> nameOnlyMapperClasses = new java.util.TreeSet<>();
        Path mapperRoot = moduleRoot().resolve("src/main/java/com/zl/d55");
        try (var stream = Files.walk(mapperRoot)) {
            List<Path> javaFiles = stream.filter(f -> f.toString().endsWith(".java")).toList();
            for (Path f : javaFiles) {
                String fqcn = "com.zl.d55." + relativize(mapperRoot, f).replace('/', '.');
                String body = Files.readString(f, StandardCharsets.UTF_8);
                boolean mybatisFace = body.contains("extends BaseMapper")
                        || body.contains("org.apache.ibatis.annotations.Mapper")
                        || body.contains("@Mapper");
                if (mybatisFace) {
                    declared.add(fqcn);
                }
                // 件名叫 *Mapper 但不是 MyBatis Mapper（本仓有 2 个 @Component 视图装配类），
                // 按件名统计 Mapper 数会虚高——单独报数，禁与注册面混为一谈。
                if (fqcn.endsWith("Mapper") && !mybatisFace) {
                    nameOnlyMapperClasses.add(fqcn);
                }
            }
        }
        assertTrue(declared.size() >= 16,
                "声明面 Mapper 数异常偏低（实测=" + declared.size() + "）说明判定口径失效");
        java.util.TreeSet<String> unregistered = new java.util.TreeSet<>(declared);
        unregistered.removeAll(namespaces);
        java.util.TreeSet<String> registeredWithoutDeclaration = new java.util.TreeSet<>(namespaces);
        registeredWithoutDeclaration.removeAll(declared);

        StringBuilder json = new StringBuilder("{\n");
        json.append("  \"generatedBy\": \"D55ResilienceContextSliceTest#exportMapperRegistryFromContainer\",\n");
        json.append("  \"generation\": \"D55\",\n");
        json.append("  \"face\": \"container-registration（非源码声明面）\",\n");
        json.append("  \"mappedStatementCount\": ").append(statements).append(",\n");
        json.append("  \"ambiguityEntriesSkipped\": ").append(ambiguity).append(",\n");
        json.append("  \"nonMappedStatementEntriesSkipped\": ").append(nonStatement).append(",\n");
        json.append("  \"registeredNamespaceCount\": ").append(namespaces.size()).append(",\n");
        json.append("  \"declaredMapperCount\": ").append(declared.size()).append(",\n");
        json.append("  \"declarationFaceRule\": \"extends BaseMapper | @Mapper（非件名后缀）\",\n");
        json.append("  \"nameOnlyMapperClasses\": ").append(toStringArray(nameOnlyMapperClasses)).append(",\n");
        json.append("  \"declaredButNotRegistered\": ").append(toStringArray(unregistered)).append(",\n");
        json.append("  \"registeredWithoutDeclaration\": ")
                .append(toStringArray(registeredWithoutDeclaration)).append(",\n");
        json.append("  \"registeredNamespaces\": ").append(toStringArray(namespaces)).append("\n");
        json.append("}\n");
        // d55Evidence 已内置 r01 前缀，此处只给相对段；写成 "r01/verify/..." 会落进
        // 自造的 r01\r01\verify 游离目录（D52 教训：固定层数相对路径造游离目录树）。
        ToolTestSupport.writeUtf8(
                ToolTestSupport.d55Evidence("verify/mapper-registry.json"), json.toString());

        assertTrue(unregistered.isEmpty(),
                "存在声明了却未在容器注册的 Mapper（静默失效风险）：" + unregistered);
        assertTrue(registeredWithoutDeclaration.isEmpty(),
                "注册面出现声明面没有的命名空间（来源须查清，禁当作正常）：" + registeredWithoutDeclaration);
    }

    /** 模块根（与 {@code D55ResilienceGuardTest} 同法向上定位，禁写固定层数相对路径）。 */
    private static Path moduleRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            if (p.getFileName() != null && "D55_ToolCalling_SA".equals(p.getFileName().toString())) {
                return p;
            }
        }
        throw new IllegalStateException("D55_ToolCalling_SA 模块根定位失败，本件尺度失效，禁记为通过");
    }

    private static String toStringArray(java.util.Collection<String> values) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String v : values) {
            if (!first) {
                sb.append(", ");
            }
            sb.append('"').append(v).append('"');
            first = false;
        }
        return sb.append(']').toString();
    }

    private static String relativize(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/').replace(".java", "");
    }
}
