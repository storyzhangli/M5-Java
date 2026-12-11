// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L3 委派纯度守卫（§9.4 G-1..G-5，继承性断言的 D57 现态重建，D173）。
 * 判据来源：任务书 §3.2 C1/C3、§4.5 边界声明、DoD-1/DoD-11、反例 20。
 *
 * <p><b>尺的纪律（§9.4 三教训全部落地）</b>：①按后缀收集时不可解码件进 outSkipped
 * 并由本类显式断言数量为 0（GBK/二进制静默漏扫防线）；②原语计数一律走
 * {@link GuardSourceScanner#codeOnlyLines}（注释提及不算调用，F-36 假阳实证）；
 * ③"裸 System.out"只数字面量，变量名 out 不作尺（D56 假阳教训）。</p>
 */
class DeviceToolDelegationPurityTest {

    private List<File> mcpMainFiles(List<File> skipped) {
        return GuardSourceScanner.javaFilesUnder(
                new File(GuardSourceScanner.moduleSrcDir("src/main/java"), "com/zl/d58/mcp"), skipped);
    }

    @Test
    @DisplayName("教训①：mcp 包扫描零不可解码件且文件数=12（本代后现值，KP112 尺；D58 +2 provider）")
    void scanCoversEveryFile() {
        List<File> skipped = new java.util.ArrayList<>();
        List<File> files = mcpMainFiles(skipped);
        assertTrue(skipped.isEmpty(), "存在 UTF-8 不可解码件被跳过，本守卫结论无效: " + skipped);
        assertEquals(12, files.size(),
                "mcp 包主源码应为 8(D56)+2(D57)+2(D58 新增)=12 件: " + files.stream().map(File::getName).toList());
    }

    @Test
    @DisplayName("G-2：判定原语在 12 件代码区零命中——判定权整体在治理面（§3.2 C1）")
    void noAdjudicationPrimitivesInMcpPackage() throws Exception {
        // 尺注：needle 一律避开会被类名 DeviceStatusMcpTool 子串命中的裸形（如 "DeviceStatusTool"），
        // 构造形态尺 "new DeviceStatusTool(" 不会被声明文本命中——尺失真即假阳（D174 教训同族）。
        for (String needle : List.of("requireOwnedSession", "getContextWindow",
                "deviceScopes().contains", "requireAdmin", "ChatHistoryService",
                "DeviceInformationExtractor", "new DeviceStatusTool(")) {
            for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
                String hit = GuardSourceScanner.firstCodeHit(f, needle);
                assertNull(hit, "MCP 包代码区出现判定原语/数据层类型（越界，须删除而非放松断言）: "
                        + needle + " @ " + hit);
            }
        }
    }

    @Test
    @DisplayName("G-3：请求属性型上下文 API 零出现（通道①唯一身份入口，F-17 在役）")
    void noRequestAttributeContextApi() throws Exception {
        for (String needle : List.of("ServerTransportContextExtractor", "transportContext",
                "McpTransportContext", "context.get(")) {
            for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
                assertNull(GuardSourceScanner.firstCodeHit(f, needle),
                        "MCP 包出现请求属性型身份入口（§3.3 通道①被绕过）: " + needle + " @ " + f.getName());
            }
        }
    }

    @Test
    @DisplayName("G-4：数据访问层 import 零出现（history/device/mapper/po 四类）")
    void noDataAccessImports() throws Exception {
        for (String needle : List.of("import com.zl.d58.history", "import com.zl.d58.device",
                ".mapper.", ".po.")) {
            for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
                assertNull(GuardSourceScanner.firstCodeHit(f, needle),
                        "MCP 包越过治理面触碰数据访问层: " + needle + " @ " + f.getName());
            }
        }
    }

    @Test
    @DisplayName("G-1：七禁字段字面量在 mcp 包代码区零出现（唯一声明点=TES:58-60，零复制）")
    void identityFieldLiteralsNeverDeclaredTwice() throws Exception {
        for (String literal : List.of("\"tenantId\"", "\"deptId\"", "\"deviceScopes\"",
                "\"role\"", "\"userId\"", "\"ownerId\"", "\"sessionId\"")) {
            for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
                String code = GuardSourceScanner.codeArea(f);
                // codeOnlyLines 保留字符串定界符、丢内容 → 上述字面量若真以字符串常量参与逻辑仍会命中
                // （形如 "x"+literal+"y" 的拼接）；此处同时直扫原始文本中的数组声明形态。
                assertTrue(!code.contains(literal),
                        "MCP 包代码区疑似自持身份字段清单（剥离纪律出现第二处声明点）: "
                                + literal + " @ " + f.getName());
            }
        }
    }

    @Test
    @DisplayName("KP105：治理面调用单点——execute( 全包代码区恰 1 处（防平行直连支路）")
    void governanceCallIsSinglePoint() throws Exception {
        int total = 0;
        for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
            String code = GuardSourceScanner.codeArea(f);
            int idx = 0;
            while ((idx = code.indexOf("executionService.execute(", idx)) >= 0) {
                total++;
                idx += 1;
            }
        }
        assertEquals(1, total, "ToolExecutionService#execute 调用点必须恰 1（委派唯一入口）");
    }

    @Test
    @DisplayName("G-5：监听原语零出现（本代零网络面；装配仍零容器改动）")
    void noListeningPrimitives() throws Exception {
        for (String needle : List.of("new ServerSocket", "HttpServer.create", "@RestController",
                "@Controller", "spring-boot-starter-web")) {
            for (File f : mcpMainFiles(new java.util.ArrayList<>())) {
                assertNull(GuardSourceScanner.firstCodeHit(f, needle),
                        "MCP 包出现监听/网络原语（本代只开 stdio 委派面）: " + needle + " @ " + f.getName());
            }
        }
    }
}
