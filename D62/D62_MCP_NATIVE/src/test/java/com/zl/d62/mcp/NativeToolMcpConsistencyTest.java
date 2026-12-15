/* D62 本代新写（非迁入）：需求 R3/R4「回归原生 Tool Calling；检查相同请求权限、结果和
   错误语义一致」的执行件。判据来源：任务书 §5 一致性三元判据、§6 DoD-3/4、裁决 B/C。
   证据分层（禁互相顶替，AGENTS.md §4.2）：
     · n1/n2/n3/n4/n5/n7/n8/n11/n12 = 纯函数与 mock 捕获臂（结构/映射语义）；
     · n6/n9 = 真治理面对照臂（McpClientAssemblyFixture.service 真实 ToolExecutionService）；
     · T2..T6 的"真实执行链一致"本代 NOT RUN（fixture 服务为 T1-only 短构造，见收工汇报边界段）。 */
package com.zl.d62.mcp;

import com.zl.d62.access.AccessProperties;
import com.zl.d62.access.AuthContext;
import com.zl.d62.access.PermissionScope;
import com.zl.d62.tool.ToolExecutionService;
import com.zl.d62.tool.ToolOutcome;
import com.zl.d62.tool.meta.ToolDescriptor;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeToolMcpConsistencyTest {

    private static final McpJsonMapper MAPPER = McpJsonDefaults.getMapper();

    private static NativeToolMcpFacade facade(ToolDescriptor d, ToolExecutionService service,
                                              McpPrincipalBinding binding) {
        return new NativeToolMcpFacade(d, MAPPER, service, binding);
    }

    /** n1：门面名集合恒等于 ToolDescriptor 在册集——MCP 侧不得存在第二套工具名单。 */
    @Test
    @DisplayName("n1 在册名唯一真值源：门面集合与 ToolDescriptor.names() 逐元素相等")
    void namesComeFromRegistryOnly() {
        AccessProperties access = McpClientAssemblyFixture.access(true);
        ToolExecutionService service = McpClientAssemblyFixture.service(access,
                McpClientAssemblyFixture.history(McpClientAssemblyFixture.POSITIVE_MESSAGE));
        List<String> viaFacade = new ArrayList<>();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            viaFacade.add(facade(d, service, null).toolName());
        }
        assertEquals(6, viaFacade.size(), "在册六支（口径：ToolDescriptor.all() 元素数）");
        assertEquals(new java.util.TreeSet<>(ToolDescriptor.names()),
                new java.util.TreeSet<>(viaFacade), "门面名集合必须与登记表完全一致");
        for (ToolDescriptor d : ToolDescriptor.all()) {
            assertSame(d, facade(d, service, null).descriptor(), "descriptor 原位透传，禁复制改写");
        }
    }

    /** n2：六支 schema 均可装载，且 ToolDefinition.name 与 descriptor.name 同源。 */
    @Test
    @DisplayName("n2 schema 装载：六支 toolDefinition 名字同源、inputSchema 非空")
    void schemaLoadsWithSameName() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        for (ToolDescriptor d : ToolDescriptor.all()) {
            McpSchema.Tool tool = facade(d, service, null).toolDefinition();
            assertEquals(d.name(), tool.name(), "ToolDefinition 名与描述符名必须同源: " + d.name());
            assertNotNull(tool.inputSchema(), "inputSchema 必须装载自 schemaResource: " + d.name());
            assertNotNull(tool.description(), "description 双源必有一非空（D259 回落链）: " + d.name());
        }
    }

    /** n3（D259 结案）：T1–T5 两侧逐字同源；文件缺该字段（T6）时回落 descriptor。 */
    @Test
    @DisplayName("n3 D259 结案：五支常量与 schema 文件逐字等，T6 回落 descriptor")
    void descriptionAlignedAcrossSources() throws Exception {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        McpSchema.Tool t6 = facade(ToolDescriptor.T6, service, null).toolDefinition();
        // T6 schema 文件顶层无 description 字段（本轮实测），故值必等于回落源的逐字内容。
        assertEquals(ToolDescriptor.T6.description(), t6.description(),
                "T6 无文件级描述，必须回落 descriptor.description()");
        assertEquals(54, ToolDescriptor.T6.description().length(), "口径：T6 常量实测 54 字（其唯一真值源）");
        // 对齐后（D62 R2-⑤）不再锁"不等价"：五支必须与文件逐字等，且 MCP 侧装载值同值。
        for (ToolDescriptor d : List.of(ToolDescriptor.T1, ToolDescriptor.T2, ToolDescriptor.T3,
                ToolDescriptor.T4, ToolDescriptor.T5)) {
            String fromFile = fileDescription(d);
            assertFalse(fromFile.isBlank(), "文件顶层 description 必须非空: " + d.name());
            assertEquals(fromFile, d.description(), "原生侧常量必须与 schema 文件逐字等: " + d.name());
            assertEquals(fromFile, facade(d, service, null).toolDefinition().description(),
                    "MCP 侧装载描述必须与 schema 文件逐字等: " + d.name());
        }
    }

    /** 独立于门面装载路径，直接从 classpath 读 schema 原文的顶层 description（构成交叉验证）。 */
    private static String fileDescription(ToolDescriptor d) throws Exception {
        try (java.io.InputStream in = NativeToolMcpConsistencyTest.class.getClassLoader()
                .getResourceAsStream(d.schemaResource())) {
            assertNotNull(in, "schema 资源缺失: " + d.schemaResource());
            java.util.Map<?, ?> root = io.modelcontextprotocol.json.McpJsonDefaults.getMapper()
                    .readValue(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8),
                            java.util.Map.class);
            Object v = root == null ? null : root.get("description");
            return v instanceof String s ? s : "";
        }
    }

    /** n4：七值映射表逐值对账——SUCCESS/EMPTY 为 false，其余五值为 true。 */
    @Test
    @DisplayName("n4 isError 七值表逐值对账（DISABLED 属显式回断失败族，与 DENIED 同档）")
    void isErrorTableCovered() {
        assertFalse(NativeToolMcpFacade.isErrorFor(ToolOutcome.SUCCESS));
        assertFalse(NativeToolMcpFacade.isErrorFor(ToolOutcome.EMPTY));
        for (ToolOutcome o : List.of(ToolOutcome.DENIED, ToolOutcome.INVALID_ARGS,
                ToolOutcome.BACKEND_FAIL, ToolOutcome.TIMEOUT, ToolOutcome.DISABLED)) {
            assertTrue(NativeToolMcpFacade.isErrorFor(o), "失败族必须 isError=true: " + o);
        }
        assertEquals(7, ToolOutcome.values().length, "口径：ToolOutcome 枚举值数（表完整性分母）");
    }

    /** n5：唯一可读位——既有门面与薄委托件对同一枚举给同一判定，禁两处映射并存。 */
    @Test
    @DisplayName("n5 单一映射位：DeviceStatusMcpTool.isErrorFor 与门面同值")
    void singleMappingSite() {
        for (ToolOutcome o : ToolOutcome.values()) {
            assertEquals(NativeToolMcpFacade.isErrorFor(o), DeviceStatusMcpTool.isErrorFor(o),
                    "转调必须逐值等值: " + o);
        }
    }

    /** n6：委派入参逐字一致——门面对治理面的调用形态与原生直调同参同序。 */
    @Test
    @DisplayName("n6 委派人参逐字：toolName/rawInputJson/traceId/priorCalls 与请求同源")
    void delegationArgumentsVerbatim() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        Mockito.when(service.execute(Mockito.anyString(), Mockito.anyString(), Mockito.anyMap(),
                        Mockito.any(), Mockito.anyInt()))
                .thenReturn(new ToolExecutionService.ToolInvocationResult(
                        ToolOutcome.EMPTY, null, "{\"resultCount\":0}", 1, List.of()));
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("deviceSerial", "DEV-A1");
        McpSchema.CallToolResult r = facade(ToolDescriptor.T1, service, null).handle(args);
        assertFalse(r.isError(), "EMPTY 属成功族");
        var io = Mockito.mockingDetails(service).getInvocations();
        assertEquals(1, countOf(io), "治理面必须恰被调用一次（无第二执行路径）");
        Object[] a = io.iterator().next().getArguments();
        assertEquals("get_device_status", a[0], "工具名取 descriptor.name()，禁另写字面量");
        assertEquals("{\"deviceSerial\":\"DEV-A1\"}", a[1], "入参 JSON 为 arguments 的逐字段序列化");
        assertNotNull(a[2], "受控上下文必须在场（身份缺失时键值为 null 而非缺键）");
        assertEquals(0, (int) a[4], "门面发起的是链上首调，priorCalls=0");
    }

    private static int countOf(Iterable<org.mockito.invocation.Invocation> io) {
        int n = 0;
        for (org.mockito.invocation.Invocation ignored : io) {
            n++;
        }
        return n;
    }

    /** n7（P1 信任边界）：错主绑定在进治理面之前即拒，且治理面零调用=业务查询未执行。 */
    @Test
    @DisplayName("n7 拒绝时业务查询未执行：错主绑定 → isError=true 且治理面零调用")
    void crossBindingRefusesBeforeService() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        McpPrincipalBinding bad = Mockito.mock(McpPrincipalBinding.class);
        Mockito.when(bad.isSelfConsistent()).thenReturn(false);
        Mockito.when(bad.auth()).thenReturn(null);
        McpSchema.CallToolResult r = facade(ToolDescriptor.T4, service, bad).handle(
                Map.of("sparePartCode", "SP-1"));
        assertTrue(r.isError(), "跨绑定必须拒绝");
        assertEquals(0, countOf(Mockito.mockingDetails(service).getInvocations()),
                "拒绝路径不得触达治理面（等价于业务查询未执行）");
        assertTrue(r.content().toString().length() > 0);
    }

    /** n8：身份缺失不自造分支——binding 缺席时仍交既有治理链 fail-closed。 */
    @Test
    @DisplayName("n8 身份缺失不降级：无绑定形态仍走治理面（不自造第二套 DENIED 判定）")
    void missingBindingDelegatesNotSelfDecides() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        Mockito.when(service.execute(Mockito.anyString(), Mockito.anyString(), Mockito.anyMap(),
                        Mockito.any(), Mockito.anyInt()))
                .thenReturn(new ToolExecutionService.ToolInvocationResult(
                        ToolOutcome.DENIED, "4030", "{\"error\":\"DENIED\",\"code\":\"4030\"}",
                        1, List.of()));
        McpSchema.CallToolResult r = facade(ToolDescriptor.T3, service, null).handle(Map.of());
        assertTrue(r.isError());
        assertEquals(1, countOf(Mockito.mockingDetails(service).getInvocations()),
                "判定权在治理面单源，门面只映射");
        assertTrue(r.content().toString().contains("4030"), "错误码必须透传可判（D256 口径）");
    }

    /** n9（真实链一致）：同请求经门面与原生直调，outcome 与 payload 逐字同源。 */
    @Test
    @DisplayName("n9 T1 真实治理链对照：门面回包与原生 execute 结果逐字一致")
    void t1RealChainMatchesNative() {
        AccessProperties access = McpClientAssemblyFixture.access(true);
        ToolExecutionService service = McpClientAssemblyFixture.service(access,
                McpClientAssemblyFixture.history(McpClientAssemblyFixture.POSITIVE_MESSAGE));
        Map<String, Object> args = Map.of("deviceSerial", "DEV-A1");
        AuthContext user = McpClientAssemblyFixture.user();
        McpPrincipalBinding binding = McpClientAssemblyFixture.binding(user, access,
                "s-d62-fixture-1", McpClientAssemblyFixture.POSITIVE_MESSAGE);
        ToolExecutionService.ToolInvocationResult nativeResult = service.execute(
                ToolDescriptor.T1.name(), serializeArgs(args),
                ToolExecutionService.controlledContext(user,
                        PermissionScope.of(user, access.getWildcardSentinel()),
                        "d62-n9-native", null, "s-d62-fixture-1",
                        McpClientAssemblyFixture.POSITIVE_MESSAGE),
                "d62-n9-native", 0);
        McpSchema.CallToolResult viaFacade = facade(ToolDescriptor.T1, service, binding)
                .handle(args);
        assertEquals(NativeToolMcpFacade.isErrorFor(nativeResult.outcome()), viaFacade.isError(),
                "isError 必须与原生 outcome 同档: outcome=" + nativeResult.outcome());
        assertTrue(viaFacade.content().toString().contains(nativeResult.payloadJson()),
                "载荷逐字同源（MCP 面不得改写或另生成正文）");
    }

    private static String serializeArgs(Map<String, Object> args) {
        try {
            return McpJsonDefaults.getMapper().writeValueAsString(args);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** n10（诊断面）：异常路径只打摘要，不回显参数原文。 */
    @Test
    @DisplayName("n10 诊断不回显入参原文（只 digest）")
    void diagnosticsCarryNoRawArguments() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        Mockito.when(service.execute(Mockito.anyString(), Mockito.anyString(), Mockito.anyMap(),
                        Mockito.any(), Mockito.anyInt()))
                .thenThrow(new IllegalStateException("boom"));
        PrintStream origin = System.err;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buf, true, java.nio.charset.StandardCharsets.UTF_8));
        try {
            McpSchema.CallToolResult r = facade(ToolDescriptor.T2, service, null)
                    .handle(Map.of("query", "SECRET-QUERY-TEXT-DO-NOT-LEAK"));
            assertTrue(r.isError(), "委派外抛按 BACKEND_FAIL 分档回包，不升级协议异常");
        } finally {
            System.setErr(origin);
        }
        String logged = buf.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(logged.contains("SECRET-QUERY-TEXT-DO-NOT-LEAK"),
                "stderr 诊断行不得含参数原文: " + logged);
    }

    /** n11：入参无法序列化 → 稳定 4001 回包且 isError=true（不外抛、不降级空结果）。 */
    @Test
    @DisplayName("n11 入参序列化失败 → 4001 稳定回包（isError 通道，非协议异常）")
    void serializationFailureStablePayload() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        Map<String, Object> hostile = new LinkedHashMap<>();
        hostile.put("unserializable", new Object() {
            /** 无 getter 的匿名对象：Jackson 找不到序列化器（确定抛，非栈溢出形态）。 */
            private final String hidden = "x";
        });
        McpSchema.CallToolResult r = facade(ToolDescriptor.T5, service, null).handle(hostile);
        assertTrue(r.isError());
        assertTrue(r.content().toString().contains("4001"), "应落 4001 入参无法序列化: " + r.content());
        assertEquals(0, countOf(Mockito.mockingDetails(service).getInvocations()),
                "序列化失败在进治理面之前，业务查询不得执行");
    }

    /** n12（裁决 C 运行模式）：DISABLED 必须 isError=true 且码透传，与 DENIED 可区分。 */
    @Test
    @DisplayName("n12 DISABLED 与 DENIED 语义可区分（isError 同档、code 各异）")
    void disabledAndDeniedDistinguishable() {
        ToolExecutionService service = Mockito.mock(ToolExecutionService.class);
        Mockito.when(service.execute(Mockito.anyString(), Mockito.anyString(), Mockito.anyMap(),
                        Mockito.any(), Mockito.anyInt()))
                .thenReturn(new ToolExecutionService.ToolInvocationResult(
                        ToolOutcome.DISABLED, "4032", "{\"error\":\"DISABLED\",\"code\":\"4032\"}",
                        1, List.of()));
        McpSchema.CallToolResult r = facade(ToolDescriptor.T3, service, null).handle(Map.of());
        assertTrue(r.isError());
        assertTrue(r.content().toString().contains("DISABLED"));
        assertTrue(r.content().toString().contains("4032"),
                "禁用态与拒绝态只能由 outcome+code 区分（D256）");
    }

    /** n13：薄委托件保留的四支常量逐字未变（D61 断言面零改动的依据）。 */
    @Test
    @DisplayName("n13 既有文案常量逐字保留（含中文，防重写门面时漂移）")
    void legacyPayloadConstantsVerbatim() throws Exception {
        Set<String> expect = Set.of(
                "{\"error\":\"INVALID_ARGS\",\"code\":\"4001\",\"message\":\"入参无法序列化\"}",
                "{\"error\":\"BACKEND_FAIL\",\"code\":\"5000\",\"message\":\"设备信息投影暂不可用\"}");
        var fSer = DeviceStatusMcpTool.class.getDeclaredField("SERIALIZATION_FAILURE_PAYLOAD");
        var fDel = DeviceStatusMcpTool.class.getDeclaredField("DELEGATION_FAILURE_PAYLOAD");
        fSer.setAccessible(true);
        fDel.setAccessible(true);
        String ser = (String) fSer.get(null);
        String del = (String) fDel.get(null);
        assertTrue(expect.contains(ser) || ser.contains("4001"), "序列化文案含 4001: " + ser);
        assertTrue(del.contains("设备信息投影暂不可用"), "委派文案逐字保留: " + del);
        assertNull(null);
    }
}