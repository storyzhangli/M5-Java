package com.zl.d55.tool;

import com.zl.d55.tool.meta.ToolDescriptor;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D50 R01 DoD-4/DoD-3 收敛守卫：把「五路样板归一」与「H16 三处同源」从人工复核升级为机器锁定。
 *
 * <p>动机（缺陷扫描实测）：本代之前<b>没有任何测试引用 {@code ToolOutcome.values()}</b>，
 * 交接档案所称「{@code ToolOutcome} 恒 7 值」是无锁不变量——一旦有人追加第 8 个终态，
 * 全量 310 用例仍会全绿。同理，DoD-4 的三项硬指标（唯一超时捕获位、唯一 deadline 三元式、
 * 无 {@code volatile Schema}）若只靠一次性 grep 留痕，下次重构即可无声回退。
 * 本类即这些结论的常驻断言。
 *
 * <p>源码文本断言沿用本仓既有手法（{@code D51SchemaDescriptorGuardTest} 等 12 个测试类同型）：
 * surefire 工作目录为模块根，故相对路径 {@code src/main/java/...} 稳定可解析。
 * 计数一律先剥离块注释与行注释，避免把 javadoc 里提到的 {@code catch (TimeoutException)}
 * 字样误计为代码位点（本代实测：注记 1 处 + 代码 1 处 = 文本 2 处，不剥离即假阳性）。
 */
class D55ConvergenceGuardTest {

    private static final String EXEC_SERVICE = "com/zl/d55/tool/ToolExecutionService.java";

    /** 读主源码并剥离块注释/行注释，返回「仅代码」文本。 */
    private static String codeOnly(String relativePath) throws Exception {
        Path p = Path.of("src/main/java", relativePath).normalize();
        assertTrue(Files.exists(p), "主源码不可解析，工作目录应为模块根：" + p.toAbsolutePath());
        String raw = Files.readString(p, StandardCharsets.UTF_8);
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        return noBlock.replaceAll("(?m)^\\s*//.*$", " ");
    }

