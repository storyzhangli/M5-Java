package com.zl.d56.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §9.2 T-E、§9.1 L2；KP89/KP90。
 * 分层：§9.1 L2（真实子进程）。
 *
 * <p><b>T-E 的三条必断与一条禁令</b>（§9.2）：{@code closeGracefully()} 返回真、
 * 随后 {@code isInitialized()} 为假、L2 还须再断<b>子进程已退出</b>；
 * 禁令是"仅 {@code client.close()} 就记 PASS"——那不叫优雅关闭。</p>
 *
 * <p><b>"返回真"只能断 Client 侧</b>：实测 {@code McpSyncServer.closeGracefully()} 返回
 * {@code void}，只有 {@code McpSyncClient.closeGracefully()} 返回 {@code boolean}。
 * 这是 javap 实测纠偏点，照直觉写会编译不过。</p>
 *
 * <p><b>子进程退出的判据不用"等一等看看"</b>：先拿 {@code awaitForExit()} 的阻塞语义，
 * 再用 {@code ProcessHandle.of(pid)} 复核该 PID 已不存在或已不存活——
 * 前者是 SDK 声称退了，后者是 OS 层面确认退了，两个口径都要，缺一个都只是自证。</p>
 */
class McpServerShutdownTest {

    /**
     * D57-R02/A-61（D172 修）：本类两个 T-E 臂在 @Timeout 中断路径下会跳过尾段收尾，
     * 故类级前后各挂一次 OS 兜底——跑前清上轮孤儿，跑后清本类残留。
     * T-E/T-E2 的断言语义零改动（方案 C 留代，见 McpLocalClient 代际注）。
     */
    @org.junit.jupiter.api.BeforeAll
    static void sweepStaleChildrenBeforeClass() throws Exception {
        McpLocalClient.reclaimStrays(java.time.Duration.ofSeconds(1));
    }

    @org.junit.jupiter.api.AfterAll
    static void sweepOrphansAfterClass() throws Exception {
        java.util.List<Long> strays = McpLocalClient.reclaimStrays(java.time.Duration.ofSeconds(3));
        // 类级兜底若仍见残留，说明强杀也失败（权限/OS 异常）——此时才让测试树炸出证据。
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(), strays,
                "D172 兜底后仍存活的残留 pid（应为空表）");
    }

    @Test
    @DisplayName("T-E 优雅关闭返回真、客户端转未初始化、子进程在 OS 层面确实退出")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void gracefulShutdownReallyTerminatesChildProcess() throws Exception {
        List<String> stderrLines = new CopyOnWriteArrayList<>();
        AtomicReference<Long> childPid = new AtomicReference<>(-1L);

        McpLocalClient.Session session = McpLocalClient.newSession(List.of(), stderrLines::add);
        McpSyncClient client = session.client();
        try {
            client.initialize();
            // 先取一次工具结果，让子进程报出自己的 PID（父进程无从伪造）。
            String text = client.callTool(new io.modelcontextprotocol.spec.McpSchema.CallToolRequest(
                            "one_line_runtime_status", java.util.Map.of("scope", "app")))
                    .content().get(0) instanceof io.modelcontextprotocol.spec.McpSchema.TextContent tc
                    ? tc.text() : "";
            long pid = parsePid(text);
            assertTrue(pid > 0, "应能从工具返回值取到子进程 pid，实际文本: " + text);
            childPid.set(pid);
            assertNotEqualsSelf(pid);
            // JDK 静态入口是 allProcesses()（枚举当前存活进程），不存在 aliveProcesses()。
            assertTrue(ProcessHandle.allProcesses().anyMatch(h -> h.pid() == pid),
                    "关闭前应确认子进程活着，否则后面的退出断言无意义");
            assertTrue(client.isInitialized(), "关闭前应处于已初始化状态");

            // 必断①：优雅关闭返回真值。禁以 close() 代替（§9.2 禁令）。
            boolean graceful = client.closeGracefully();
            assertTrue(graceful, "T-E 必断 closeGracefully() 返回 true");
            // 必断②：随后 isInitialized 转假。
            assertFalse(client.isInitialized(), "关闭后应转为未初始化");
        } finally {
            client.close();
        }

        // 必断③：子进程退出。SDK 侧等待 + OS 侧复核。
        session.transport().awaitForExit();
        long pid = childPid.get();
        long deadline = System.currentTimeMillis() + 15_000L;
        boolean gone;
        do {
            gone = ProcessHandle.of(pid).isEmpty() || !ProcessHandle.of(pid).get().isAlive();
            if (gone) {
                break;
            }
            Thread.sleep(200L);
        } while (System.currentTimeMillis() < deadline);
        assertTrue(gone, "子进程 pid=" + pid + " 在关闭后仍存活，链路收尾不成立"
                + "；stderr 尾行: " + tail(stderrLines));
    }

    /** 从工具返回 JSON 里取 runtime.pid。 */
    private static long parsePid(String json) {
        // 不引额外解析器：测试里用 JDK 自带能力定位 "pid":<数字> 即可，
        // 且此处只做取值，不做协议判断。
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"pid\"\\s*:\\s*(\\d+)").matcher(json);
        assertTrue(m.find(), "返回体未含 runtime.pid: " + json);
        return Long.parseLong(m.group(1));
    }

    private static void assertNotEqualsSelf(long childPid) {
        long parent = ProcessHandle.current().pid();
        assertFalse(childPid == parent,
                "子进程 PID 与测试进程相同，说明没有真起子进程（违 DoD-1）");
    }

    private static String tail(List<String> lines) {
        int from = Math.max(0, lines.size() - 5);
        return String.join(" / ", lines.subList(from, lines.size()));
    }

    /** 关闭后再次调用应以协议层失败收场——防止"client 说关了但 server 还在应答"的假收尾。 */
    @Test
    @DisplayName("T-E2 关闭后同实例再发起工具调用应失败，不得静默成功")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void callAfterShutdownMustNotSilentlySucceed() {
        McpSyncClient client = McpLocalClient.launch(List.of(), null);
        client.initialize();
        assertEquals(Boolean.FALSE, client.callTool(
                new io.modelcontextprotocol.spec.McpSchema.CallToolRequest("one_line_runtime_status",
                        java.util.Map.of("scope", "app"))).isError(), "关闭前调用应正常");
        assertTrue(client.closeGracefully());
        AtomicReference<Throwable> caught = new AtomicReference<>();
        try {
            client.callTool(new io.modelcontextprotocol.spec.McpSchema.CallToolRequest(
                    "one_line_runtime_status", java.util.Map.of("scope", "app")));
        } catch (Throwable t) {
            caught.set(t);
        }
        assertTrue(caught.get() != null,
                "关闭后调用应抛异常（传输已终止）；若静默返回说明连接状态判定失真");
        // 实测纠偏（登记 D162）：SDK 对"已优雅关闭的同一实例再调用"抛的是
        // java.lang.RuntimeException 本身，不是任务书 §8.4 猜的 IllegalStateException。
        // 本代只钉"必须抛且类型可判定"，不钉内部话术（§8.4 禁例）。
        assertEquals(RuntimeException.class, caught.get().getClass(),
                "关闭后调用应抛 RuntimeException（实测类型），实际: "
                        + caught.get().getClass().getName() + " / message=" + caught.get().getMessage());
        client.close();
    }
}
