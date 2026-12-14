/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R01] 测试类 #7/11（§9.1，真子进程批）：需求②工具列表变化面——C6 集合差集尺 + Watcher/Factory 语义。
package com.zl.d61.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D60「Spring AI MCP Client 集成」（2026-12）。
 * 判据来源：任务书 C6 表、§9.1-#7、§6.2 工厂职责分工（键位面走工厂、异常/注入形态走
 * {@code McpLocalClient} 全参重载——本类 C6 真臂需要 extra 注入与测试主类，按该分工
 * 走 6 参 newSession，不扩工厂签名面）。
 *
 * <p><b>C6 冻结纪律（历代最严时序面）</b>：<b>禁止</b>断言"通知次数==N"与"到达顺序"
 * （SDK 不承诺推送时序与次数，§15 同族 flaky 教训）；主判据只有集合差集——
 * union ⊇ 演示名、latest ∌ 演示名（终态回基线）、eventCount ≥1（下界，非等号）。
 * 轮询窗口上限 15s；窗口内未达终态按 D58 NOT RUN 纪律如实 dump，不放宽集合尺本身。</p>
 */
class McpToolsListChangeTest {

    private static final CopyOnWriteArrayList<String> CHILD = new CopyOnWriteArrayList<>();

    /** 基线集=夹具默认注册的工具（device-tool 开态仅 device_status 名族，本夹具=TOOL_NAME+桥名同源）。 */
    private static final Set<String> BASELINE = Set.of(McpLocalSpec.TOOL_NAME);

    /** C6 真臂：6 参 newSession 起 McpTestServerMain，change-delay 由 extra 注入。 */
    private static McpLocalClient.Session changeSession(Consumer<List<McpSchema.Tool>> consumer, long delayMs) {
        return McpLocalClient.newSession(
                List.of("-Dd61.test.bind=user", "-Dd61.test.change-delay-ms=" + delayMs),
                CHILD::add, Duration.ofSeconds(12), Duration.ofSeconds(12), consumer,
                McpTestServerMain.class.getName());
    }

    // ---------- 键位面（工厂，无进程握手——构造期禁 spawn 的设计自证） ----------

    @Test
    @DisplayName("c7.1 键位 true：openManaged 返回 consumerAttached=true 且 watcher 在场")
    void managedAttachesWhenKeyOn() {
        McpClientSessionFactory factory = new McpClientSessionFactory(
                McpClientAssemblyFixture.props(true, true, 12000, 12000, true, false));
        McpClientSessionFactory.Managed m = factory.openManaged(CHILD::add);
        // 键位面纯装配断言：未 initialize 即无进程（spawn 发生在 connect——A-79 铁律的
        // 机检形态）；亦禁 awaitForExit（D224：process==null 裸 NPE）。无清理义务。
        assertTrue(m.consumerAttached(), "开关 true 必须接线: " + m);
        assertNotNull(m.watcher());
        assertEquals(0, m.watcher().eventCount(), "未握手未通知，计数起点必为 0");
    }

    @Test
    @DisplayName("c7.2 键位 false：openManaged 返回 consumerAttached=false（负向 2 机检形态）")
    void managedNoAttachWhenKeyOff() {
        McpClientSessionFactory factory = new McpClientSessionFactory(
                McpClientAssemblyFixture.props(true, true, 12000, 12000, false, false));
        McpClientSessionFactory.Managed m = factory.openManaged(CHILD::add);
        assertFalse(m.consumerAttached(), "开关 false 不得偷偷接线: " + m);
        assertNotNull(m.watcher(), "watcher 仍可查询（恒 0 是关闭态反证主尺）");
    }

    // ---------- 真子进程 C6 臂（集合差集，禁次数/顺序） ----------

    @Test
    @DisplayName("c7.3 C6 主臂：union ⊇ 演示名 ∧ latest ∌ 演示名 ∧ eventCount ≥1")
    void listChangeObservedAsSetDiff() {
        McpToolChangeWatcher w = new McpToolChangeWatcher();
        McpLocalClient.Session s = changeSession(w::onToolsChanged, 800);
        try {
            s.client().initialize();
            // 基线集用 listTools 现查（watcher 无自动首查——通知帧只在变化时到达）。
            Set<String> listed = namesOf(s.client().listTools());
            assertEquals(BASELINE, listed, "夹具基线工具集现查对账: " + listed);
            // 轮询终态：演示线程 add→notify→remove→notify 后，union 含探针名且 latest 已回落。
            long deadline = System.nanoTime() + 15_000_000_000L;
            boolean settled = false;
            while (System.nanoTime() < deadline) {
                Set<String> union = w.union();
                Set<String> latest = w.latest();
                settled = union.contains(McpClientAssemblyFixture.EXTRA_TOOL_NAME)
                        && !latest.contains(McpClientAssemblyFixture.EXTRA_TOOL_NAME);
                if (settled) {
                    break;
                }
                sleepQuietly(200);
            }
            System.err.println("C73-DUMP eventCount=" + w.eventCount()
                    + " union=" + w.union() + " latest=" + w.latest() + " settled=" + settled);
            assertTrue(w.union().contains(McpClientAssemblyFixture.EXTRA_TOOL_NAME),
                    "演示新增工具必须曾出现于 union（add 帧到达证据）: " + w.union());
            assertTrue(settled, "15s 窗口内 latest 未回到无探针名终态（remove 帧未到或演示线程异常）");
            assertFalse(w.latest().contains(McpClientAssemblyFixture.EXTRA_TOOL_NAME),
                    "latest 不应仍含已移除的演示工具: " + w.latest());
            assertTrue(w.eventCount() >= 1, "下界尺（禁 ==N 等号尺——C6 不承诺次数）: " + w.eventCount());
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
        }
    }

