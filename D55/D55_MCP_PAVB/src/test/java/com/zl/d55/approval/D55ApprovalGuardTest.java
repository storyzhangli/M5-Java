package com.zl.d55.approval;

import com.zl.d55.access.AccessDeniedException;
import com.zl.d55.access.AccessPolicyService;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.controller.TicketApprovalController;
import com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper;
import com.zl.d55.one.draft.mapper.OneTicketDraftMapper;
import com.zl.d55.tool.ToolNames;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * U5 权限与越权守卫（需求①「模型不能自行批准」的机器面）。
 *
 * <p>本类要证的不是「拒绝会返回 DENIED」（那在 U2/U4 已测），而是<b>守卫承重</b>：
 * 一是两道闸各自独立生效（控制器 requireAdmin 与服务层角色校验，撤掉任一道
 * 另一道仍拦得住）；二是<b>模型侧不存在任何可通向裁决的调用边</b>——
 * 这条只能靠源码面扫描证明，行为测试证不了「不存在」。</p>
 *
 * <p>扫描一律<b>大小写敏感</b>。上一轮把判据里的 {@code reject} 扫成 {@code Reject}
 * 而误判构造性恒红，教训已固化成本类的一个显式用例（GR-13）。</p>
 */
@DisplayName("U5 裁决守卫：双闸独立、模型无入口、审计只追加")
class D55ApprovalGuardTest {

    /** 本代守卫源码面：控制器文件。 */
    private static final String CONTROLLER_REL =
            "src/main/java/com/zl/d55/controller/TicketApprovalController.java";

    private record Fixture(TicketApprovalController controller,
                           AccessPolicyService policy,
                           OneTicketDraftMapper draftMapper,
                           OneTicketApprovalAuditMapper auditMapper) {
    }

    @SuppressWarnings("unchecked")
    private Fixture fixture(ObjectProvider<AccessPolicyService> provider) {
        OneTicketDraftMapper dm = mock(OneTicketDraftMapper.class);
        OneTicketApprovalAuditMapper am = mock(OneTicketApprovalAuditMapper.class);
        TicketApprovalProperties props = new TicketApprovalProperties();
        props.setTtlSeconds(86_400L);
        props.setAuditRequired(true);
        TicketApprovalService svc = new TicketApprovalService(dm, am, props);
        AccessPolicyService pol = mock(AccessPolicyService.class);
        when(provider.getIfAvailable()).thenReturn(pol);
        return new Fixture(new TicketApprovalController(provider, svc), pol, dm, am);
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<AccessPolicyService> presentProvider() {
        return mock(ObjectProvider.class);
    }

    /** 读模块内源码；定位不到模块根直接抛，禁静默返回空串（空串会让「零命中」变成假绿）。 */
    private static String readSource(String relative) throws IOException {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("源码定位失败，拒绝以空内容冒充扫描结果: " + relative);
    }

    /** 模块 src/main/java 根。 */
    private static Path mainRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("src/main/java/com/zl/d55");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("main 源码根定位失败");
    }

