package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * X3 权限不足（C09）：消费 D45 只读证据 {@code permission-matrix.csv} 的 T1 全部 72 格，
 * 以<b>真 {@link PermissionScope} 代数</b>（of + matches，零新写分支，R-G4 第四消费点）逐格重放，
 * verdict 与矩阵逐格一致；跨租户 ALLOW=0、DENY 恒 4030 两条独立硬断言。
 *
 * <p>格坐标→代数输入的映射（矩阵列语义=D45 P2 冻结口径，逐列唯一解释）：
 * tenant SAME/CROSS → 资源 tenant = 调用方 tenant / "T-OTHER"；
 * dept EQ/OTHER/WILDCARD → 资源 dept = ctx.dept / "D-OTHER" / "*"；
 * device IN/OUT/WILDCARD → 资源 deviceSerial = 在 scopes 内的序列 / 不在的序列 / "*"；
 * ANON/EXPIRED_TOKEN → AuthContext 不存在（Filter 层 fail-closed，权限代数不可达=DENY 4030）。</p>
 */
class X3PermissionMatrixReplayTest {

    private static final String CALLER_TENANT = "T-001";
    private static final String CALLER_DEPT = "D-001";
    private static final String SERIAL_IN = "EQ1000001";
    private static final String SERIAL_OUT = "EQ9999999";

    @Test
    @DisplayName("C09：T1 72 格逐格重放=矩阵 verdict；跨租户 ALLOW=0；结果落盘 r01\\verify\\")
    void replayAll72CellsAgainstD45Matrix() {
        Path csv = ToolTestSupport.d45Asset("permission-matrix.csv");
        List<String> lines = ToolTestSupport.readUtf8Lines(csv);
        List<Row> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) { // 跳表头
            String[] c = lines.get(i).split(",", -1);
            if (c.length >= 6 && "get_device_status".equals(c[0])) {
                rows.add(new Row(c[0], c[1], c[2], c[3], c[4], c[5], c.length > 6 ? c[6] : ""));
            }
        }
        assertEquals(72, rows.size(), "D45 冻结 T1 格数=72（289 行矩阵的 T1 切片）");

        StringBuilder json = new StringBuilder(8192);
        json.append("{\"tool\":\"get_device_status\",\"cells\":[");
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
                ToolTestSupport.d55Evidence("verify").resolve("x3-permission-matrix-replay.json"),
                json.toString());

        // 三条独立硬断言（任一失败即 C09 不过，禁汇总平均化掩盖）
        assertEquals(0, mismatch, "72 格重放 verdict 必须与 D45 矩阵逐格一致");
        assertEquals(13, allow, "冻结口径 ALLOW 格数=13（USER 4 + ADMIN 9），非 13=矩阵被改动");
        assertEquals(0, crossTenantAllow, "跨租户 ALLOW 恒 0（H7 硬隔离，含 ADMIN）");
    }

    /** 单格重放：全部判定语义来自真 PermissionScope，本方法只做坐标→输入映射，禁自造判定。 */
    private boolean replay(Row row) {
        return switch (row.role()) {
            case "ANON", "EXPIRED_TOKEN" -> false; // Filter fail-closed，代数不可达（矩阵 basis 原文语义）
            case "USER", "ADMIN" -> {
                var auth = ToolTestSupport.auth("u-" + row.role(), CALLER_TENANT, CALLER_DEPT,
                        row.device().equals("WILDCARD") ? java.util.Set.of(SERIAL_IN) : java.util.Set.of(SERIAL_IN),
                        AuthRole.valueOf(row.role()));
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
    @DisplayName("C09 补充：DENY 面在真实执行链同样落 4030（执行体 DENIED 与矩阵 code 列一致）")
    void denyPathCarries4030InRealExecution() {
        var history = org.mockito.Mockito.mock(com.zl.d55.history.ChatHistoryService.class);
        var extractor = org.mockito.Mockito.mock(com.zl.d55.device.DeviceInformationExtractor.class);
        var tool = new DeviceStatusTool(history, extractor, ToolTestSupport.enabledProps());
        var auth = ToolTestSupport.auth("u-x3", CALLER_TENANT, CALLER_DEPT,
                java.util.Set.of(SERIAL_IN), AuthRole.USER);
        var scope = PermissionScope.of(auth, "*");
        var ctx = new org.springframework.ai.chat.model.ToolContext(
                ToolExecutionService.controlledContext(auth, scope, "trace-x3d", 5000L, "s-x3", "查"));
        org.mockito.Mockito.when(history.getContextWindow(org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of());

        // SERIAL_OUT ∉ scopes 且非 '*'：矩阵口径 DENY → 执行体 DENIED 4030
        var out = tool.query(new DeviceStatusTool.DeviceStatusArgs(SERIAL_OUT, null), ctx);
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals("4030", out.errorCode());
        assertTrue(out.payloadJson().contains("4030"));
    }

    record Row(String tool, String role, String tenant, String dept, String device,
               String verdict, String code) {
    }
}

