package com.zl.d56.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D57-R02「A-61 裁决：D172 子进程泄漏本代修」（2026-12）。
 * 判据来源：D56 证据件 {@code docs/evidence/D56/r01/process-leak-probe-R02.md}（修复方案 A+B
 * 同源采纳）；D172 定性=「mvn test 异常路径下无人收尾 → OS 孤儿」。
 * 分层：§9.1 L2（真实子进程，OS 层取证）。
 *
 * <p><b>本类证明的是兜底层，不是协议层</b>：T-E（{@code McpServerShutdownTest}）已证
 * "正常 closeGracefully → 进程确实退出"，其语义本代零改动；泄漏发生在 @AfterAll 未跑、
 * 测试中断等异常路径。L2 用例故<b>故意不走协议收尾</b>，直接验证 {@code reclaimStrays}
 * 的 destroyForcibly 兜底——这是对 D172 症状的逐字复现，不是对 T-E 的重复。</p>
 *
 * <p><b>特征匹配的自洽性</b>（L4 静态臂）：拉起 argv 与扫描特征共用
 * {@link McpLocalClient#CHILD_MAIN_CLASS}/{@link McpLocalClient#CHILD_ENABLED_ARG}
 * 同源常量；若未来有人改 serverParameters 恢复字面量分叉，L4 先炸。</p>
 */
class McpSubprocessLeakReclaimTest {

    /** 与生产拉起完全同参的会话（含 enabled 特征），保证被扫得到。 */
    private McpLocalClient.Session newSessionCollecting(List<String> stderr) {
        return McpLocalClient.newSession(List.of(), stderr::add);
    }

    /**
     * OS 特征计数——走 WMI 通道（{@link McpLocalClient#scanStrayPids()}）。
     * 不能用 {@code ProcessHandle.info().commandLine()}：Windows 恒空（JDK-812988），
     * 用它计数会得到"永远 0"的假清白（D57-R02 探针 ProcProbe3 实证，见本代状态件 S 册）。
     */
    private static long countStrays() throws Exception {
        return McpLocalClient.scanStrayPids().size();
    }

    @Test
    @DisplayName("R-L1 正常臂：closeAndReclaim 协议收尾+零残留（宽限内自然退出）")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void closeAndReclaimOnNormalPathLeavesZeroStrays() throws Exception {
        List<String> stderr = new CopyOnWriteArrayList<>();
        long before = countStrays();
        McpLocalClient.Session session = newSessionCollecting(stderr);
        McpSyncClient client = session.client();
        client.initialize();
        assertEquals(before + 1, countStrays(),
                "initialize 后按特征应恰见到本会话子进程（+1），多出的即历史孤儿，先修环境再谈测试");
        List<Long> strays = session.closeAndReclaim(Duration.ofSeconds(8));
        assertEquals(List.of(), strays, "正常路径协议收尾应已让子进程退出，兜底不应需要强杀");
        assertEquals(before, countStrays(), "终态特征计数须回到基线");
    }

    @Test
    @DisplayName("R-L2 异常臂（D172 症状复现）：不走 closeGracefully，reclaimStrays 强杀兜底")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void orphanWithoutProtocolCloseIsForceReclaimed() throws Exception {
        List<String> stderr = new CopyOnWriteArrayList<>();
        McpLocalClient.Session session = newSessionCollecting(stderr);
        session.client().initialize();
        assertTrue(countStrays() >= 1, "子进程应已存活（WMI 特征可见）");
        // 刻意跳过 closeGracefully：模拟 surefire 中断/@AfterAll 未跑的孤儿形态。
        // 宽限取 1s——子进程没人发关闭帧，必然活过宽限期，走 destroyForcibly 分支。
        List<Long> strays = McpLocalClient.reclaimStrays(Duration.ofSeconds(1));
        assertEquals(List.of(), strays, "强杀兜底后不得有残留");
        assertEquals(0, countStrays(), "OS 层独立口径复核特征清零");
    }

    @Test
    @DisplayName("R-L3 幂等臂：无目标时回收返回空表且可重复调用")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void reclaimIsIdempotentWhenNothingMatches() throws Exception {
        assertEquals(List.of(), McpLocalClient.reclaimStrays(Duration.ZERO),
                "无孤儿时第一次调用即空表");
        assertEquals(List.of(), McpLocalClient.reclaimStrays(Duration.ofMillis(200)),
                "第二次调用行为恒等（幂等，不抛不错杀）");
    }

    @Test
    @DisplayName("R-L4 同源臂：拉起 argv 必含双特征字面（防扫描与拉起分叉的静默失效）")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void launchArgsCarryBothReclaimMarkers() {
        var params = McpLocalClient.serverParameters("java", "cp", List.of());
        String joined = String.join(" ", params.getArgs());
        assertTrue(joined.contains(McpLocalClient.CHILD_MAIN_CLASS),
                "拉起命令行必须含主类名特征（reclaimStrays 匹配同源）");
        assertTrue(joined.contains(McpLocalClient.CHILD_ENABLED_ARG),
                "拉起命令行必须含 enabled 属性特征");
        // 常量值本身钉死（改名重排也炸）：
        assertEquals("com.zl.d56.mcp.McpLocalServerMain", McpLocalClient.CHILD_MAIN_CLASS);
        assertEquals("-Dd56.mcp.enabled=true", McpLocalClient.CHILD_ENABLED_ARG);
    }
}
