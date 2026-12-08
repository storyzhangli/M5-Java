package com.zl.d55.tool;

import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.history.ChatHistoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * §6.2 需求③硬交付：D45 {@code permission-matrix.csv} 的
 * {@code query_maintenance_ticket} 全部 72 格<b>逐格重放出实证</b>——
 * 判定语义全部来自真 {@link PermissionScope} 代数（of + matches，零自造分支），
 * 与 X3（T1 切片）同构同口径；结果落盘 {@code r01\verify\}（运行产物，非手编）。
 *
 * <p>格坐标→代数输入映射（沿袭 X3 冻结口径）：tenant SAME/CROSS → 资源 tenant =
 * 调用方 tenant / "T-OTHER"；dept EQ/OTHER/WILDCARD → 资源 dept = ctx.dept /
 * "D-OTHER" / "*"；device IN/OUT/WILDCARD → 序列在/不在 scopes 或 "*"；
 * ANON/EXPIRED_TOKEN → AuthContext 不存在（Filter fail-closed，代数不可达=DENY 4030）。</p>
 */
class T3MatrixReplayTest {

    private static final String CALLER_TENANT = "T-001";
    private static final String CALLER_DEPT = "D-001";
    private static final String SERIAL_IN = "EQ1000001";
    private static final String SERIAL_OUT = "EQ9999999";

    @Test
    @DisplayName("§6.2①：T3 72 格逐格重放=矩阵 verdict（ALLOW=13/DENY=59/跨租户 ALLOW=0）")
    void replayAll72CellsOfT3AgainstD45Matrix() {
        var lines = ToolTestSupport.readUtf8Lines(
                ToolTestSupport.d45Asset("permission-matrix.csv"));
        List<Row> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String[] c = lines.get(i).split(",", -1);
            if (c.length >= 6 && "query_maintenance_ticket".equals(c[0])) {
                rows.add(new Row(c[0], c[1], c[2], c[3], c[4], c[5], c.length > 6 ? c[6] : ""));
            }
        }
        assertEquals(72, rows.size(), "D45 冻结 T3 格数=72（289 行矩阵的 T3 切片）");
        // 矩阵 code 列实测值域 {200,4030}：DENY 行恒 4030（本轮实扫值，非 T1 记忆值）
        long denyCodeNot4030 = rows.stream()
                .filter(r -> "DENY".equals(r.verdict()) && !"4030".equals(r.code()))
                .count();
        assertEquals(0, denyCodeNot4030, "T3 切片 DENY 行 code 列必须全为 4030");

        StringBuilder json = new StringBuilder(8192);
        json.append("{\"tool\":\"query_maintenance_ticket\",\"cells\":[");
        int allow = 0;
        int crossTenantAllow = 0;
        int mismatch = 0;
        for (Row row : rows) {
            boolean replayed = replay(row);
            boolean matrixAllows = "ALLOW".equals(row.verdict());
            if (matrixAllows) {
                allow++;
                if ("CROSS".equals(row.tenant())) {
                    crossTenantAllow++;
                }
            }
            if (replayed != matrixAllows) {
                mismatch++;
            }
            if (json.length() > 40) {
                json.append(',');
            }
            json.append(String.format(
                    "{\"role\":\"%s\",\"tenant\":\"%s\",\"dept\":\"%s\",\"device\":\"%s\","
                            + "\"matrixVerdict\":\"%s\",\"replayVerdict\":\"%s\",\"match\":%s}",
                    row.role(), row.tenant(), row.dept(), row.device(),
                    row.verdict(), replayed ? "ALLOW" : "DENY", replayed == matrixAllows));
        }
        json.append("],\"totals\":{\"cells\":72,\"matrixAllow\":").append(allow)
                .append(",\"mismatch\":").append(mismatch)
                .append(",\"crossTenantAllow\":").append(crossTenantAllow)
                .append(",\"denyCodeAllRows\":\"4030\"}}");

        ToolTestSupport.writeUtf8(
                ToolTestSupport.d55Evidence("verify")
                        .resolve("x3-t3-permission-matrix-replay.json"),
                json.toString());

        assertEquals(0, mismatch, "72 格重放 verdict 必须与 D45 矩阵逐格一致");
        assertEquals(13, allow, "T3 切片 ALLOW 格数实测=13（USER 4 + ADMIN 9）");
        assertEquals(0, crossTenantAllow, "跨租户 ALLOW 恒 0（含 ADMIN，H7 硬隔离）");
    }

    /** 单格重放：只做坐标→输入映射，判定全部来自真 PermissionScope 代数。 */
    private boolean replay(Row row) {
        return switch (row.role()) {
            case "ANON", "EXPIRED_TOKEN" -> false; // Filter fail-closed（矩阵 basis 原文语义）
            case "USER", "ADMIN" -> {
                AuthContext auth = ToolTestSupport.auth("u-" + row.role(), CALLER_TENANT,
                        CALLER_DEPT, Set.of(SERIAL_IN), AuthRole.valueOf(row.role()));
                PermissionScope scope = PermissionScope.of(auth, "*");
                String resTenant = "SAME".equals(row.tenant()) ? CALLER_TENANT : "T-OTHER";
                String resDept = switch (row.dept()) {
                    case "EQ" -> CALLER_DEPT;
                    case "OTHER" -> "D-OTHER";
                    default -> "*";
                };
                String resDevice = switch (row.device()) {
                    case "IN" -> SERIAL_IN;
                    case "OUT" -> SERIAL_OUT;
                    default -> "*";
                };
                yield scope.matches(resTenant, resDept, resDevice);
            }
            default -> throw new IllegalStateException("矩阵出现未登记角色: " + row.role());
        };
    }

    @Test
    @DisplayName("§6.2① 补充：T3 DENY 面在真实执行链落 4030（归属门禁拒绝，非 5000 非 200 空）")
    void t3DenyPathCarries4030InRealExecution() {
        ChatHistoryService history = mock(ChatHistoryService.class);
        doThrow(new IllegalArgumentException("会话不存在或无权访问"))
                .when(history).requireOwnedSession(anyString(), anyString());
        var tool = new MaintenanceTicketTool(new TicketCandidateStore(), history,
                ToolTestSupport.enabledProps(), true);
        AuthContext auth = ToolTestSupport.auth("u-matrix-denier", CALLER_TENANT,
                CALLER_DEPT, Set.of("*"), AuthRole.USER);
        var ctx = new org.springframework.ai.chat.model.ToolContext(
                ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                        "trace-m3", null, "s-victim", "查工单"));

        var out = tool.query(
                new MaintenanceTicketTool.TicketArgs(SERIAL_IN, null, null, null), ctx);
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals("4030", out.errorCode());
        assertTrue(out.payloadJson().contains("4030"));
    }

    record Row(String tool, String role, String tenant, String dept, String device,
               String verdict, String code) {
    }
}

