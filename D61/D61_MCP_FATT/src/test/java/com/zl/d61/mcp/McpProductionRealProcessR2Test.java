/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R2] 测试类 #3（gate d61.r2.process=true）：生产 McpLocalServerMain 真子进程装配形态——
// 需求①（真实委派件+复用执行链）、③（Server 收单/治理执行/结果回传的真实两进程链）、
// ④（断连/握手超时/服务不可用/工具清单生产形态变更感知）、⑤（宿主带外身份三态）。
package com.zl.d61.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 前置条件（run-config 在册，缺前置即红不静默）：
 * ① MySQL/Redis 在听（生产装配最小容器依赖）；② {@code D61R2Seed seed} 已执行
 * （p2/p3 依赖 d61r2e2esess0001 夹具行；p7 依赖 d61r2e2asess001 admin 自有夹具行）；
 * ③ p8 三态拒绝臂依赖 one_auth_principal 存量 d55e2e{User,Admin,Dis,Exp} 行（R1 基线探针在册）。
 *
 * <p>子进程侧注入通道 = {@code app.mcp.client.args} 键（D234 兑现）——bind 键经 argv
 * 交生产装配，P1 侧 props 只承载超时带。</p>
 */
@EnabledIfSystemProperty(named = "d61.r2.process", matches = "true")
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class McpProductionRealProcessR2Test {

    private static final String USER = "d55e2eUser";
    private static final String TENANT = "D55E2E";
    private static final String SESS = "d61r2e2esess0001";

    /** 生产装配基线 props：宽超时带（Spring 启动 ~10s）+ 桥双开（尺4 联动）。 */
    private static McpLocalProperties prod(String bindUser, String bindTenant, String bindSession) {
        McpLocalProperties p = new McpLocalProperties();
        p.setEnabled(true);
        p.getServer().setRequestTimeoutMs(120_000);
        p.getClient().setRequestTimeoutMs(30_000);
        p.getClient().setInitializationTimeoutMs(30_000);
        p.getClient().setSpawnWaitMs(30_000);
        p.getClient().setDialogBridgeEnabled(true);
        p.getDeviceTool().setEnabled(true);
        StringBuilder args = new StringBuilder("-Dd61.mcp.device-tool.enabled=true");
        if (bindUser != null) {
            args.append(" -Dd61.mcp.device-tool.bind-user-id=").append(bindUser);
        }
        if (bindTenant != null) {
            args.append(" -Dd61.mcp.device-tool.bind-tenant-id=").append(bindTenant);
        }
        if (bindSession != null) {
            args.append(" -Dd61.mcp.device-tool.bind-session-id=").append(bindSession);
        }
        p.getClient().setArgs(args.toString());
        return p;
    }

    /** 开会话+握手+构桥的共享形（每臂独立子进程，臂间零共享——身份不同进程即不同）。 */
    private static McpDialogToolBridge openBridge(McpLocalProperties p, List<String> stderrSink) {
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        McpLocalClient.Session s = f.open(stderrSink::add);
        s.client().initialize();
        return new McpDialogToolBridge(p, s);
    }

    @Test
    @DisplayName("p1 生产装配子进程：tools 恰 {one_line, get_device_status} 两件 + 装配实锤行")
    void productionAssemblyExposesTwoTools() {
        List<String> err = new CopyOnWriteArrayList<>();
        McpDialogToolBridge bridge = openBridge(prod(USER, TENANT, SESS), err);
        try {
            Set<String> names = bridge.exposedToolNames();
            System.err.println("P1-DUMP tools=" + names);
            assertEquals(Set.of(McpLocalSpec.TOOL_NAME, McpDialogToolBridge.BRIDGE_TOOL_NAME), names);
            assertTrue(err.stream().anyMatch(l -> l.contains("production-assembled")),
                    "子进程 stderr 必须呈现生产装配实锤行");
        } finally {
            bridge.close();
        }
    }

    @Test
    @DisplayName("p2 治理真执行：seed 会话投影命中 DEV-A1（真 MySQL 链，SUCCESS+matched）")
    void seededHistoryHitsThroughGovernance() {
        List<String> err = new CopyOnWriteArrayList<>();
        McpDialogToolBridge bridge = openBridge(prod(USER, TENANT, SESS), err);
        try {
            McpDialogToolBridge.BridgeResult r = bridge.callDeviceStatus(
                    Map.of("deviceSerial", "DEV-A1"));
            System.err.println("P2-DUMP outcome=" + r.outcome() + " payload=" + r.payloadJson());
            assertEquals(com.zl.d61.tool.ToolOutcome.SUCCESS, r.outcome());
            assertTrue(r.payloadJson().contains("DEV-A1"));
        } finally {
            bridge.close();
        }
    }

    @Test
    @DisplayName("p5 越权目标 DEV-B7（USER scopes=[DEV-A1]）→ DENIED 4030 真裁决透出（禁降级）")
    void outOfScopeDenied() {
        List<String> err = new CopyOnWriteArrayList<>();
        McpDialogToolBridge bridge = openBridge(prod(USER, TENANT, SESS), err);
        try {
            McpDialogToolBridge.BridgeResult r = bridge.callDeviceStatus(
                    Map.of("deviceSerial", "DEV-B7"));
            System.err.println("P5-DUMP outcome=" + r.outcome() + " code=" + r.errorCode());
            assertEquals(com.zl.d61.tool.ToolOutcome.DENIED, r.outcome());
            assertEquals("4030", r.errorCode());
        } finally {
            bridge.close();
        }
    }

    @Test
    @DisplayName("p6 伪造身份入 arguments：closed schema 校验层整包拒绝（4001，比剥离更前置），伪造值零回显")
    void forgedIdentityInArgumentsIsStripped() {
        List<String> err = new CopyOnWriteArrayList<>();
        McpDialogToolBridge bridge = openBridge(prod(USER, TENANT, SESS), err);
        try {
            McpDialogToolBridge.BridgeResult r = bridge.callDeviceStatus(Map.of(
                    "deviceSerial", "DEV-A1",
                    "userId", "attacker-admin",
                    "role", "ADMIN",
                    "tenantId", "OTHER",
                    "principal", Map.of("userId", "x")));
            System.err.println("P6-DUMP outcome=" + r.outcome() + " code=" + r.errorCode());
            // r13 现行为定案：T1 schema additionalProperties=false，未知键在 ToolInputValidator
            // 即整包 INVALID_ARGS(4001)——模型侧根本没有"带身份键还跑通"的路径，
            // fail-closed 前置化满足任务书⑤（身份不进参数面），禁按"剥离后放行"预期放宽。
            assertEquals(com.zl.d61.tool.ToolOutcome.INVALID_ARGS, r.outcome(),
                    "伪造键必须被校验层拒绝（绑定身份 d55e2eUser 单源）");
            assertTrue(!r.payloadJson().contains("attacker-admin")
                            && !r.payloadJson().contains("OTHER"),
                    "伪造值禁回显/禁生效");
        } finally {
            bridge.close();
        }
    }

    @Test
    @DisplayName("p7 ADMIN 通配绑定（自有会话）：DEV-B7 过授权进查询，窗口无该号 → EMPTY；归属守卫另证")
    void adminWildcardBinding() {
        List<String> err = new CopyOnWriteArrayList<>();
        // r13 现行为定案：绑定会话 d61r2e2esess0001 属 d55e2eUser，ADMIN 跨用户读取被
        // requireOwnedSession 归属闸 DENIED——这是正确治理语义（会话所有权优先于角色通配）。
        // 故通配授权臂改用 admin 名下 seed 会话（d61r2e2asess001，窗口只含 DEV-B9）。
        McpDialogToolBridge bridge = openBridge(prod("d55e2eAdmin", TENANT, "d61r2e2asess001"), err);
        try {
            McpDialogToolBridge.BridgeResult cross = bridge.callDeviceStatus(
                    Map.of("deviceSerial", "DEV-A1"));
            // 通配 + 自有会话窗口（DEV-B9）→ 查 DEV-A1 授权过、投影无命中 → EMPTY
            System.err.println("P7-DUMP outcome=" + cross.outcome());
            assertEquals(com.zl.d61.tool.ToolOutcome.EMPTY, cross.outcome(),
                    "ADMIN 通配下 DEV-A1 应过授权进查询（EMPTY=自有窗口无命中，非拒绝）");
        } finally {
            bridge.close();
        }
    }

    // ===== 需求⑤三态拒绝臂 + 需求④异常族（服务不可用形态） =====

    /** 拒启共证：initialize 必炸 + stderr 尾部含拒绝原因 + 进程已退（不残留）。 */
    private void assertRefusedSpawn(McpLocalProperties p, String expectedStderrFragment, String tag) {
        List<String> err = new CopyOnWriteArrayList<>();
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        McpLocalClient.Session s = f.open(err::add);
        try {
            RuntimeException init = assertThrows(RuntimeException.class, () -> s.client().initialize());
            System.err.println(tag + "-DUMP initFail=" + init.getClass().getName()
                    + " message=" + init.getMessage());
            long deadline = System.currentTimeMillis() + 15_000;
            boolean reasonSeen = false;
            while (System.currentTimeMillis() < deadline && !reasonSeen) {
                reasonSeen = err.stream().anyMatch(l -> l.contains(expectedStderrFragment));
                if (!reasonSeen) {
                    Thread.sleep(200);
                }
            }
            assertTrue(reasonSeen, tag + " 子进程 stderr 须含拒启原因 [" + expectedStderrFragment
                    + "]，实收=" + err);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ie);
        } finally {
            try {
                s.client().closeGracefully();
            } catch (RuntimeException ignore) {
                // 进程已拒启，关闭路径异常属预期面。
            }
            s.transport().awaitForExit();
        }
    }

    @Test
    @DisplayName("p8 停用身份 d55e2eDis（enabled=0）→ 权威表无可用行 → exit(4) 拒启")
    void disabledPrincipalRefusesSpawn() {
        assertRefusedSpawn(prod("d55e2eDis", TENANT, SESS), "production assembly refused", "P8");
    }

    @Test
    @DisplayName("p9 过期身份 d55e2eExp（2020 已过期）→ 同闸拒绝（三态归一 fail-closed）")
    void expiredPrincipalRefusesSpawn() {
        assertRefusedSpawn(prod("d55e2eExp", TENANT, SESS), "production assembly refused", "P9");
    }

    @Test
    @DisplayName("p10 无 bind 键（enabled 开而身份未绑）→ exit(4) 且理由含 bind-user-id（任务书⑤）")
    void missingBindRefusesSpawn() {
        assertRefusedSpawn(prod(null, null, null), "bind-user-id", "P10");
    }

    // ===== 需求④：断连 / 握手超时 / 不可用 / 清单变更（生产形态） =====

    @Test
    @DisplayName("a1 断连：装配会话建立后子进程关闭，再 call → BACKEND_FAIL 5000 fail-closed")
    void disconnectFailsClosed() {
        List<String> err = new CopyOnWriteArrayList<>();
        McpLocalProperties p = prod(USER, TENANT, SESS);
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        McpLocalClient.Session s = f.open(err::add);
        s.client().initialize();
        McpDialogToolBridge bridge = new McpDialogToolBridge(p, s);
        // 先证链路是活的（断连臂的对照前置）：正常 call 必须 SUCCESS。
        assertEquals(com.zl.d61.tool.ToolOutcome.SUCCESS,
                bridge.callDeviceStatus(Map.of("deviceSerial", "DEV-A1")).outcome());
        s.client().closeGracefully();
        s.transport().awaitForExit();
        McpDialogToolBridge.BridgeResult r = bridge.callDeviceStatus(Map.of("deviceSerial", "DEV-A1"));
        System.err.println("A1-DUMP outcome=" + r.outcome() + " exc=" + r.transportException());
        assertEquals(com.zl.d61.tool.ToolOutcome.BACKEND_FAIL, r.outcome());
        assertNotNull(r.transportException(), "传输性失败须可与业务性失败区分（C9 行）");
        McpClientAssemblyFixture.reapStrayD61Children("a1");
    }

    @Test
    @DisplayName("a2 握手超时：init-timeout 1000ms < Spring 启动耗时 → initialize 必炸（超时臂）")
    void initializationTimeout() {
        McpLocalProperties p = prod(USER, TENANT, SESS);
        p.getClient().setRequestTimeoutMs(20_000);
        p.getClient().setInitializationTimeoutMs(1_000);
        p.getClient().setSpawnWaitMs(500);
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        List<String> err = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s = f.open(err::add);
        try {
            RuntimeException timeout = assertThrows(RuntimeException.class, () -> s.client().initialize());
            System.err.println("A2-DUMP timeout=" + timeout.getClass().getName()
                    + " message=" + timeout.getMessage());
        } finally {
            try {
                s.client().closeGracefully();
            } catch (RuntimeException ignore) {
                // 超时臂进程可能仍活着——由下面的显式销毁收口。
            }
            s.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD61Children("a2");
        }
    }

    @Test
    @DisplayName("a3 服务不可用：javaExecutable 指向不存在路径 → initialize 失败（启动即炸）")
    void unavailableService() {
        McpLocalProperties p = prod(USER, TENANT, SESS);
        p.getClient().setJavaExecutable("D:\\d61r2-no-such\\bin\\java.exe");
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        List<String> err = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s = f.open(err::add);
        RuntimeException fail = assertThrows(RuntimeException.class, () -> s.client().initialize());
        System.err.println("A3-DUMP unavailable=" + fail.getClass().getName()
                + " message=" + fail.getMessage());
    }

    @Test
    @DisplayName("c1 生产形态清单变更感知：同键位二次拉起，device-tool 开/闭两进程工具集合差恰一件")
    void capabilitySnapshotDelta() {
        List<String> errA = new CopyOnWriteArrayList<>();
        McpDialogToolBridge bridgeA = openBridge(prod(USER, TENANT, SESS), errA);
        Set<String> onSet;
        try {
            onSet = bridgeA.exposedToolNames();
        } finally {
            bridgeA.close();
        }
        McpLocalProperties pOff = prod(USER, TENANT, SESS);
        // 关闭态：不带 device-tool 注入（args 清空——ServerMain 走 R01 恒等三参分支）。
        pOff.getClient().setArgs("");
        pOff.getDeviceTool().setEnabled(false);
        pOff.getClient().setDialogBridgeEnabled(false);
        List<String> errB = new CopyOnWriteArrayList<>();
        McpClientSessionFactory fb = new McpClientSessionFactory(pOff);
        McpLocalClient.Session sB = fb.open(errB::add);
        sB.client().initialize();
        Set<String> offSet;
        try {
            // r13 现行为定案：关闭态桥开关未开，桥件构造 DISABLED（fail-closed 正确）——
            // 清单对照臂不借桥，直发 SDK 原生 tools/list 读服务端暴露面（集合尺语义等价）。
            offSet = sB.client().listTools().tools().stream()
                    .map(io.modelcontextprotocol.spec.McpSchema.Tool::name)
                    .collect(java.util.stream.Collectors.toSet());
        } finally {
            if (Boolean.TRUE.equals(sB.client().isInitialized())) {
                sB.client().closeGracefully();
                sB.transport().awaitForExit();
            }
        }
        System.err.println("C1-DUMP on=" + onSet + " off=" + offSet);
        assertEquals(Set.of(McpLocalSpec.TOOL_NAME), offSet, "关闭态恒等 R01 单件");
        assertEquals(1, onSet.size() - offSet.size(), "生产形态服务端暴露面差异恰=委派件一件");
        assertTrue(onSet.contains(McpDialogToolBridge.BRIDGE_TOOL_NAME));
    }

    @Test
    @DisplayName("w1 生产形态零监听负断言：tools-changed 关 → watcher 不接线且计数恒 0")
    void watcherZeroListenInProductionForm() {
        McpLocalProperties p = prod(USER, TENANT, SESS);
        p.getClient().setToolsListChangedEnabled(false);
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        McpClientSessionFactory.Managed m = f.openManaged(msg -> { });
        try {
            m.session().client().initialize();
            assertEquals(false, m.consumerAttached(), "关闭态不接线（§9.3 负向 2 生产形态）");
            assertEquals(0, m.watcher().eventCount());
        } finally {
            m.session().client().closeGracefully();
            m.session().transport().awaitForExit();
        }
    }
}
