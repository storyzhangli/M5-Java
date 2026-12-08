package com.zl.d55.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.*;
import com.zl.d55.common.ResultCode;
import com.zl.d55.controller.TicketApprovalController;
import com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper;
import com.zl.d55.one.draft.mapper.OneTicketDraftMapper;
import com.zl.d55.one.draft.po.OneTicketApprovalAuditPO;
import com.zl.d55.one.draft.po.OneTicketDraftPO;
import com.zl.d55.tool.draft.TicketDraftStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * U4 审核 API（需求①②的对外形状 + H36 身份面）。
 *
 * <p>用 standalone MockMvc 而非纯反射调用控制器：本类要证明的是
 * 「异常折叠成哪个业务码」这条链真的通——403 走统一 advice 折成权限族码、
 * 审计不可用走局部 handler 折成专用码。手工调方法然后断言抛了某种异常，
 * 证明不了调用方实际看到的码值。</p>
 *
 * <p>全仓既有测试零 MockMvc，本类是第一处；刻意不启容器（不依赖真库真 PG），
 * 保证这一层可离线复跑。</p>
 */
@DisplayName("U4 审核端点：响应码族、越权折叠与零请求体")
class D55ApprovalApiTest {

    private static final String DRAFT = "TD-aaaa000011112222333344445555ffff";
    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
    private static final long TTL = 86_400L;

    private OneTicketDraftMapper draftMapper;
    private OneTicketApprovalAuditMapper auditMapper;
    private AccessPolicyService policy;
    private ObjectProvider<AccessPolicyService> provider;
    private TicketApprovalService service;
    private MockMvc mvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        draftMapper = mock(OneTicketDraftMapper.class);
        auditMapper = mock(OneTicketApprovalAuditMapper.class);
        policy = mock(AccessPolicyService.class);
        provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(policy);

        TicketApprovalProperties props = new TicketApprovalProperties();
        props.setTtlSeconds(TTL);
        props.setAuditRequired(true);
        service = new TicketApprovalService(draftMapper, auditMapper, props);