    /** 统计正则在「仅代码」文本中的出现次数（按 Matches 而非行数）。 */
    private static int count(String haystack, String regex) {
        Matcher m = Pattern.compile(regex).matcher(haystack);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    // ---------------- 终态封闭性（原先完全无锁） ----------------

    /**
     * D-01：{@code ToolOutcome} 封闭 7 值且位序固定。
     *
     * <p>位序被审计与权限矩阵按 ordinal 依赖（H4：禁扩值、禁重排），故同时断言数量与顺序。
     */
    @Test
    void d01_toolOutcomeIsClosedAtExactlySevenValues() {
        List<String> actual = new ArrayList<>();
        for (ToolOutcome o : ToolOutcome.values()) {
            actual.add(o.name());
        }
        assertEquals(7, actual.size(),
                "H4：ToolOutcome 必须恒 7 值，扩值属 L1 硬熔断须用户授权；实测=" + actual);
        assertEquals(List.of("SUCCESS", "EMPTY", "DENIED", "TIMEOUT", "INVALID_ARGS", "BACKEND_FAIL", "DISABLED"),
                actual, "H4：终态位序不得重排（审计与权限矩阵按序消费）");
    }

    /**
     * D-02：每个终态名可 {@code valueOf} 往返，且 {@code DISABLED} 仍在册。
     *
     * <p>扫描教训：正则 {@code ^\s{4}([A-Z][A-Z_0-9]+)\s*(?:\(|,|;)} 会漏掉<b>末位无分隔符</b>
     * 的常量（后跟类体右括号），曾把 7 值误判 6 值。故此处用运行时枚举而非文本正则作权威判定。
     */
    @Test
    void d02_everyOutcomeNameRoundTripsIncludingLastConstant() {
        for (ToolOutcome o : ToolOutcome.values()) {
            assertSame2(o, ToolOutcome.valueOf(o.name()), "枚举名往返必须恒等");
        }
        assertNotNull(ToolOutcome.DISABLED, "末位常量 DISABLED 不得在收敛中被吞掉（3 个测试类引用它）");
    }

    private static void assertSame2(Object expected, Object actual, String msg) {
        assertTrue(expected == actual, msg);
    }

    // ---------------- DoD-4 三项硬指标的常驻锁 ----------------

    /** D-03：全类唯一 {@code catch (TimeoutException)} 代码位点（超时只在一处裁决）。 */
    @Test
    void d03_timeoutCatchSiteIsUnique() throws Exception {
        String code = codeOnly(EXEC_SERVICE);
        assertEquals(1, count(code, "catch\\s*\\(\\s*TimeoutException"),
                "DoD-4：五条支路的超时捕获必须收敛进 runGuarded，实测唯一位点应在辅助方法内");
        assertEquals(1, count(code, "工具执行未预期异常"),
                "DoD-4：未预期异常 WARN 亦须单一位点（原码 5 份逐字重复）");
    }

    /** D-04：{@code deadline != null} 三元式仅存于 {@code deadlineOf} 一处。 */
    @Test
    void d04_deadlineTernaryIsUnique() throws Exception {
        String code = codeOnly(EXEC_SERVICE);
        assertEquals(1, count(code, "deadline\\s*!=\\s*null"),
                "H22/DoD-4：链级 deadline 解析必须单点（原码 2 处：统一裁决面与 deadlineOf）");
    }

    /** D-05：执行服务不再持有 {@code volatile Schema} 字段（Schema 真值源唯一在登记侧）。 */
    @Test
    void d05_noVolatileSchemaFieldLeft() throws Exception {
        String code = codeOnly(EXEC_SERVICE);
        assertEquals(0, count(code, "volatile\\s+Schema"),
                "DoD-4：执行侧不得缓存 Schema 副本，否则与 ToolDefinitionFactory 形成双真值源");
    }

    /** D-06：TIMEOUT 回包串单一书写位，且其内嵌 code 与 {@code TIMEOUT_CODE} 常量同值。 */
    @Test
    void d06_timeoutPayloadHasSingleWritingSiteAndConsistentCode() throws Exception {
        // 源码里的载荷写成 "{\"error\":\"TIMEOUT\"…}"，反斜杠是 Java 转义而非内容，
        // 故先剥反斜杠再比对，否则字面量永不命中（本代扫描曾因此在转义形态上误判 0 命中）。
        String flat = codeOnly(EXEC_SERVICE).replace("\\", "");
        assertEquals(1, count(flat, Pattern.quote("{\"error\":\"TIMEOUT\"")),
                "TIMEOUT 载荷串原在 5 条支路逐字散写，收敛后只允许 1 处书写");
        Matcher mc = Pattern.compile("TIMEOUT_CODE\\s*=\\s*\"(\\d+)\"").matcher(flat);
        assertTrue(mc.find(), "TIMEOUT_CODE 常量必须存在");
        String codeValue = mc.group(1);
        assertEquals("5002", codeValue, "超时码恒 5002 族（H19 禁造新码）");
        // 取整行判定，不用 "([^"]*)" 抓串：剥掉转义反斜杠后引号成对关系已变，
        // 短捕获组会停在第一个内层引号上只取到 "{"（首版即栽在此，误判为代码缺陷）。
        int at = flat.indexOf("TIMEOUT_PAYLOAD");
        assertTrue(at >= 0, "TIMEOUT_PAYLOAD 常量必须存在");
        int lineEnd = flat.indexOf('\n', at);
        String declLine = flat.substring(at, lineEnd < 0 ? flat.length() : lineEnd);
        assertTrue(declLine.contains("\"code\":\"" + codeValue + "\""),
                "载荷内嵌 code 必须与 TIMEOUT_CODE 同源，禁两处各自写死（DEF-C 同族缺陷）；实测=" + declLine);
    }

    /**
     * D-07（D51 改 5→6）：六条执行支路全部委托 {@code runGuarded}，
     * 且支路体内不再自写超时捕获。T6 加入后本断言的「1 定义 + N 调用」计数面
     * 是装配漂移的最直接探测器——漏 put 或漏委托都会在此显式红。
     */
    @Test
    void d07_allBranchesDelegateToRunGuarded() throws Exception {
        String code = codeOnly(EXEC_SERVICE);
        assertEquals(7, count(code, "runGuarded\\s*\\("),
                "runGuarded 应为 1 处定义 + 6 处支路调用");
        List<String> headers = List.of("executeDeviceStatus", "executeFaultManualSearch",
                "executeMaintenanceTicket", "executeSparePart", "executeSpareStock",
                "executeTicketDraft");
        for (String h : headers) {
            String body = bodyOf(code, h);
            assertEquals(1, count(body, "runGuarded\\s*\\("), h + " 必须且只调用一次 runGuarded");
            assertEquals(0, count(body, "catch\\s*\\(\\s*TimeoutException"),
                    h + " 不得再自写超时捕获（样板回潮）");
        }
    }

    /**
     * 截取方法体：从声明行的 {@code private} 起，到下一个类级成员声明为止。
     *
     * <p>注意两处易错点（本类首版均踩中并因此误报「支路未委托」）：
     * ① 起点须取声明行内的 {@code private} 偏移，不能直接用整段匹配起点——
     * 前置正则的 {@code \s*} 会吞掉换行，把起点拽到方法之前的空行上，切片随即退化为一行；
     * ② 边界搜索须从声明行行尾起 {@code find(from)}，否则会把方法自身再认成边界。
     */
    private static String bodyOf(String code, String methodName) {
        Matcher head = Pattern.compile("(?m)^[ \t]*(?:private|public|protected)[^\n]*\\b"
                + Pattern.quote(methodName) + "\\s*\\(").matcher(code);
        assertTrue(head.find(), "未找到方法：" + methodName);
        int decl = head.start() + head.group().indexOf("private");
        int lineEnd = code.indexOf('\n', decl);
        assertTrue(lineEnd > decl, "方法声明行异常：" + methodName);
        Matcher next = Pattern.compile("(?m)^ {4}(?:private|public|protected)\\s").matcher(code);
        int end = next.find(lineEnd + 1) ? next.start() : code.length();
        return code.substring(decl, end);
    }

    // ---------------- H16 三处同源（名字 / Schema / 描述 与 deadline） ----------------

    /** D-08（D51 改 5→6）：描述符名集与 {@code ToolNames} 六个常量完全相等（禁第二份名字字面量）。 */
    @Test
    void d08_descriptorNamesMatchToolNamesExactly() {
        List<String> expected = List.of(ToolNames.GET_DEVICE_STATUS, ToolNames.SEARCH_FAULT_MANUAL,
                ToolNames.QUERY_MAINTENANCE_TICKET, ToolNames.QUERY_SPARE_PART, ToolNames.QUERY_SPARE_STOCK,
                ToolNames.CREATE_TICKET_DRAFT);
        assertEquals(expected, new ArrayList<>(ToolDescriptor.names()),
                "H16：在册工具名集合必须与 ToolNames 常量逐项等值且保序");
        assertEquals(6, ToolDescriptor.all().size(), "描述符登记表应为 6 项");
    }

    /** D-09：每个描述符的 schemaResource 在测试类路径真实存在且非空。 */
    @Test
    void d09_everySchemaResourceResolvesOnClasspath() {
        for (ToolDescriptor d : ToolDescriptor.all()) {
            assertNotNull(d.schemaResource(), d.name() + " 的 schemaResource 不得为空");
            assertNotNull(getClass().getClassLoader().getResource(d.schemaResource()),
                    "H16 同源断裂：描述符指向的 Schema 资源不存在=" + d.schemaResource());
            assertFalse(d.description() == null || d.description().isBlank(),
                    d.name() + " 的 function-calling 描述不得为空串");
        }
    }

    /**
     * D-10（D51 改 5→6）：描述符与其元数据同源，且 deadline 逐值与冻结实测一致。
     *
     * <p>基准（交接档案 + 本代实测）：T1=5000 T2=5000 T3=8000 T4=8000 T5=8000，单位 ms。
     * 该五值是 D45 期<b>冻结基线</b>，T6 属 D51 净新增、不在冻结表内，
     * 故比对只取 subList(0,5)——把 T6 一并塞进「冻结基线」等于悄悄改写契约（L0 红线）。
     * T6 的 5000 由 H29 单独锁定：必须恰等于 max(T1,T2)，禁更高。
     */
    @Test
    void d10_deadlineMsSingleSourceAndMatchesFrozenBaseline() {
        List<Long> baseline = List.of(5000L, 5000L, 8000L, 8000L, 8000L);
        List<Long> actual = new ArrayList<>();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            ToolRiskMetadata meta = d.meta();
            assertNotNull(meta, d.name() + " 必须绑定元数据");
            assertEquals(d.name(), meta.toolName(),
                    "H16：描述符名与元数据 toolName 不得脱节（同名两处书写即漂移隐患）");
            assertTrue(meta.deadlineMs() > 0, d.name() + " 的 deadline 必须为正（≤0 等于闸失效）");
            actual.add(meta.deadlineMs());
        }
        assertEquals(6, actual.size(), "在册工具数应为 6（D51 加 T6）");
        assertEquals(baseline, actual.subList(0, 5), "T1..T5 deadline 与 D45 冻结基线不符");
        assertEquals(5000L, actual.get(5).longValue(),
                "H29：T6 deadline 必须恰等于 max(T1,T2)=5000（更高即破链级 29000 恒等）");
    }

