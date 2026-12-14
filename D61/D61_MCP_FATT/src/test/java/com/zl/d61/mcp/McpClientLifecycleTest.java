/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R01] 测试类 #2/11（§9.1）：C2 状态机与既有入口回归（禁 import LifecycleInitializer——D210）。
package com.zl.d61.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D60「Spring AI MCP Client 集成」（2026-12）。
 * 判据来源：任务书 C2 状态表、§9.1-#2、DoD-1（既有 4 入口签名零变化，反射对照）。
 *
 * <p>状态断言只用公开 API（{@code isInitialized()} / {@code getCurrentInitializationResult()}）；
 * 本类不发起完整握手（握手帧证据属 #3），故全部断言在"未 initialize"侧完成——
 * 唯一例外是 INIT_FAILED 形态：直接 ProcessBuilder 复用 {@code serverParameters} 的
 * argv 构造（该"守卫断言与实际拉起共用同一构造逻辑"的设计意图正是本用例的合法性来源），
 * 取进程<b>真实退出码 2</b> 作 C2 表 INIT_FAILED 行的硬证。</p>
 */
class McpClientLifecycleTest {

    /** DoD-1：既有 4 公开入口签名逐一对照（launch×2、newSession×1、serverParameters×1 + Session record）。 */
    @Test
    @DisplayName("l1 既有 4 入口签名零变化（反射对照 DoD-1）")
    void legacyEntrySignaturesUnchanged() throws NoSuchMethodException {
        Method launch0 = McpLocalClient.class.getMethod("launch");
        assertEquals(McpSyncClient.class, launch0.getReturnType());
        Method launch2 = McpLocalClient.class.getMethod("launch", List.class, java.util.function.Consumer.class);
        assertEquals(McpSyncClient.class, launch2.getReturnType());
        Method newSession2 = McpLocalClient.class.getMethod("newSession", List.class, java.util.function.Consumer.class);
        assertEquals(McpLocalClient.Session.class, newSession2.getReturnType());
        Method serverParameters = McpLocalClient.class.getMethod("serverParameters",
                String.class, String.class, List.class);
        assertEquals(io.modelcontextprotocol.client.transport.ServerParameters.class,
                serverParameters.getReturnType());
        // Session 组件对不变（client+transport）。
        assertNotNull(McpLocalClient.Session.class.getMethod("client"));
        assertNotNull(McpLocalClient.Session.class.getMethod("transport"));
    }

    @Test
    @DisplayName("l2 CLIENT_TIMEOUT 常量未漂移（12s，C3 表值）")
    void clientTimeoutConstantUnchanged() {
        assertEquals(Duration.ofSeconds(12), McpLocalClient.CLIENT_TIMEOUT);
    }

    @Test
    @DisplayName("l3 build 后未握手态：isInitialized=false（PROCESS_UP_NOT_INITIALIZED 判定 API）")
    void builtClientIsNotInitialized() {
        McpLocalClient.Session session =
                McpLocalClient.newSession(List.of(), null, Duration.ofMillis(1500), Duration.ofMillis(1500), null);
        try {
            assertFalse(session.client().isInitialized());
            assertEquals("state=NOT_INITIALIZED", McpClientDiagnostics.describe(session.client()));
        } finally {
            // 未 spawn 会话（本臂从不 initialize）：close 即足；awaitForExit 对
            // process==null 的 SDK transport 裸 NPE（D224-1）——S147 仅约束已 spawn 臂。
            session.client().closeGracefully();
        }
    }

    @Test
    @DisplayName("l4 五参重载 null 回落既有默认（行为恒等面，DoD-1 javadoc 判据）")
    void overloadNullsFallBackToDefaults() {
        McpLocalClient.Session viaLegacy =
                McpLocalClient.newSession(List.of(), null);
        McpLocalClient.Session viaOverload =
                McpLocalClient.newSession(List.of(), null, null, null, null);
        try {
            assertEquals(viaLegacy.client().isInitialized(), viaOverload.client().isInitialized());
            assertEquals("state=NOT_INITIALIZED", McpClientDiagnostics.describe(viaOverload.client()));
        } finally {
            viaLegacy.client().closeGracefully();
            viaOverload.client().closeGracefully();
        }
    }

    /** C2 表 INIT_FAILED 行唯一冻结判据：子进程 exit=2（关态拒启）。退出码只有直跑进程可取——
     *  transport 不暴露 exit code，故本用例走 ProcessBuilder + 同一 serverParameters 构造。 */
    @Test
    @DisplayName("l5 INIT_FAILED：关态子进程退出码恰为 2（C2 冻结判据）")
    void disabledChildExitsWithCodeTwo() throws IOException, InterruptedException {
        var params = McpLocalClient.serverParameters(McpLocalClient.currentJavaExecutable(),
                McpLocalClient.currentClasspath(), List.of("-Dd61.mcp.enabled=false"));
        ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(
                java.util.stream.Stream.concat(java.util.stream.Stream.of(params.getCommand()),
                        params.getArgs().stream()).toList()));
        pb.redirectErrorStream(true);
        Process child = pb.start();
        int exit = child.waitFor(30, TimeUnit.SECONDS) ? child.exitValue() : -1;
        assertEquals(2, exit, "关态拒启必须 exit=2（McpLocalServerMain 铁律）");
    }

    @Test
    @DisplayName("l6 currentJavaExecutable 指向真实存在的 java")
    void javaExecutableResolves() {
        String exe = McpLocalClient.currentJavaExecutable();
        assertNotNull(exe);
        // D205 豁免件自身的存在性判据（不新增 File API，走 NIO 判存在）。
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of(exe)), "应命中当前 JDK: " + exe);
    }

    @Test
    @DisplayName("l7 serverParameters argv 结构：-cp 先行、enabled=true、主类最后 + 主类注入重载生效")
    void argvStructureAndMainClassInjection() {
        var def = McpLocalClient.serverParameters("javaX", "cpY", List.of("-Dk=v"));
        List<String> argv = def.getArgs();
        assertEquals("javaX", def.getCommand());
        assertEquals("-cp", argv.get(0));
        assertEquals("cpY", argv.get(1));
        assertTrue(argv.contains("-Dd61.mcp.enabled=true"));
        assertTrue(argv.contains("-Dk=v"), "extra 注入位必须进 argv");
        assertEquals(McpLocalServerMain.class.getName(), argv.get(argv.size() - 1));
        var injected = McpLocalClient.serverParameters("javaX", "cpY", List.of(),
                McpTestServerMain.class.getName());
        assertEquals(McpTestServerMain.class.getName(), injected.getArgs().get(injected.getArgs().size() - 1));
    }

    @Test
    @DisplayName("l8 describe null-client 形态与 Session 成对句柄语义")
    void describeNullAndSessionPairing() {
        assertEquals("state=NULL_CLIENT", McpClientDiagnostics.describe(null));
        McpLocalClient.Session s = McpLocalClient.newSession(List.of(), null);
        try {
            assertNotNull(s.client());
            assertNotNull(s.transport());
        } finally {
            s.client().closeGracefully();
        }
    }
}
