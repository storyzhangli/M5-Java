package com.zl.d55.approval;

import com.zl.d55.access.AccessPolicyService;
import com.zl.d55.controller.TicketApprovalController;
import com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.ConfigurableEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U6 容器装配切片（KP31，需求①的运行时面）。
 *
 * <p>存在理由不是补覆盖率，而是本仓出过一次同类事故：上一代迭代后 392 件全绿，
 * 应用却启不起来——缺口正落在纯单测碰不到的那一层：真实 {@code ApplicationContext} 装配。
 * 属性类的启动期校验、MyBatis 的语句注册、{@code @ConditionalOnProperty} 的实际生效，
 * 都只在容器内暴露。</p>
 *
 * <p>本类刻意以 {@code app.access.enabled=true} 启容器：这是审批端点可用的<b>前置条件</b>。
 * 缺省配置下策略 Bean 不存在，端点走 fail-closed 恒拒绝（见 U5 GR-05）。
 * 若不显式打开，本切片只会测到「全被拒」，等于把装配验证写空。</p>
 *
 * <p>环境前置同 {@code D51ContextStartupTest}：需 {@code PG_VECTOR_PASSWORD} 且
 * PostgreSQL/MySQL 可达，否则容器刷新阶段即失败；不满足时整类记 <b>NOT RUN</b>，
 * 禁把跳过当通过。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"app.access.enabled=true"})
@DisplayName("U6 裁决装配切片：Bean、语句注册与启用前置条件")
class D55ApprovalContextSliceTest {

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private TicketApprovalProperties ticketApprovalProperties;

    @Autowired
    private TicketApprovalService ticketApprovalService;

    @Autowired
    private TicketApprovalController ticketApprovalController;

    @Autowired
    private OneTicketApprovalAuditMapper approvalAuditMapper;

    @Autowired
    private SqlSessionFactory sqlSessionFactory;

    @Autowired
    private ObjectProvider<AccessPolicyService> accessPolicyProvider;

    @BeforeAll
    static void requireLiveCredentials() {
        String pw = System.getenv("PG_VECTOR_PASSWORD");
        org.junit.jupiter.api.Assumptions.assumeTrue(pw != null && !pw.isBlank(),
                "本机未注入 PG_VECTOR_PASSWORD：装配切片按 NOT RUN 处理，禁记为通过");
    }

    // ================= Bean 面 =================

    @Test
    @DisplayName("CS-01 打开权限开关后容器装配完成（占位符全解析、无 Bean 创建失败）")
    void contextLoadsWithAccessEnabled() {
        assertNotNull(environment, "环境未注入");
        assertEquals("true", environment.getProperty("app.access.enabled"),
                "开关未生效说明 properties 覆盖未落地，本切片会退化成空测");
    }

    @Test
    @DisplayName("CS-02 策略 Bean 在开关打开时确实存在（fail-closed 不会误伤已启用态）")
    void policyBeanPresentWhenEnabled() {
        assertNotNull(accessPolicyProvider.getIfAvailable(),
                "开关为 true 时策略 Bean 须存在，否则审批端点在真实部署里恒拒绝");
    }

    @Test
    @DisplayName("CS-03 服务、控制器、属性、审计 Mapper 四 Bean 全部注册")
    void approvalSurfaceBeansRegistered() {
        assertNotNull(ticketApprovalService, "裁决服务未装配");
        assertNotNull(ticketApprovalController, "裁决控制器未装配");
        assertNotNull(ticketApprovalProperties, "裁决属性类未装配（@ConfigurationPropertiesScan 面）");
        assertNotNull(approvalAuditMapper, "审计 Mapper 未装配（MyBatis 扫描未覆盖 one.draft.mapper）");
    }

    @Test
    @DisplayName("CS-04 控制器持有的服务与上下文单例同实例，且带事务代理")
    void controllerHoldsTheContainerSingleton() throws Exception {
        java.lang.reflect.Field f = TicketApprovalController.class.getDeclaredField("approvalService");
        f.setAccessible(true);
        Object held = f.get(ticketApprovalController);
        String heldClass = held == null ? "null" : held.getClass().getName();
        String beanClass = ticketApprovalService.getClass().getName();

        // 控制器若自身被代理，直接反射其字段会读到代理壳上的空字段，须回落到真实目标实例
        Object effective = held;
        if (effective == null) {
            org.springframework.aop.framework.Advised advised = null;
            if (ticketApprovalController instanceof org.springframework.aop.framework.Advised adv) {
                advised = adv;
            }
            assertNotNull(advised,
                    "控制器字段为 null 且控制器不是代理对象，装配形状异常；heldClass=" + heldClass);
            Object target = advised.getTargetSource().getTarget();
            java.lang.reflect.Field g = TicketApprovalController.class.getDeclaredField("approvalService");
            g.setAccessible(true);
            effective = g.get(target);
        }

        assertNotNull(effective, "控制器未持有裁决服务实例");
        assertTrue(effective instanceof TicketApprovalService,
                "控制器持有物不是裁决服务，实测=" + effective.getClass().getName());

        // 事务代理是本代的关键装配事实：服务上有 @Transactional，
        // 若注入到控制器的不是代理，则「审计失败回滚业务」这条不变量在运行时静默失效
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(effective)
                        || org.springframework.aop.support.AopUtils.isAopProxy(ticketApprovalService),
                "裁决服务未经代理，@Transactional 不会生效；beanClass=" + beanClass);