    /**
     * D-11（D51 改 3→4）：三态开关键真值源唯一——T1/T2 无开关，
     * T3/T4/T5 键名互异且与 {@code hasEnabledKey} 一致。
     *
     * <p>T6 是<b>已登记的命名空间例外</b>：任务书 §8.3 明令其键为
     * {@code app.ticket.draft.enabled}（业务面开关，非工具注册面开关），
     * 且走无代际号形态（偏差 D37）。例外以「等值比对具体键名」表达，
     * 不放宽为任意前缀——放宽即失去判别力。</p>
     */
    @Test
    void d11_enabledKeySourceOfTruthIsConsistent() {
        for (ToolDescriptor d : ToolDescriptor.all()) {
            boolean tiered = d.hasEnabledKey();
            boolean isT1T2 = ToolNames.GET_DEVICE_STATUS.equals(d.name())
                    || ToolNames.SEARCH_FAULT_MANUAL.equals(d.name());
            assertEquals(!isT1T2, tiered, d.name() + " 的三态开关归属与登记不符（T1/T2 恒启用）");
            if (tiered) {
                boolean registeredException = ToolDescriptor.T6_ENABLED_KEY.equals(d.enabledKey());
                assertTrue(d.enabledKey().startsWith("app.tool.t") || registeredException,
                        d.name() + " 开关键应落在 app.tool.* 命名空间（或为已登记例外 T6）：" + d.enabledKey());
            } else {
                assertEquals(ToolDescriptor.ENABLED_KEY_NONE, d.enabledKey(),
                        "无开关须用显式占位串，禁 null（调用方易漏判）");
            }
        }
        List<String> keys = new ArrayList<>();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            if (d.hasEnabledKey()) {
                keys.add(d.enabledKey());
            }
        }
        assertEquals(4, keys.size(), "受三态开关治理的工具应为 T3/T4/T5/T6");
        assertEquals(4, keys.stream().distinct().count(), "开关键不得重复");
    }

    /** D-12：未登记工具名返回 {@code null} 而非静默兜底（调用方须显式处理）。 */
    @Test
    void d12_unknownNameYieldsNullNotSilentFallback() {
        assertNull(ToolDescriptor.of("no_such_tool"), "未登记名必须返回 null，禁静默兜底到 T1");
        assertNull(ToolDescriptor.of(null), "null 入参不得抛异常也不得命中任何描述符");
        // 元数据侧回落 UNKNOWN 是有意设计（审计忠实记名），与描述符侧的 null 语义不同，此处分别锁定
        ToolRiskMetadata unknown = ToolRiskMetadata.of("no_such_tool");
        assertNotNull(unknown, "元数据侧须有回落项，禁 NPE 穿透");
        assertEquals(ToolRiskMetadata.UNKNOWN_METADATA, unknown, "未注册工具名应回落 UNKNOWN 元数据");
        assertTrue(unknown.allowedFields().isEmpty(),
                "UNKNOWN 元数据的字段白名单应为空（无授权元数据即不得放行任何字段）");
        assertEquals("unknown", unknown.toolName(),
                "回落项的 toolName 是占位串，调用方审计时须另行取真实名（D8 名字忠实）");
    }
}