    @Test
    @DisplayName("c7.4 快照不可变：latest/snapshots 返回引用改动必抛（线程安全设计尺）")
    void snapshotsImmutable() {
        McpToolChangeWatcher w = new McpToolChangeWatcher();
        w.onToolsChanged(List.of(tool("a")));
        Set<String> snap = w.latest();
        assertThrows(UnsupportedOperationException.class, () -> snap.add("b"));
        assertThrows(UnsupportedOperationException.class, () -> w.snapshots().add(Set.of("c")));
        assertEquals(Set.of("a"), w.latest());
    }

    @Test
    @DisplayName("c7.5 空列表通知：latest 空集、计数照常推进（SDK 空 tools 合法帧）")
    void emptyListSnapshot() {
        McpToolChangeWatcher w = new McpToolChangeWatcher();
        w.onToolsChanged(List.of());
        assertEquals(Set.of(), w.latest());
        assertEquals(1, w.eventCount());
    }

    @Test
    @DisplayName("c7.6 union=各次快照并集（代数尺，无 IO）")
    void unionIsAlgebraic() {
        McpToolChangeWatcher w = new McpToolChangeWatcher();
        w.onToolsChanged(List.of(tool("x")));
        w.onToolsChanged(List.of(tool("y"), tool("z")));
        w.onToolsChanged(List.of());
        assertEquals(Set.of("x", "y", "z"), w.union());
        assertEquals(Set.of(), w.latest());
        assertEquals(3, w.eventCount());
    }

    @Test
    @DisplayName("c7.7 null 帧防御：onToolsChanged(null) 不抛且落空集快照（后台线程防御尺）")
    void nullFrameSafe() {
        McpToolChangeWatcher w = new McpToolChangeWatcher();
        w.onToolsChanged(null);
        assertEquals(1, w.eventCount());
        assertEquals(Set.of(), w.latest());
    }

    @Test
    @DisplayName("c7.8 显式 consumer 直接线臂：自造回调收到 add 帧（consumer 与 watcher 并存语义）")
    void explicitConsumerArm() {
        CopyOnWriteArrayList<Integer> frames = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s = changeSession(lst -> frames.add(lst == null ? -1 : lst.size()), 600);
        try {
            s.client().initialize();
            long deadline = System.nanoTime() + 15_000_000_000L;
            while (frames.isEmpty() && System.nanoTime() < deadline) {
                sleepQuietly(200);
            }
            System.err.println("C78-DUMP frames=" + frames);
            assertFalse(frames.isEmpty(), "显式 consumer 应至少收到一次列表变化回调（union 尺：到达≥1，禁 ==N）");
            // 回调帧元素数≥1 或 -1（null）皆形态可见；核心=回调确实经管道到达。
            assertTrue(frames.stream().anyMatch(n -> n >= 1), "帧内容 dump: " + frames);
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
        }
    }

    /** 工厂显式出口（键位 false 仍接线）——机检 openWithConsumer 与 openManaged(false) 的分界。 */
    @Test
    @DisplayName("c7.9 openWithConsumer：键位 false 的 props 下显式出口仍接线（§6.2 出口分离）")
    void explicitBypassesKeyGate() {
        AtomicInteger hits = new AtomicInteger();
        McpClientSessionFactory factory = new McpClientSessionFactory(
                McpClientAssemblyFixture.props(true, true, 12000, 12000, false, false));
        McpLocalClient.Session s = factory.openWithConsumer(CHILD::add, lst -> hits.incrementAndGet());
        try {
            // 生产主类无演示线程：本尺不等待回调，只证出口可建会话（键位面不误伤显式接线能力）。
            s.client().initialize();
            assertEquals(0, hits.get(), "生产入口不制造 tools/list_changed 帧");
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
        }
    }

    private static Set<String> namesOf(McpSchema.ListToolsResult r) {
        Set<String> names = new java.util.LinkedHashSet<>();
        for (McpSchema.Tool t : r.tools()) {
            names.add(t.name());
        }
        return names;
    }

    private static McpSchema.Tool tool(String name) {
        return new McpSchema.Tool(name, null, null, null, null, null, null);
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
