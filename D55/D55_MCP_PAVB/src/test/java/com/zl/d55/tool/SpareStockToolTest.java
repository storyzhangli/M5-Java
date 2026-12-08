package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.common.ResultCode;
import com.zl.d55.one.spare.OneSpareStockService;
import com.zl.d55.one.spare.po.OneSpareStockPO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.dao.QueryTimeoutException;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * T5 SpareStockTool 执行体（D49 P3/P4：S-01～S-08 专项全承载 + KP10 语义对）。
 *
 * <p>Service 以 mock 注入（表真连端到端在 P5 冒烟臂）；本类锁定<b>语义面</b>：
 * 白名单键集、NULL/0 不折叠、单位成对、STALE 判定与三时间分离、5030 分辨、
 * oneOf 4001、DISABLED/DENIED 位序、零业务写结构证明。</p>
 */
class SpareStockToolTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static OneSpareStockPO po(String part, String avail, Integer qty, String unit,
                                      LocalDateTime stockUpdated, long ttlMs) {
        OneSpareStockPO p = new OneSpareStockPO();
        p.setStockRecordId("SR-" + part);
        p.setPartCode(part);
        p.setPartName("测试备件" + part);
        p.setDeviceModel("CNC-850");
        p.setAvailability(avail);
        p.setQuantity(qty);
        p.setQuantityUnit(unit);
        p.setStockUpdatedAt(stockUpdated);
        p.setFreshnessTtlMs(ttlMs);
        p.setSourceSystem("TEST-WMS");
        p.setTenantId("TENANT-A");
        p.setDeptId("D101");
        p.setContentHash("HASH");
        p.setCreatedAt(LocalDateTime.now());
        p.setUpdatedAt(LocalDateTime.now());
        return p;
    }

    private SpareStockTool tool(OneSpareStockService svc, boolean enabled, boolean accessOn) {
        return new SpareStockTool(svc, accessOn ? ToolTestSupport.enabledProps()
                : new AccessProperties(), enabled);
    }

    private ToolContext ctx(AuthContext a, PermissionScope s) {
        return new ToolContext(Map.of(
                ToolContextKeys.TOOL_CTX_AUTH_CONTEXT, a,
                ToolContextKeys.TOOL_CTX_PERMISSION_SCOPE, s));
    }

    private static final AuthContext OPEN_AUTH = ToolTestSupport.auth(
            "TEST-U-USER-A", "TENANT-A", "D101", Set.of("*"), AuthRole.USER);

    private static final ToolContext OPEN_CTX = new ToolContext(ToolExecutionService
            .controlledContext(OPEN_AUTH, PermissionScope.of(OPEN_AUTH, "*"),
                    null, null, null, null));

    @Test
    @DisplayName("A-02 DISABLED 先于身份与 DB（C-5/H12 键）")
    void disabledPrecedesDb() throws Exception {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        SpareStockTool tool = tool(svc, false, true);
        SpareStockTool.StockOutcome r = tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-001", null), OPEN_CTX);
        assertEquals(ToolOutcome.DISABLED, r.outcome());
        org.mockito.Mockito.verifyNoInteractions(svc);
        assertTrue(r.payloadJson().contains("TOOL_DISABLED"));
    }

    @Test
    @DisplayName("S-06/H3 受控臂缺身份=DENIED 4030（dev-un-guarded 臂另有 A-03）")
    void controlledArmDeniedWithoutIdentity() {
        SpareStockTool tool = tool(mock(OneSpareStockService.class), true, true);
        SpareStockTool.StockOutcome r = tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-001", null), new ToolContext(Map.of()));
        assertEquals(ToolOutcome.DENIED, r.outcome());
        assertEquals("4030", r.errorCode());
        assertTrue(r.contextFailure());
    }

    @Test
    @DisplayName("A-03 oneOf 双违规=4001（同缺/同填），执行体二重校验位")
    void oneOfRejectsBothMissingAndBothFilled() {
        SpareStockTool tool = tool(mock(OneSpareStockService.class), true, false);
        assertEquals(ToolOutcome.INVALID_ARGS, tool.search(
                new SpareStockTool.SpareStockArgs(null, null), OPEN_CTX).outcome());
        SpareStockTool.StockOutcome both = tool.search(
                new SpareStockTool.SpareStockArgs("P", "M"), OPEN_CTX);
        assertEquals(ToolOutcome.INVALID_ARGS, both.outcome());
        assertEquals("4001", both.errorCode());
    }

    @Test
    @DisplayName("S-01 白名单键集=catalog 十字段，管理列（tenantId/deptId/contentHash/stockRecordId）零出现")
    void whitelistExactKeysNoIdentityLeak() throws Exception {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenReturn(List.of(
                po("TEST-SP-001", "IN_STOCK", 5, "PCS", LocalDateTime.now(), 86400000L)));
        SpareStockTool tool = tool(svc, true, false);
        SpareStockTool.StockOutcome r = tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-001", null), OPEN_CTX);
        JsonNode row = mapper.readTree(r.payloadJson()).path("results").get(0);
        List<String> keys = new ArrayList<>();
        row.fieldNames().forEachRemaining(keys::add);
        assertEquals(List.of("partCode", "partName", "deviceModel", "availability",
                "quantity", "quantityUnit", "stockUpdatedAt", "isStale", "sourceSystem",
                "origin"), keys);
        for (String leak : List.of("tenantId", "deptId", "contentHash", "stockRecordId",
                "freshnessTtlMs")) {
            assertFalse(r.payloadJson().contains(leak), "权限/管理键泄漏: " + leak);
        }
        assertEquals("SPARE_STOCK_RECORD", row.path("origin").asText());
    }

    @Test
    @DisplayName("KP10/S-02 quantity null=未记载 与 0=无库存 序列化不折叠（显式双样本）")
    void nullAndZeroQuantityNeverCollapse() throws Exception {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenReturn(List.of(
                po("TEST-SP-002", "UNKNOWN", null, null, LocalDateTime.now(), 86400000L),
                po("TEST-SP-003", "OUT_OF_STOCK", 0, "PCS", LocalDateTime.now(), 86400000L)));
        SpareStockTool tool = tool(svc, true, false);
        JsonNode rows = mapper.readTree(tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-002", null), OPEN_CTX)
                .payloadJson()).path("results");
        assertTrue(rows.get(0).has("quantity") && rows.get(0).get("quantity").isNull(),
                "NULL 必须以 JSON null 显式在场（缺键=折叠违规）");
        assertEquals(0, rows.get(1).path("quantity").asInt(), "0 必须原样为 0");
        // S-03 单位成对：行1 qty=null unit=null；行2 qty=0 unit=PCS
        assertTrue(rows.get(1).path("quantityUnit").asText().equals("PCS"));
        assertTrue(rows.get(0).path("quantityUnit").isNull());
    }

    @Test
    @DisplayName("S-04 STALE 判定=stockUpdatedAt+ttl<now；IN_STOCK 超窗转 STALE 且带时刻；三时间列不互替")
    void staleJudgedFromStockUpdatedAtNotRowWriteTime() throws Exception {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenReturn(List.of(
                po("TEST-SP-004", "IN_STOCK", 12, "PCS",
                        LocalDateTime.now().minusDays(10), 86400000L)));
        SpareStockTool tool = tool(svc, true, false);
        JsonNode row = mapper.readTree(tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-004", null), OPEN_CTX)
                .payloadJson()).path("results").get(0);
        assertEquals("STALE", row.path("availability").asText(),
                "超窗行禁保持 IN_STOCK（新鲜度谎言）");
        assertTrue(row.path("isStale").asBoolean());
        assertTrue(row.path("stockUpdatedAt").asText().length() >= 10,
                "STALE 输出必带 stockUpdatedAt（S-04）");
    }

    @Test
    @DisplayName("S-08 数据源故障=BACKEND_FAIL+5030，与 5000 可分辨；ResultCode 在册唯一")
    void dataSourceFailureUses5030() {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenThrow(new QueryTimeoutException("db down"));
        SpareStockTool tool = tool(svc, true, false);
        SpareStockTool.StockOutcome r = tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-001", null), OPEN_CTX);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5030", r.errorCode());
        assertEquals(5030, ResultCode.DATA_SOURCE_UNAVAILABLE.getCode());
    }

    @Test
    @DisplayName("S-05 无记录=EMPTY 成功态（无 errorCode）；断言对象含 Service 结构零写方法")
    void emptyIsSuccessShapeAndServiceHasNoWrites() {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenReturn(List.of());
        SpareStockTool tool = tool(svc, true, false);
        SpareStockTool.StockOutcome r = tool.search(
                new SpareStockTool.SpareStockArgs("TEST-SP-999", null), OPEN_CTX);
        assertEquals(ToolOutcome.EMPTY, r.outcome());
        assertTrue(r.errorCode() == null, "空结果禁带业务错误码（S-05）");
        // 结构证明：OneSpareStockService 公开方法面禁 insert/save/update/delete 前缀（工具链零业务写）
        for (Method m : OneSpareStockService.class.getDeclaredMethods()) {
            String n = m.getName().toLowerCase();
            assertFalse(n.startsWith("insert") || n.startsWith("save") || n.startsWith("update")
                            || n.startsWith("delete") || n.startsWith("remove"),
                    "T5 数据面出现写方法（S-05 违规）: " + n);
        }
    }

    @Test
    @DisplayName("S-07 谓词下推调用面：query 收到的 scope=受控 PermissionScope 实例（非 null 非客户端值）")
    void scopePropagatedToService() {
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(eq("TEST-SP-001"), eq(null), any(PermissionScope.class)))
                .thenReturn(List.of());
        SpareStockTool tool = tool(svc, true, true);
        tool.search(new SpareStockTool.SpareStockArgs("TEST-SP-001", null), ctx(
                ToolTestSupport.auth("U1", "TENANT-A", "D101", Set.of("*"), AuthRole.USER),
                PermissionScope.of(ToolTestSupport.auth("U1", "TENANT-A", "D101",
                        Set.of("*"), AuthRole.USER), "*")));
        org.mockito.Mockito.verify(svc).query(eq("TEST-SP-001"), eq(null),
                any(PermissionScope.class));
    }
}