        assertTrue(effective == ticketApprovalService,
                "控制器注入实例与上下文单例须同一引用；held=" + heldClass + " bean=" + beanClass);
    }

    // ================= 配置绑定面 =================

    @Test
    @DisplayName("CS-05 ttl-seconds 由 app.ticket.approval 命名空间绑定到真实值")
    void ttlBoundFromYamlNamespace() {
        Integer raw = environment.getProperty("app.ticket.approval.ttl-seconds", Integer.class);
        assertNotNull(raw, "命名空间键未解析，说明 yml 缩进或键名不符");
        assertEquals(86_400, raw);
        assertEquals(86_400L, ticketApprovalProperties.getTtlSeconds(),
                "属性类取值与环境取值须一致");
    }

    @Test
    @DisplayName("CS-06 审计强制度绑定为真（缺省关断等于需求②失去依据）")
    void auditRequiredBoundTrue() {
        Boolean raw = environment.getProperty("app.ticket.approval.audit-required", Boolean.class);
        assertNotNull(raw);
        assertTrue(raw, "audit-required 须为 true，否则受理无据");
        assertTrue(ticketApprovalProperties.isAuditRequired());
    }

    @Test
    @DisplayName("CS-07 数字唯一落点在配置文件，源码零硬编码字面量")
    void ttlHasNoHardcodedLiteral() throws IOException {
        Path src = locate("src/main/java/com/zl/d55/approval/TicketApprovalService.java");
        String body = Files.readString(src, StandardCharsets.UTF_8);
        assertFalse(body.contains("86400") || body.contains("86_400"),
                "服务层禁出现 TTL 字面量，时限须由配置供");

        Path propsSrc = locate("src/main/java/com/zl/d55/approval/TicketApprovalProperties.java");
        String propsBody = Files.readString(propsSrc, StandardCharsets.UTF_8);
        assertFalse(propsBody.contains("86400") || propsBody.contains("86_400"),
                "属性类字段禁带数字初值，否则缺键时静默取默认值，fail-fast 落空");
    }

    // ================= MyBatis 语句注册面（纯单测证不了） =================

    @Test
    @DisplayName("CS-08 CAS 语句已注册且 id 可寻址")
    void casStatementRegistered() {
        String id = "com.zl.d55.one.draft.mapper.OneTicketDraftMapper.compareAndSetStatus";
        assertTrue(sqlSessionFactory.getConfiguration().hasStatement(id),
                "CAS 语句未注册，运行时会以 BindingException 起不来：" + id);
    }

    @Test
    @DisplayName("CS-09 本代新增四条语句全部注册，一条不缺")
    void allNewStatementsRegistered() {
        List<String> ids = List.of(
                "com.zl.d55.one.draft.mapper.OneTicketDraftMapper.selectByDraftId",
                "com.zl.d55.one.draft.mapper.OneTicketDraftMapper.compareAndSetStatus",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.listByDraftId",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.countByDraftAndAction",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.countByDraftAndResult",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.countByActor",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.countAllRows",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.countDeniedByReason",
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.insert");
        for (String id : ids) {
            assertTrue(sqlSessionFactory.getConfiguration().hasStatement(id), "语句未注册: " + id);
        }
    }

    /**
     * 安全取指定 Mapper 前缀下的真实语句集合。
     *
     * <p>MyBatis 的 {@code getMappedStatements()} 会混入 {@code StrictMap.Ambiguity}
     * 占位项（它实现了同名接口但并非 {@code org.apache.ibatis.mapping.MappedStatement} 类），
     * 直接强转抛 ClassCastException。用 instanceof 模式绑定收集，非目标类型自动跳过。</p>
     *
     * <p><b>统计口径：按语句 id 去重。</b>语句表以「全限定名 + 短名」双键登记，
     * 同一逻辑语句在 {@code values()} 里可出现两次；不去重会把「CAS 唯一写路径」
     * 误读成两条。本轮实测即因此得到 UPDATE 全集含重复项，
     * 故此处统一去重后再交给各用例计数。</p>
     */
    private List<org.apache.ibatis.mapping.MappedStatement> statementsUnder(String prefix) {
        Map<String, org.apache.ibatis.mapping.MappedStatement> byId = new java.util.LinkedHashMap<>();
        for (Object o : sqlSessionFactory.getConfiguration().getMappedStatements()) {
            if (o instanceof org.apache.ibatis.mapping.MappedStatement ms
                    && ms.getId().startsWith(prefix)) {
                byId.putIfAbsent(ms.getId(), ms);
            }
        }
        return List.copyOf(byId.values());
    }

    @Test
    @DisplayName("CS-10 审计面运行时注册面：写语句恰 1 条且为 INSERT，零改删（按构造成立）")
    void auditSurfaceAppendOnlyAtRuntime() {
        List<org.apache.ibatis.mapping.MappedStatement> mine = statementsUnder(
                "com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper.");
        assertFalse(mine.isEmpty(), "审计语句一条都没注册，本用例将空转成假绿");

        long inserts = mine.stream()
                .filter(m -> m.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.INSERT)
                .count();
        long updates = mine.stream()
                .filter(m -> m.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.UPDATE)
                .count();
        long deletes = mine.stream()
                .filter(m -> m.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.DELETE)
                .count();

        assertEquals(1, inserts, "审计写面须恰 1 条插入，实测=" + inserts);
        assertEquals(0, updates, "审计面禁更新，实测=" + updates);
        assertEquals(0, deletes, "审计面禁删除，实测=" + deletes);
        // 反证本用例不是空转：只读语句须在册
        assertTrue(mine.size() >= 5, "只读聚合语句须在册，实测总数=" + mine.size());
    }

    @Test
    @DisplayName("CS-11 草稿表本代写路径唯一；继承面宽于此，故另锁服务侧引用面")
    void draftCasIsTheOnlyOwnWrite() {
        List<org.apache.ibatis.mapping.MappedStatement> mine = statementsUnder(
                "com.zl.d55.one.draft.mapper.OneTicketDraftMapper.");
        assertFalse(mine.isEmpty(), "草稿语句未注册，本用例将空转成假绿");

        List<String> updates = mine.stream()
                .filter(m -> m.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.UPDATE)
                .map(org.apache.ibatis.mapping.MappedStatement::getId)
                .toList();
        long own = updates.stream().filter(id -> id.endsWith(".compareAndSetStatus")).count();
        assertEquals(1, own, "本代自研的 CAS 写路径须恰 1 条，实测 UPDATE 全集=" + updates);

        // 继承 BaseMapper 使草稿表另有若干无条件写语句（前代建单路径依赖其 insert，
        // 本轮不收窄该继承面）。真正需要锁的是「裁决服务不使用它们」，故锁引用面。
        String svc = readMain("src/main/java/com/zl/d55/approval/TicketApprovalService.java");
        for (String forbidden : List.of("draftMapper.updateById", "draftMapper.update(",
                "draftMapper.deleteById", "draftMapper.delete(", "draftMapper.insert")) {
            assertFalse(svc.contains(forbidden),
                    "裁决服务禁调用草稿表的非 CAS 写面：" + forbidden
                            + "（继承面在册 " + updates.size() + " 条 UPDATE，须靠引用面封住）");
        }
        assertTrue(svc.contains("draftMapper.compareAndSetStatus"),
                "裁决服务须经 CAS 唯一写路径流转，否则本用例只锁了个空集");
    }

    private static String readMain(String relative) {
        try {
            return Files.readString(locate(relative),
                    StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("源码读取失败，禁以空内容冒充扫描结果: " + relative, ex);
        }
    }

    // ================= 启用前置条件（fail-closed 的另一侧） =================

    @Test
    @DisplayName("CS-12 策略类按开关注入且配置缺省关断——启用前置是真实部署条件，非口头约定")
    void accessPolicyIsConditionalAndDefaultOff() throws IOException {
        org.springframework.boot.autoconfigure.condition.ConditionalOnProperty ann =
                AccessPolicyService.class.getAnnotation(
                        org.springframework.boot.autoconfigure.condition.ConditionalOnProperty.class);
        assertNotNull(ann, "策略类须带条件装配注解，否则 fail-closed 的成立前提不成立");
        assertEquals("app.access", ann.prefix());
        assertEquals("enabled", ann.name()[0]);
        assertEquals("true", ann.havingValue());

        // 关断侧只能靠配置原文取证（本切片已把开关覆盖成 true）：
        // 缺省值确为 false，故未显式打开时 Bean 不存在，端点走 CONTEXT_MISSING 恒拒绝
        String yml = Files.readString(locate("src/main/resources/application.yml"), StandardCharsets.UTF_8);
        int at = yml.indexOf("\n  access:");
        assertTrue(at > 0, "yml 内未定位到 app.access 段");
        String block = yml.substring(at, Math.min(yml.length(), at + 600));
        assertTrue(block.contains("${ACCESS_ENABLED:false}"),
                "开关缺省须为 false，实测片段=" + block.substring(0, Math.min(200, block.length())));
    }

    // ================= 辅助 =================

    private static Path locate(String relative) {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("源码定位失败，禁以空内容冒充扫描结果: " + relative);
    }
}