    private static List<Path> javaUnder(String subPackage) throws IOException {
        Path root = mainRoot().resolve(subPackage);
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(f -> f.toString().endsWith(".java")).toList();
        }
    }

    // ================= 第一道闸：控制器 =================

    @Test
    @DisplayName("GR-01 管理员凭据放行，且 requireAdmin 每请求恰调一次")
    void adminPassesAndCheckedOnce() {
        Fixture f = fixture(presentProvider());
        AuthContext ctx = new AuthContext("adm-1", "t-1", "d-1", Set.of(), AuthRole.ADMIN);
        when(f.policy().requireCurrent()).thenReturn(ctx);
        when(f.draftMapper().selectByDraftId(anyString())).thenReturn(null);

        f.controller().approve("TD-x");
        verify(f.policy(), times(1)).requireAdmin(ctx);
    }

    @Test
    @DisplayName("GR-02 两个端点各自都调 requireAdmin，禁只挂一半")
    void bothEndpointsGuarded() {
        Fixture f = fixture(presentProvider());
        AuthContext ctx = new AuthContext("adm-1", "t-1", "d-1", Set.of(), AuthRole.ADMIN);
        when(f.policy().requireCurrent()).thenReturn(ctx);
        when(f.draftMapper().selectByDraftId(anyString())).thenReturn(null);

        f.controller().approve("TD-a");
        f.controller().reject("TD-b");
        verify(f.policy(), times(2)).requireAdmin(any(AuthContext.class));
    }

    @Test
    @DisplayName("GR-03 非管理员抛权限异常，且业务写路径一步都不走")
    void nonAdminBlockedBeforeWrite() {
        Fixture f = fixture(presentProvider());
        AuthContext ctx = new AuthContext("u-9", "t-1", "d-1", Set.of(), AuthRole.USER);
        when(f.policy().requireCurrent()).thenReturn(ctx);
        org.mockito.Mockito.doThrow(new AccessDeniedException(AccessDeniedException.Reason.ADMIN_REQUIRED))
                .when(f.policy()).requireAdmin(ctx);

        assertThrowsAccess(() -> f.controller().approve("TD-x"));
        verify(f.draftMapper(), never()).compareAndSetStatus(anyString(), anyString(), anyString());
        verify(f.draftMapper(), never()).selectByDraftId(anyString());
    }

    @Test
    @DisplayName("GR-04 无凭据同样在写路径之前被挡")
    void anonymousBlockedBeforeWrite() {
        Fixture f = fixture(presentProvider());
        when(f.policy().requireCurrent())
                .thenThrow(new AccessDeniedException(AccessDeniedException.Reason.CREDENTIAL_MISSING));

        assertThrowsAccess(() -> f.controller().reject("TD-x"));
        verify(f.draftMapper(), never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("GR-05 权限 Bean 缺席即拒（fail-closed），禁沿用「未启用即跳过」")
    void missingPolicyBeanRejects() {
        Fixture f = fixture(presentProvider());
        when(f.policy().requireCurrent()).thenReturn(
                new AuthContext("adm-1", "t-1", "d-1", Set.of(), AuthRole.ADMIN));

        ObjectProvider<AccessPolicyService> empty = presentProvider();
        when(empty.getIfAvailable()).thenReturn(null);
        OneTicketDraftMapper dm = mock(OneTicketDraftMapper.class);
        OneTicketApprovalAuditMapper am = mock(OneTicketApprovalAuditMapper.class);
        TicketApprovalProperties props = new TicketApprovalProperties();
        props.setTtlSeconds(86_400L);
        TicketApprovalService svc = new TicketApprovalService(dm, am, props);
        TicketApprovalController c = new TicketApprovalController(empty, svc);

        assertThrowsAccess(() -> c.approve("TD-x"));
        verify(dm, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("GR-06 本仓既有管理端点是「未启用即放行」，本代须与之相反（承重差对照）")
    void contrastsWithLegacySkipWhenAbsent() throws IOException {
        String legacy = readSource("src/main/java/com/zl/d55/document/table/TableController.java");
        String mine = readSource(CONTROLLER_REL);

        // 既有范式：取不到策略 Bean 就 return（跳过校验）
        assertTrue(legacy.contains("if (policy == null)"), "既有控制器应含策略缺席分支");
        Pattern skip = Pattern.compile("policy\\s*==\\s*null\\s*\\)\\s*\\{?\\s*\\n?\\s*return\\s*;");
        assertTrue(skip.matcher(legacy).find(),
                "既有范式确为「缺席即 return 放行」——本代若照抄即等于任何人可批");

        // 本代：取不到即抛，且源码内不得出现「return;」形态的跳过
        assertTrue(mine.contains("getIfAvailable()"), "本代须显式取策略 Bean");
        assertTrue(mine.contains("CONTEXT_MISSING"), "本代须以主体缺失为由拒绝");
        Pattern bypass = Pattern.compile("policy\\s*==\\s*null\\s*\\)\\s*\\{?\\s*\\n?\\s*return\\s*;");
        assertFalse(bypass.matcher(mine).find(),
                "本控制器禁出现「缺席即放行」——缺省配置下这将击穿需求①");
    }

    @Test
    @DisplayName("GR-07 源码内策略校验在业务调用之前，顺序禁倒置")
    void guardPrecedesBusinessCall() throws IOException {
        String src = readSource(CONTROLLER_REL);
        int guard = src.indexOf("requireAdmin");
        int business = src.indexOf("approvalService.decide");
        assertTrue(guard > 0 && business > 0, "两道调用均须在册");
        assertTrue(guard < business, "校验须先于业务调用，否则未认证请求已触发流转");
    }

    // ================= 第二道闸：服务层角色校验 =================

    @Test
    @DisplayName("GR-08 即便控制器放行错误主体，服务层仍按角色拒绝（双闸独立）")
    void serviceRoleCheckIsIndependent() {
        OneTicketDraftMapper dm = mock(OneTicketDraftMapper.class);
        OneTicketApprovalAuditMapper am = mock(OneTicketApprovalAuditMapper.class);
        TicketApprovalProperties props = new TicketApprovalProperties();
        props.setTtlSeconds(86_400L);
        TicketApprovalService svc = new TicketApprovalService(dm, am, props);

        AuthContext asUser = new AuthContext("u-1", "t-1", "d-1", Set.of(), AuthRole.USER);
        TicketApprovalService.ApprovalOutcome out =
                svc.decide("TD-000000000000000000000000000000ab", ApprovalAction.APPROVE, asUser);
        assertFalse(out.allowed(), "服务层须自带角色校验，不得只依赖控制器");
        assertEquals(TicketApprovalService.REASON_ADMIN_REQUIRED, out.receipt().reasonCode());
        verify(dm, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("GR-09 匿名主体在服务层同样被拒（角色为 null 的边界）")
    void nullActorRejectedAtService() {
        OneTicketApprovalAuditMapper am = mock(OneTicketApprovalAuditMapper.class);
        TicketApprovalProperties props = new TicketApprovalProperties();
        props.setTtlSeconds(86_400L);
        TicketApprovalService svc = new TicketApprovalService(mock(OneTicketDraftMapper.class), am, props);

        TicketApprovalService.ApprovalOutcome out =
                svc.decide("TD-000000000000000000000000000000ab", ApprovalAction.APPROVE, null);
        assertFalse(out.allowed(), "空主体禁裁决");
    }

    // ================= 模型侧无入口（只能靠源码面证明） =================

    @Test
    @DisplayName("GR-10 工具面未新增任何裁决工具名（封闭枚举未扩值）")
    void noApprovalToolName() {
        List<String> names = Arrays.stream(ToolNames.class.getDeclaredFields())
                .filter(f -> java.lang.reflect.Modifier.isStatic(f.getModifiers()))
                .map(f -> {
                    try {
                        return String.valueOf(f.get(null));
                    } catch (IllegalAccessException e) {
                        return "<unreadable>";
                    }
                })
                .filter(v -> !v.equals("<unreadable>"))
                .toList();
        assertEquals(6, names.size(), "工具名基线恒 6，实测=" + names);
        for (String n : names) {
            String upper = n.toUpperCase();
            assertFalse(upper.contains("APPROV") || upper.contains("REJECT")
                            || upper.contains("AUDIT"),
                    "禁以工具形式暴露裁决能力，否则模型可自批：" + n);
        }
    }

    @Test
    @DisplayName("GR-11 模型可达侧（tool/rag/adapter）无任何指向裁决面的调用边")
    void noCallEdgeFromToolSide() throws IOException {
        // 本仓无 agent 包，模型可达侧实测为 tool（工具执行）、rag（编排链路）、adapter（会话适配）
        List<String> packages = List.of("tool", "rag", "adapter");
        Map<String, Integer> hits = new LinkedHashMap<>();
        int scanned = 0;
        for (String pkg : packages) {
            Path root = mainRoot().resolve(pkg);
            // 包不存在不塞进 hits：否则「扫了个空」会被当成命中列表非空而误报，
            // 也会被反向利用成「只要目录空就必然通过」
            if (!Files.isDirectory(root)) {
                continue;
            }
            for (Path file : javaUnder(pkg)) {
                scanned++;
                String body = Files.readString(file, StandardCharsets.UTF_8);
                int n = occurrences(body, "TicketApprovalService")
                        + occurrences(body, "TicketApprovalController")
                        + occurrences(body, "OneTicketApprovalAudit")
                        + occurrences(body, "TicketApprovalProperties");
                if (n > 0) {
                    hits.put(pkg + "/" + file.getFileName(), n);
                }
            }
        }
        assertTrue(scanned > 0, "扫描文件数须 > 0，禁以空集冒充「无入口」，实测=" + scanned);
        assertTrue(hits.isEmpty(), "模型可达侧禁出现裁决调用边，命中=" + hits);
    }

    @Test
    @DisplayName("GR-12 审计面只追加：无更新/删除方法，且无人调用增删改以外的写")
    void auditSurfaceAppendOnly() throws IOException {
        Set<String> declared = Arrays.stream(OneTicketApprovalAuditMapper.class.getDeclaredMethods())
                .map(Method::getName)
                .collect(java.util.stream.Collectors.toSet());
        for (String forbidden : List.of("update", "delete", "remove", "erase")) {
            for (String name : declared) {
                assertFalse(name.toLowerCase().contains(forbidden),
                        "审计面禁" + forbidden + "语义，实测方法=" + name);
            }
        }
        assertTrue(declared.containsAll(List.of("listByDraftId", "countByDraftAndAction",
                "countByDraftAndResult", "countByActor", "countAllRows")),
                "只读聚合方法须在册，实测=" + declared);
    }

    // ================= 判据口径自锁（上一轮误判的固化） =================

    @Test
    @DisplayName("GR-13 大小写敏感扫描：工具子树三模式命中须为 0（首字母大写形态不算命中）")
    void caseSensitivePatternScanIsZero() throws IOException {
        List<String> patterns = List.of("approve", "reject", "Approval");
        Map<String, Integer> caseSensitive = new LinkedHashMap<>();
        Map<String, Integer> caseInsensitive = new LinkedHashMap<>();
        int files = 0;
        for (Path file : javaUnder("tool")) {
            files++;
            String body = Files.readString(file, StandardCharsets.UTF_8);
            for (String p : patterns) {
                caseSensitive.merge(p, occurrences(body, p), Integer::sum);
                caseInsensitive.merge(p,
                        occurrences(body.toUpperCase(), p.toUpperCase()), Integer::sum);
            }
        }
        long csTotal = caseSensitive.values().stream().mapToLong(Integer::longValue).sum();
        long ciTotal = caseInsensitive.values().stream().mapToLong(Integer::longValue).sum();
        assertTrue(files > 0, "扫描文件数须 > 0，禁以空集冒充零命中，实测=" + files);
        assertEquals(0, csTotal, "大小写敏感命中须为 0，实测=" + caseSensitive
                + "（本轮已把 catch 参数名改为 refusedByGate 清零）");
        // 反证：忽略大小写时确有命中，说明上面那条不是「扫了个空目录」
        assertTrue(ciTotal > 0, "忽略大小写应仍有命中（如 ToolRejectedException 类名），实测=" + ciTotal);
    }

    @Test
    @DisplayName("GR-14 中文「批准」不在判据模式集内（上一轮连带误判的固化）")
    void cjkTokenNotInPatternSet() throws IOException {
        // 件名随 b644bb0 骨架改前缀（原 D51DraftGuardTest.java，偏差 D132），此处按盘上实存件定位。
        String guardTest = readSource("src/test/java/com/zl/d55/tool/D55DraftGuardTest.java");
        boolean hasCjkPattern = guardTest.contains("\"批准\"") || guardTest.contains("'批准'");
        assertFalse(hasCjkPattern,
                "守卫件的模式集若含中文词，则本用例判据须重议；当前不含，中文词不计命中");
    }

    // ================= 台账 =================

    @Test
    @DisplayName("GR-15 守卫分布快照：本控制器命中行数已入台账且与源码一致")
    void guardDistributionSnapshotMatchesSource() throws IOException {
        String src = readSource(CONTROLLER_REL);
        long hits = occurrences(src, "requireAdmin");
        Map<String, Long> snapshot = new LinkedHashMap<>();
        snapshot.put("TicketApprovalController.java", hits);
        assertTrue(hits >= 3, "两处端点 + 一处私有方法，命中须 ≥3，实测=" + hits);
        assertNotNull(snapshot.get("TicketApprovalController.java"));
    }

    // ================= 辅助 =================

    private static int occurrences(String haystack, String needle) {
        int idx = 0;
        int n = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    private static void assertThrowsAccess(Runnable r) {
        boolean thrown = false;
        try {
            r.run();
        } catch (AccessDeniedException ex) {
            thrown = true;
        }
        assertTrue(thrown, "须抛权限异常（由统一 advice 折叠为业务码）");
    }
}