        mvc = MockMvcBuilders
                .standaloneSetup(new TicketApprovalController(provider, service))
                .setControllerAdvice(new AccessDeniedAdvice(new AccessProperties()))
                .build();
    }

    private AuthContext admin() {
        return new AuthContext("adm-1", "t-1", "d-1", Set.of(), AuthRole.ADMIN);
    }

    /**
     * 未过期起始时刻。
     *
     * <p>刻意基于<b>真实</b> now 派生而非固定常量：API 层不注入时钟（时钟是服务端事实，
     * 可注入等于把过期判定交给调用方），因此测试若用固定时刻造过期态，
     * 会随真实时间推移而失真——本轮 AP-06 正是因此得到 4090 而非 4091。</p>
     */
    private static Instant fresh() {
        return Instant.now().minusSeconds(60);
    }

    /** 已越过时限的起始时刻（同样基于真实 now 派生）。 */
    private static Instant stale() {
        return Instant.now().minusSeconds(TTL + 120);
    }

    private void stubPending(TicketDraftStatus status, Instant createdAt) {
        OneTicketDraftPO po = new OneTicketDraftPO();
        po.setId(7L);
        po.setDraftId(DRAFT);
        po.setDraftKey("k-api-0001");
        po.setUserId("u-1");
        po.setDraftStatus(status.name());
        po.setCreatedAt(createdAt == null ? null
                : LocalDateTime.ofInstant(createdAt, ZoneId.systemDefault()));
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(po);
    }

    private void allowAdmin() {
        when(policy.requireCurrent()).thenReturn(admin());
        // requireAdmin 为 void，默认不抛即放行
    }

    // ================= 成功路径 =================

    @Test
    @DisplayName("AP-01 裁决为准返回成功码并带留痕快照")
    void approveSuccess() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, fresh());
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.SUCCESS.getCode()))
                .andExpect(jsonPath("$.data.result").value("ALLOWED"))
                .andExpect(jsonPath("$.data.toStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data.fromStatus").value("PENDING_APPROVAL"));
    }

    @Test
    @DisplayName("AP-02 裁决不予返回成功码且目标态为另一终态")
    void rejectSuccess() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, fresh());
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/reject", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.SUCCESS.getCode()))
                .andExpect(jsonPath("$.data.action").value("REJECT"))
                .andExpect(jsonPath("$.data.toStatus").value("REJECTED"));
    }

    @Test
    @DisplayName("AP-03 响应遵循全仓 HTTP 200 + 业务码契约（禁真发 4xx/5xx 状态行）")
    void alwaysHttpTwoHundred() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.APPROVED, fresh());
        // 业务失败仍走 HTTP 200，差异只在 code 字段——这是本仓既有对外契约
        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.TICKET_DRAFT_CONFLICT.getCode()));
    }

    // ================= 五类响应码逐型实测 =================

    @Test
    @DisplayName("AP-04 草稿不存在返回「不存在」码，不被冲突码掩盖")
    void notFound() throws Exception {
        allowAdmin();
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(null);

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.TICKET_DRAFT_NOT_FOUND.getCode()))
                .andExpect(jsonPath("$.data.reasonCode").value("DRAFT_NOT_FOUND"));
    }

    @Test
    @DisplayName("AP-05 重复裁决返回冲突码")
    void duplicate() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.REJECTED, fresh());

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.TICKET_DRAFT_CONFLICT.getCode()))
                .andExpect(jsonPath("$.data.reasonCode").value("ALREADY_DECIDED"));
    }

    @Test
    @DisplayName("AP-06 过期草稿返回独立过期码（与冲突码可分辨）")
    void expired() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, stale());

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.TICKET_DRAFT_EXPIRED.getCode()))
                .andExpect(jsonPath("$.data.reasonCode").value("DRAFT_EXPIRED"));
    }

    @Test
    @DisplayName("AP-07 非管理员凭据由统一 advice 折叠为权限族码，且拒绝已留痕")
    void forbidden() throws Exception {
        AccessProperties ap = new AccessProperties();
        when(policy.requireCurrent()).thenReturn(new AuthContext("u-2", "t-1", "d-1", Set.of(), AuthRole.USER));
        org.mockito.Mockito.doThrow(new AccessDeniedException(AccessDeniedException.Reason.ADMIN_REQUIRED))
                .when(policy).requireAdmin(any(AuthContext.class));

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ap.getDenyCode()));

        ArgumentCaptorCheck.apCalled(auditMapper, "ADMIN_REQUIRED");
    }

    @Test
    @DisplayName("AP-08 无凭据同样折叠为权限族码（与 403 同码，防凭据枚举探测）")
    void unauthenticated() throws Exception {
        AccessProperties ap = new AccessProperties();
        when(policy.requireCurrent()).thenThrow(new AccessDeniedException(
                AccessDeniedException.Reason.CREDENTIAL_MISSING));

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ap.getDenyCode()));
    }

    @Test
    @DisplayName("AP-09 审计不可用返回专用码而非通用系统错误码（报警可分辨）")
    void auditUnavailableGetsDedicatedCode() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, fresh());
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);
        when(auditMapper.insert(any(OneTicketApprovalAuditPO.class)))
                .thenThrow(new RuntimeException("audit store unreachable"));

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.APPROVAL_AUDIT_UNAVAILABLE.getCode()));
    }

    @Test
    @DisplayName("AP-10 审计不可用时业务码不得回落成功码（静默路径必须堵死）")
    void auditFailureNeverLooksSuccessful() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, fresh());
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);
        when(auditMapper.insert(any(OneTicketApprovalAuditPO.class))).thenThrow(new RuntimeException("x"));

        MvcResult r = mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk()).andReturn();
        int code = new ObjectMapper().readTree(r.getResponse().getContentAsString()).get("code").asInt();
        assertTrue(code != ResultCode.SUCCESS.getCode(), "审计失败禁回成功码，实测=" + code);
    }

    // ================= fail-closed（本代最重要的安全分支） =================

    @Test
    @DisplayName("AP-11 权限体系未启用时裁决端点拒绝，禁沿用表面「未启用即跳过」的放行")
    void failClosedWhenAccessDisabled() throws Exception {
        when(provider.getIfAvailable()).thenReturn(null);

        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(new AccessProperties().getDenyCode()));

        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
        // 且这次拒绝本身必须留痕
        verify(auditMapper).insert(any(OneTicketApprovalAuditPO.class));
    }

    @Test
    @DisplayName("AP-12 fail-closed 分支留痕的原因码为「主体缺失」")
    void failClosedRecordsContextMissing() throws Exception {
        when(provider.getIfAvailable()).thenReturn(null);
        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/reject", DRAFT)).andExpect(status().isOk());

        ArgumentCaptorCheck.apCalled(auditMapper, TicketApprovalService.REASON_CONTEXT_MISSING);
    }

    // ================= H36 身份面 =================

    @Test
    @DisplayName("AP-13 两个端点皆零请求体，身份字段无处可夹带")
    void noRequestBodyOnBothEndpoints() {
        List<Method> pub = Arrays.stream(TicketApprovalController.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class))
                .toList();
        assertEquals(2, pub.size(), "裁决端点数须为 2，实测=" + pub.size());
        for (Method m : pub) {
            for (Parameter p : m.getParameters()) {
                assertTrue(p.getAnnotation(GetMapping.class) == null, "禁 GET");
                assertTrue(p.getAnnotation(RequestBody.class) == null,
                        m.getName() + " 禁带请求体（身份字段无从夹带）");
            }
        }
    }

    @Test
    @DisplayName("AP-14 端点入参类型只有路径变量一种，身份字段无从夹带")
    void controllerParamsArePathVariablesOnly() {
        for (Method m : TicketApprovalController.class.getDeclaredMethods()) {
            if (!m.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class)) {
                continue;
            }
            for (Parameter p : m.getParameters()) {
                assertTrue(p.getAnnotation(PathVariable.class) != null,
                        m.getName() + " 的入参须全为路径变量，实测多出一个 " + p.getType().getSimpleName());
                assertEquals(String.class, p.getType(),
                        "路径变量只能是标识串，禁收对象型入参（对象即身份字段载体）");
            }
            assertTrue(m.getParameterCount() == 1,
                    m.getName() + " 入参个数须恰 1（仅 draftId），实测=" + m.getParameterCount());
        }
    }

    // ================= 路由与台账 =================

    @Test
    @DisplayName("AP-15 两个端点均可路由（405 说明映射形状错，404 说明前缀错）")
    void bothRoutesRegistered() throws Exception {
        allowAdmin();
        stubPending(TicketDraftStatus.PENDING_APPROVAL, fresh());
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);
        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/reject", DRAFT))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("AP-16 禁以 GET 触发裁决（写操作不得可被预取/爬虫触发）")
    void rejectGetVerb() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/ticket/drafts/{draftId}/approve", DRAFT))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("AP-17 空白标识按参数错误码拒，禁拼出全表更新形状的语句")
    void blankPathRejected() throws Exception {
        allowAdmin();
        mvc.perform(post("/api/v1/ticket/drafts/{draftId}/approve", " "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.PARAM_INVALID.getCode()));
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("AP-18 路由前缀取 /api/v1 族且台账可逐字核对")
    void prefixFollowsHouseStyle() {
        org.springframework.web.bind.annotation.RequestMapping rm =
                TicketApprovalController.class.getAnnotation(
                        org.springframework.web.bind.annotation.RequestMapping.class);
        assertNotNull(rm, "控制器须有类级路由前缀");
        assertEquals(1, rm.value().length, "类级前缀只应一条");
        assertEquals("/api/v1/ticket/drafts", rm.value()[0],
                "前缀须逐字等于该值，供端点台账对账（本仓 20 个控制器同挂 /api/v1）");
    }

    /** 审计行断言小助手：按原因码捕获一次插入。 */
    private static final class ArgumentCaptorCheck {
        static void apCalled(OneTicketApprovalAuditMapper mapper, String reasonCode) {
            org.mockito.ArgumentCaptor<OneTicketApprovalAuditPO> cap =
                    org.mockito.ArgumentCaptor.forClass(OneTicketApprovalAuditPO.class);
            verify(mapper, org.mockito.Mockito.atLeastOnce()).insert(cap.capture());
            boolean hit = cap.getAllValues().stream()
                    .anyMatch(p -> reasonCode.equals(p.getReasonCode()) && "DENIED".equals(p.getResult()));
            assertTrue(hit, "未捕获到原因码为 " + reasonCode + " 的 DENIED 留痕");
        }
    }
}
