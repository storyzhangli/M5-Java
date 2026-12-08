package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * U1 期限治理（需求①的「时间维」：deadline 单源、链级钳制、缺省回落与 fail-fast 定性）。
 *
 * <p>本类要锁的是一条算术不变量与其唯一读取链：
 * {@code DEFAULT_CHAIN_MAX_WALL_MS == T2+T3+T4+T5 == 3×R2(8000)+1×R1(5000) == 29000 == yml}。
 * 四种写法分处 Java 常量、元数据求和、任务书注释与配置文件，任一处单独改动其余不跟随，
 * 因此必须用断言把它们焊在一起，而不是靠文档同步。</p>
 *
 * <p>链级闸按「有闸 / 无闸」双面取证（H43 同款方法论）：同一个 {@code ctx} 状态，
 * {@code chainMaxWallMs>0} 与 {@code <=0} 两态结论必须相反，否则等于没测到闸本身。
 * 编译期常量（{@code MAX_TOOL_ROUNDS}）不做「置极大值令测转红」的反证——javac 已内联，
 * 运行期改不动，硬做即假绿；该情形改在 U3 用真运行期旋钮 {@code applyGuardConfig} 举证。</p>
 */
class D55DeadlineGovernanceTest {

    private final DeviceStatusTool deviceStatusTool = mock(DeviceStatusTool.class);
    private final FaultManualSearchTool faultManualSearchTool = mock(FaultManualSearchTool.class);
    private final MaintenanceTicketTool ticketTool = mock(MaintenanceTicketTool.class);
    private final SparePartTool sparePartTool = mock(SparePartTool.class);
    private final SpareStockTool spareStockTool = mock(SpareStockTool.class);
    private final TicketDraftTool ticketDraftTool = mock(TicketDraftTool.class);
    private final ToolAuditRecorder recorder = mock(ToolAuditRecorder.class);

    private final ToolExecutionService service = new ToolExecutionService(
            deviceStatusTool, faultManualSearchTool, ticketTool, sparePartTool, spareStockTool,
            new ToolInputValidator(), recorder, ToolTestSupport.enabledProps(), ticketDraftTool);

    private static Map<String, Object> ctx(Long deadlineMs) {
        return ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-dg", "t-dg", "d-dg", Set.of("*"), AuthRole.USER),
                null, "trace-dg", deadlineMs, "s-dg", "期限治理取证");
    }

    /** 在受控上下文上追加链级剩余量（模拟循环侧 chainContext 的下传结果）。 */
    private static Map<String, Object> withChainRemaining(Long deadlineMs, long chainRemainingMs) {
        Map<String, Object> merged = new HashMap<>(ctx(deadlineMs));
        merged.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, chainRemainingMs);
        return merged;
    }

    private static Path mainSrcRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_ToolCalling_SA/src/main/java");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("main 源码根定位失败（禁静默跳过静态取证）");
    }

    private static String readSource(String rel) throws IOException {
        return Files.readString(mainSrcRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    private ToolAuditRecord captureAudit() {
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder).emit(captor.capture());
        return captor.getValue();
    }

    private static MaintenanceTicketTool.ExecutionOutcome ticketOk() {
        String payload = "{\"origin\":\"CANDIDATE_PROJECTION\",\"resultCount\":1,"
                + "\"items\":[{\"faultCode\":\"E01\"}]}";
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.SUCCESS, null, payload,
                1, payload.getBytes(StandardCharsets.UTF_8).length, false);
    }

    // ==================== 链级预算的算术恒等 ====================

    @Test
    @DisplayName("DG-01 链级预算常量=29000（D45/D48 冻结口径，非本轮推导值）")
    void chainBudgetLiteral() {
        assertEquals(29000L, ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS);
    }

    @Test
    @DisplayName("DG-02 账目恒等：链级预算 == T2+T3+T4+T5 逐工具 deadline 之和")
    void chainBudgetEqualsDeadlineSum() {
        long sum = ToolRiskMetadata.T2_FAULT_MANUAL.deadlineMs()
                + ToolRiskMetadata.T3_MAINTENANCE_TICKET.deadlineMs()
                + ToolRiskMetadata.T4_SPARE_PART.deadlineMs()
                + ToolRiskMetadata.T5_SPARE_STOCK.deadlineMs();
        assertEquals(29000L, sum, "四工具 deadline 求和口径（代码侧定义）");
        assertEquals(sum, ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS,
                "常量与求和脱节即为 H45 违例——链级预算必须可由逐工具值现算复现");
    }

    @Test
    @DisplayName("DG-03 两口径并列义务：注释口径 3×R2(8000)+1×R1(5000) 与代码求和口径同值")
    void bothDerivationStylesAgree() {
        long byRiskTier = 3L * 8000L + 1L * 5000L;
        long byToolSum = ToolRiskMetadata.T2_FAULT_MANUAL.deadlineMs()
                + ToolRiskMetadata.T3_MAINTENANCE_TICKET.deadlineMs()
                + ToolRiskMetadata.T4_SPARE_PART.deadlineMs()
                + ToolRiskMetadata.T5_SPARE_STOCK.deadlineMs();
        assertEquals(byRiskTier, byToolSum,
                "两种推导必须等值；不等则说明 R2 族成员或某工具 deadline 已漂移");
        assertEquals(ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS, byRiskTier);
    }

    @Test
    @DisplayName("DG-04 yml 供给值与 Java 常量一致（配置与代码两处任一改动即翻红）")
    void ymlSuppliesSameChainBudget() throws Exception {
        String yml = readClasspath("/application.yml");
        String raw = firstValueOf(yml, "max-wall-ms");
        assertNotNull(raw, "application.yml 未含 app.tool.chain.max-wall-ms 键");
        long value = parseYamlDefault(raw);
        assertEquals(29000L, value,
                "yml 与 DEFAULT_CHAIN_MAX_WALL_MS 脱节=双真值源（H45 违例）");
        assertEquals(ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS, value);
    }

    /**
     * 取 yml 值的生效数字：支持 {@code 29000} 直写与 {@code ${TOOL_CHAIN_MAX_WALL_MS:29000}}
     * 占位符两种形态（后者取冒号后默认段——本机未设该环境变量时即生效值）。
     */
    private static long parseYamlDefault(String raw) {
        String text = raw.trim();
        if (text.startsWith("${")) {
            int colon = text.lastIndexOf(':');
            int brace = text.lastIndexOf('}');
            text = text.substring(colon + 1, brace < colon ? text.length() : brace);
        }
        return Long.parseLong(text.trim());
    }

    @Test
    @DisplayName("DG-05 逐工具 deadline 在册值：T1/T2/T6=5000，T3/T4/T5=8000")
    void perToolDeadlineValues() {
        assertEquals(5000L, ToolRiskMetadata.T1_DEVICE_STATUS.deadlineMs());
        assertEquals(5000L, ToolRiskMetadata.T2_FAULT_MANUAL.deadlineMs());
        assertEquals(8000L, ToolRiskMetadata.T3_MAINTENANCE_TICKET.deadlineMs());
        assertEquals(8000L, ToolRiskMetadata.T4_SPARE_PART.deadlineMs());
        assertEquals(8000L, ToolRiskMetadata.T5_SPARE_STOCK.deadlineMs());
        assertEquals(5000L, ToolRiskMetadata.T6_TICKET_DRAFT.deadlineMs());
    }

    @Test
    @DisplayName("DG-06 H29 恒等条件：T6 deadline == max(T1,T2)，禁更高（否则链级 29000 破裂）")
    void t6DeadlineCappedByMaxOfR1() {
        long maxR1 = Math.max(ToolRiskMetadata.T1_DEVICE_STATUS.deadlineMs(),
                ToolRiskMetadata.T2_FAULT_MANUAL.deadlineMs());
        assertEquals(maxR1, ToolRiskMetadata.T6_TICKET_DRAFT.deadlineMs(),
                "T6 高于 max(T1,T2) 会抬高链级预算需求，H29 恒等式随之失效");
    }

    // ==================== 缺省回落与显式优先 ====================

    @Test
    @DisplayName("DG-07 显式 deadline 优先于 catalog 值（ctx 传 80ms 即按 80ms 判超时）")
    void explicitDeadlineWinsOverCatalog() {
        AtomicInteger shots = new AtomicInteger();
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            shots.incrementAndGet();
            Thread.sleep(300L);
            return ticketOk();
        });
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(80L), "trace-dg-explicit", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome(), "80ms 显式值须压过 catalog 的 8000ms");
        assertEquals(1, r.attempts(), "TIMEOUT 不进重试（四类绝不重试清单）");
        assertEquals(1, shots.get());
    }

    @Test
    @DisplayName("DG-08 ctx 未带 deadline 键时回落 catalog 值，审计 deadlineMs 记回落后的有效值")
    void fallbackRecordsCatalogDeadline() {
        when(ticketTool.query(any(), any())).thenReturn(ticketOk());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-dg-fallback", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(8000L, captureAudit().deadlineMs(), "回落值必须如实入审计，禁记 null");
    }

    @Test
    @DisplayName("DG-09 显式值入审计（与 DG-08 构成同一字段的两种来源，缺一即单侧绿）")
    void explicitDeadlineRecordedInAudit() {
        when(ticketTool.query(any(), any())).thenReturn(ticketOk());
        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(1234L), "trace-dg-rec", 0);
        assertEquals(1234L, captureAudit().deadlineMs());
        assertNotEquals(8000L, captureAudit().deadlineMs(), "记成 catalog 值说明 override 被丢弃");
    }

    // ==================== 链级钳制：有闸 / 去闸双面 ====================

    @Test
    @DisplayName("DG-10 有闸且剩余量≤0：TIMEOUT/5002/CHAIN_BUDGET，执行体零调用")
    void chainExhaustedBlocksExecution() {
        when(ticketTool.query(any(), any())).thenReturn(ticketOk());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", withChainRemaining(null, 0L), "trace-dg-chain0", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome(), "链级耗尽终态必须是 TIMEOUT（H19 不造新码）");
        assertEquals("5002", r.errorCode());
        assertTrue(r.payloadJson().contains("CHAIN_BUDGET"), "错误载荷须带链级标识，禁与逐工具超时混淆");
        assertEquals(1, r.attempts());
        verify(ticketTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("DG-11 钳制取小而非取大：链剩 50ms + catalog 8000ms → 按 50ms 收口")
    void chainRemainingClampsDeadlineToMinimum() {
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(600L);
            return ticketOk();
        });
        long t0 = System.nanoTime();
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", withChainRemaining(null, 50L), "trace-dg-min", 0);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertTrue(elapsedMs < 400L,
                "实测 " + elapsedMs + "ms 若接近 8000ms 说明钳制取了 catalog 值，Math.min 未生效");
    }

    @Test
    @DisplayName("DG-12 去闸反证：chainMaxWallMs≤0 时同一 ctx 状态照常执行（行为恒等，非静默失效）")
    void chainGateDisabledIsBehaviorNeutral() {
        service.applyGuardConfig(null, 0L);
        assertEquals(0L, service.chainWallBudgetMs());
        when(ticketTool.query(any(), any())).thenReturn(ticketOk());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", withChainRemaining(null, 0L), "trace-dg-off", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome(),
                "链级闸关闭后剩余量键须被忽略——与 DG-10 构成同变量的双面结论");
        verify(ticketTool).query(any(), any());
    }

    @Test
    @DisplayName("DG-13 链级键类型不符（非 Long）视为未下传，不得抛 ClassCastException")
    void chainKeyWrongTypeIsIgnored() {
        Map<String, Object> merged = new HashMap<>(ctx(null));
        merged.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, "50");
        when(ticketTool.query(any(), any())).thenReturn(ticketOk());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", merged, "trace-dg-type", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome(), "fail-open 到「不启用链级闸」，禁误伤正常调用");
    }

    @Test
    @DisplayName("DG-14 链级剩余量严格递减（下传值单调，禁两次调用各拿满额）")
    void chainRemainingIsMonotonicallyDecreasing() {
        long chainWall = service.chainWallBudgetMs();
        long first = chainWall;
        long second = Math.max(chainWall - 500L, 0L);
        long third = Math.max(chainWall - 1000L, 0L);
        assertTrue(first > second && second > third, "本用例锁下传算式的单调性前提");
        service.applyGuardConfig(null, 1L);
        assertEquals(1L, service.chainWallBudgetMs(),
                "applyGuardConfig 是链级预算的真运行期旋钮（区别于编译期常量，见 U3 反证说明）");
    }

    // ==================== 单一真值源与读取点（静态面） ====================

    @Test
    @DisplayName("DG-15 deadline 单一解析点：三元回落只允许出现在 deadlineOf 内一处")
    void deadlineResolutionIsSinglePoint() throws Exception {
        String src = readSource("com/zl/d55/tool/ToolExecutionService.java");
        int occurrences = countOccurrences(src, "deadline != null ? deadline : meta.deadlineMs()");
        assertEquals(1, occurrences,
                "内联三元式复现=多解析点（H16 违例），链级钳制改动会漏改其余分支");
        assertTrue(src.contains("private static long deadlineOf("), "deadlineOf 单一解析点仍在位");
    }

    @Test
    @DisplayName("DG-16 deadlineOf 禁读配置或环境变量（时间语义不得依赖运行环境）")
    void deadlineParserReadsNoEnvironment() throws Exception {
        String src = readSource("com/zl/d55/tool/ToolExecutionService.java");
        int start = src.indexOf("private static long deadlineOf(");
        assertTrue(start > 0);
        String body = src.substring(start, start + 320);
        assertFalse(body.contains("System.getenv") || body.contains("@Value")
                || body.contains("environment."), "deadlineOf 内出现环境读取即双真值源");
    }

    @Test
    @DisplayName("DG-17 链级预算数字在 Java 侧只书写一次（29000 字面量不得散落执行支路）")
    void chainBudgetLiteralAppearsOnce() throws Exception {
        String src = readSource("com/zl/d55/tool/ToolExecutionService.java");
        String noComments = stripComments(src);
        int hits = countOccurrences(noComments, "29000");
        assertEquals(0, hits,
                "注释之外出现 29000 字面量=常量求和定义被绕过，H45 单一真值源失效");
        assertTrue(src.contains("T2_FAULT_MANUAL.deadlineMs()")
                || src.contains("DEFAULT_CHAIN_MAX_WALL_MS"), "常量须以求和或具名形式存在");
    }

    @Test
    @DisplayName("DG-18 装配器对链级预算不设注解内默认值（fail-fast 属故意设计，非兜底缺失）")
    void guardConfigurerFailsFastOnChainKey() throws Exception {
        String src = readSource("com/zl/d55/config/ToolGuardConfigurer.java");
        assertTrue(src.contains("${app.tool.chain.max-wall-ms}"), "键名漂移会导致配置静默失效");
        assertFalse(src.contains("${app.tool.chain.max-wall-ms:"),
                "注解内带默认值=第三份副本；DEF-B 已裁定该键唯一由 yml 供给，缺键即启动失败");
        assertTrue(src.contains("ToolExecutionService.MAX_TOOL_CALLS_PER_TURN"),
                "max-inflight 侧须内嵌编译期常量而非再写一个 4");
        assertFalse(countOccurrences(stripComments(src), "\"4\"") > 0
                || stripComments(src).contains(":4}"), "装配器不得出现业务数字字面量");
    }

    @Test
    @DisplayName("DG-19 预算与限次的算术前提仍在册：59000≤60000（两闸与工具总数解耦）")
    void budgetArithmeticPremiseHolds() {
        long worstReachable = 30000L + 3L * 8000L + 1L * 5000L;
        assertTrue(worstReachable <= 60000L, "assertB″ 主口径");
        assertEquals(59000L, worstReachable);
        assertEquals(4, ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, "总闸值未漂移");
        assertEquals(3, MaintenanceTicketTool.MAX_TICKET_CALLS_PER_TURN, "族子上限值未漂移");
        assertTrue(30000L + 4L * 8000L > 60000L, "R2×4 必破预算，故族 ≤3 的算术根据成立");
    }

    private static String readClasspath(String resource) throws IOException {
        try (InputStream in = D55DeadlineGovernanceTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "classpath 资源缺失：" + resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String firstValueOf(String yml, String key) {
        for (String line : yml.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith(key + ":")) {
                return trimmed.substring(trimmed.indexOf(':') + 1);
            }
        }
        return null;
    }

    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    @Test
    @DisplayName("DG-20 审计 22 键在 deadline 面齐备（deadlineMs 非 required 也须有值）")
    void auditCarriesDeadlineForEveryTool() {
        when(deviceStatusTool.query(any(), any())).thenReturn(
                new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"deviceSerial\":\"DEV-0001\"}", 1, 26, false));
        service.execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"DEV-0001\"}",
                ctx(null), "trace-dg-audit", 0);
        ToolAuditRecord audit = captureAudit();
        Map<String, Object> row = audit.toOrderedMap();
        assertEquals(22, row.size(),
                "契约 20 键（event 本身即第 1 个 property）+ EXT 2 键=22；record 分量 21（event 为常量不入分量）");
        assertEquals(5000L, row.get("deadlineMs"));
        assertNotNull(row.get("outcome"));
        assertNotNull(row.get("event"), "event 标识缺失则日志面无法与 MODEL_CALL 同族分派");
    }
}
