package com.zl.d55.approval;

import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.approval.TicketApprovalService.ApprovalOutcome;
import com.zl.d55.common.ResultCode;
import com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper;
import com.zl.d55.one.draft.mapper.OneTicketDraftMapper;
import com.zl.d55.one.draft.po.OneTicketApprovalAuditPO;
import com.zl.d55.one.draft.po.OneTicketDraftPO;
import com.zl.d55.tool.draft.TicketDraftStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * U2 裁决服务行为（需求②的五类场景在此定性，HTTP 码形状在 U4 定性）。
 *
 * <p>本类刻意把审计行整行捕获出来逐列断言：只验证「插入被调用过一次」证明不了留痕质量——
 * 而需求②要的是「重复审批、无权审批、过期草稿都要有据可查」，
 * 依据若缺 {@code from_status} 与 {@code reason_code}，事后无从分辨是重复还是越权。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("U2 人工裁决服务：受理、拒绝、留痕与审计强制度")
class D55ApprovalServiceTest {

    private static final String DRAFT = "TD-0f9e8d7c6b5a4321fedcba9876543210";
    private static final String KEY = "k-idem-0001";
    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
    private static final long TTL = 86_400L;

    private OneTicketDraftMapper draftMapper;
    private OneTicketApprovalAuditMapper auditMapper;

    private TicketApprovalProperties props(long ttl, boolean auditRequired) {
        TicketApprovalProperties p = new TicketApprovalProperties();
        p.setTtlSeconds(ttl);
        p.setAuditRequired(auditRequired);
        return p;
    }

    private TicketApprovalService newService(long ttl, boolean auditRequired) {
        draftMapper = mock(OneTicketDraftMapper.class);
        auditMapper = mock(OneTicketApprovalAuditMapper.class);
        return new TicketApprovalService(draftMapper, auditMapper, props(ttl, auditRequired));
    }

    /** 造一条待裁决草稿行（时间锚按本机时区回转，与存储层同一手法）。 */
    private OneTicketDraftPO draft(TicketDraftStatus status, Instant createdAt) {
        OneTicketDraftPO po = new OneTicketDraftPO();
        po.setId(1L);
        po.setDraftId(DRAFT);
        po.setDraftKey(KEY);
        po.setUserId("u-1");
        po.setDraftStatus(status.name());
        po.setCreatedAt(createdAt == null ? null : LocalDateTime.ofInstant(createdAt, ZoneId.systemDefault()));
        return po;
    }

    private com.zl.d55.access.AuthContext admin() {
        return new com.zl.d55.access.AuthContext("adm-1", "t-1", "d-1", Set.of(), AuthRole.ADMIN);
    }

    private com.zl.d55.access.AuthContext user() {
        return new com.zl.d55.access.AuthContext("usr-1", "t-1", "d-1", Set.of(), AuthRole.USER);
    }

    private OneTicketApprovalAuditPO captureAudit() {
        ArgumentCaptor<OneTicketApprovalAuditPO> cap = ArgumentCaptor.forClass(OneTicketApprovalAuditPO.class);
        verify(auditMapper).insert(cap.capture());
        return cap.getValue();
    }

    // ================= 正向：通过 / 驳回 =================

    @Test
    @DisplayName("SV-01 待裁决草稿可判为准，且回写目标态为终态之一")
    void approvePending() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(DRAFT, "PENDING_APPROVAL", "APPROVED")).thenReturn(1);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        assertTrue(out.allowed());
        assertEquals(ResultCode.SUCCESS, out.code());
        verify(draftMapper).compareAndSetStatus(DRAFT, "PENDING_APPROVAL", "APPROVED");
    }

    @Test
    @DisplayName("SV-02 待裁决草稿可判为不予，目标态为另一终态")
    void rejectPending() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(DRAFT, "PENDING_APPROVAL", "REJECTED")).thenReturn(1);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.REJECT, admin(), NOW);

        assertTrue(out.allowed());
        assertEquals("REJECTED", out.receipt().toStatus());
        assertEquals("REJECT", out.receipt().action());
    }

    @Test
    @DisplayName("SV-03 成功留痕四要素齐全：结果为准、原因码空、流转两端皆记")
    void successAuditShape() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        OneTicketApprovalAuditPO a = captureAudit();
        assertEquals("ALLOWED", a.getResult());
        assertNull(a.getReasonCode(), "受理成功不留原因码");
        assertEquals("PENDING_APPROVAL", a.getFromStatus());
        assertEquals("APPROVED", a.getToStatus());
        assertEquals("APPROVE", a.getAction());
        assertEquals(DRAFT, a.getDraftId());
        assertEquals(KEY, a.getDraftKey(), "幂等键快照须随行");
        assertNull(a.getCreatedAt(), "落库时刻由库侧默认值生成，应用侧禁写");
    }

    @Test
    @DisplayName("SV-04 审计标识服务端生成且形如 AA- 前缀无横线")
    void auditIdShape() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        String id = out.receipt().auditId();
        assertTrue(id.startsWith("AA-"), id);
        assertEquals(35, id.length(), "AA- + UUID 去横线 = 3 + 32");
        assertTrue(id.indexOf('-', 3) < 0, "后缀禁含横线");
    }

    @Test
    @DisplayName("SV-05 归责三元组全部取自服务端主体，禁由入参供值")
    void actorFromServerSide() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        OneTicketApprovalAuditPO a = captureAudit();
        assertEquals("adm-1", a.getActorUserId());
        assertEquals("ADMIN", a.getActorRole());
        assertEquals("t-1", a.getTenantId());
    }

    // ================= 负向：重复审批 / 非法源态 =================

    @Test
    @DisplayName("SV-06 已为准的草稿再判为准——冲突且留痕，业务零写")
    void duplicateApprove() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.APPROVED, NOW.minusSeconds(60)));

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        assertTrue(!out.allowed());
        assertEquals(ResultCode.TICKET_DRAFT_CONFLICT, out.code());
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
        OneTicketApprovalAuditPO a = captureAudit();
        assertEquals("DENIED", a.getResult());
        assertEquals("ALREADY_DECIDED", a.getReasonCode());
        assertEquals("APPROVED", a.getFromStatus());
        assertEquals("APPROVED", a.getToStatus(), "未发生流转时目标态记原态");
    }

    @Test
    @DisplayName("SV-07 终态互转须拒（为准过的草稿不得再判为不予）")
    void terminalToTerminalRejected() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.APPROVED, NOW.minusSeconds(60)));

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.REJECT, admin(), NOW);

        assertTrue(!out.allowed());
        assertEquals("DENIED", out.receipt().result());
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("SV-08 已驳回的草稿不可再被裁决")
    void rejectedIsAlsoClosed() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.REJECTED, NOW.minusSeconds(60)));

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        assertTrue(!out.allowed());
        assertEquals("ALREADY_DECIDED", out.receipt().reasonCode());
    }

    // ================= 负向：不存在 =================

    @Test
    @DisplayName("SV-09 标识不存在走「不存在」码，禁被冲突码掩盖")
    void unknownDraft() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(null);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        assertTrue(!out.allowed());
        assertEquals(ResultCode.TICKET_DRAFT_NOT_FOUND, out.code());
        assertEquals("ABSENT", out.receipt().fromStatus(), "无行可引的状态位用显式哨兵，禁填空串");
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    // ================= 负向：无权 =================

    @Test
    @DisplayName("SV-10 普通用户主体一律拒，且拒绝必须留痕")
    void nonAdminRejected() {
        TicketApprovalService svc = newService(TTL, true);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, user(), NOW);

        assertTrue(!out.allowed());
        assertEquals(ResultCode.APPROVAL_UNAUTHORIZED, out.code());
        OneTicketApprovalAuditPO a = captureAudit();
        assertEquals("DENIED", a.getResult());
        assertEquals("ADMIN_REQUIRED", a.getReasonCode());
        assertEquals("usr-1", a.getActorUserId(), "被拒的越权尝试也要能追到人");
        assertEquals("USER", a.getActorRole());
    }

    @Test
    @DisplayName("SV-11 无主体（null）同样拒，且归责位记匿名哨兵")
    void anonymousRejected() {
        TicketApprovalService svc = newService(TTL, true);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, null, NOW);

        assertTrue(!out.allowed());
        OneTicketApprovalAuditPO a = captureAudit();
        assertEquals(TicketApprovalService.ACTOR_ANONYMOUS, a.getActorUserId());
        assertEquals(TicketApprovalService.ROLE_NONE, a.getActorRole());
    }

    // ================= 负向：过期 =================

    @Test
    @DisplayName("SV-12 过期草稿拒批并留过期原因码，且禁把过期写进状态列")
    void expiredDraft() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(TTL + 1)));

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);

        assertTrue(!out.allowed());
        assertEquals(ResultCode.TICKET_DRAFT_EXPIRED, out.code());
        assertEquals("DRAFT_EXPIRED", out.receipt().reasonCode());
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("SV-13 过期判定用注入时钟（同一行数据在时内可受理、越时点后拒批）")
    void expiryUsesInjectedClock() {
        OneTicketDraftPO row = draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(TTL - 10));
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(row);
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);

        // 同一行、同一服务：只挪「现在」，结论就得翻转——这才证明时限判的是注入时钟而非系统时钟
        assertTrue(svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW).allowed(), "时内须可受理");

        ApprovalOutcome late = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW.plusSeconds(20));
        assertTrue(!late.allowed(), "越时点后须拒批");
        assertEquals("DRAFT_EXPIRED", late.receipt().reasonCode());
    }

    @Test
    @DisplayName("SV-14 时限确由配置供入（服务回读位等于注入值，禁硬编码）")
    void ttlComesFromConfig() {
        TicketApprovalService svc = newService(3600L, true);
        assertEquals(3600L, svc.ttlSeconds());
        TicketApprovalService svc2 = newService(60L, true);
        assertEquals(60L, svc2.ttlSeconds());
    }

    @Test
    @DisplayName("SV-15 非期待时限在构造期即拒（禁把 0 当作永不过期）")
    void nonPositiveTtlFailsFast() {
        TicketApprovalProperties zero = props(0L, true);
        assertThrows(IllegalArgumentException.class,
                () -> new TicketApprovalService(mock(OneTicketDraftMapper.class),
                        mock(OneTicketApprovalAuditMapper.class), zero));
    }

    // ================= 审计强制度（H35 双向） =================

    @Test
    @DisplayName("SV-16 强制度为真时审计写失败必须上抛（业务随事务作废，禁静默成功）")
    void auditFailureBlocksWhenRequired() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);
        when(auditMapper.insert(any(OneTicketApprovalAuditPO.class))).thenThrow(new RuntimeException("audit store down"));

        assertThrows(TicketApprovalService.ApprovalAuditUnavailableException.class,
                () -> svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW));
        assertTrue(svc.auditRequired());
    }

    @Test
    @DisplayName("SV-17 显式降级模式下审计失败不阻断，但裁决结论仍照常给出")
    void auditFailureDegradesWhenNotRequired() {
        TicketApprovalService svc = newService(TTL, false);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(1);
        when(auditMapper.insert(any(OneTicketApprovalAuditPO.class))).thenThrow(new RuntimeException("audit store down"));

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);
        assertTrue(out.allowed());
        assertTrue(!svc.auditRequired());
    }

    @Test
    @DisplayName("SV-18 拒绝路径的审计失败同样上抛（连拒绝都无据即不可归责）")
    void auditFailureOnDenialAlsoBlocks() {
        TicketApprovalService svc = newService(TTL, true);
        when(auditMapper.insert(any(OneTicketApprovalAuditPO.class))).thenThrow(new RuntimeException("audit store down"));

        assertThrows(TicketApprovalService.ApprovalAuditUnavailableException.class,
                () -> svc.decide(DRAFT, ApprovalAction.APPROVE, user(), NOW));
    }

    // ================= CAS 失败回查分型（禁一律 409） =================

    @Test
    @DisplayName("SV-19 CAS 落败且行已终态——定性为重复裁决")
    void casLossAlreadyDecided() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT))
                .thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)))
                .thenReturn(draft(TicketDraftStatus.APPROVED, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(0);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);
        assertEquals("ALREADY_DECIDED", out.receipt().reasonCode());
        assertEquals(ResultCode.TICKET_DRAFT_CONFLICT, out.code());
    }

    @Test
    @DisplayName("SV-20 CAS 落败且行已消失——须回 404 族而非 409 族")
    void casLossRowGone() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT))
                .thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)))
                .thenReturn(null);
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(0);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);
        assertEquals(ResultCode.TICKET_DRAFT_NOT_FOUND, out.code());
        assertEquals("DRAFT_NOT_FOUND", out.receipt().reasonCode());
    }

    @Test
    @DisplayName("SV-21 CAS 落败但行仍待裁决——源态非法兜底分型")
    void casLossStateInvalid() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT))
                .thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)))
                .thenReturn(draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60)));
        when(draftMapper.compareAndSetStatus(anyString(), anyString(), anyString())).thenReturn(0);

        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW);
        assertEquals("SOURCE_STATE_INVALID", out.receipt().reasonCode());
        assertEquals(ResultCode.TICKET_DRAFT_CONFLICT, out.code());
    }

    @Test
    @DisplayName("SV-22 前置读命中终态即短路，不再发出写语句（读只用于定性，不用于放行）")
    void noWriteAfterPreReadTerminal() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draft(TicketDraftStatus.REJECTED, NOW.minusSeconds(60)));
        svc.decide(DRAFT, ApprovalAction.REJECT, admin(), NOW);
        verify(draftMapper, times(0)).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    // ================= 入参与映射校验 =================

    @Test
    @DisplayName("SV-23 空白标识显式拒（禁拼出全表 UPDATE 形状的语句）")
    void blankDraftIdRejected() {
        TicketApprovalService svc = newService(TTL, true);
        assertThrows(IllegalArgumentException.class,
                () -> svc.decide("  ", ApprovalAction.APPROVE, admin(), NOW));
        assertThrows(IllegalArgumentException.class,
                () -> svc.decide(null, ApprovalAction.APPROVE, admin(), NOW));
    }

    @Test
    @DisplayName("SV-24 台账存非封闭值时显式抛错，禁静默按待裁决处理")
    void unknownStoredValueFails() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(draftRowWithRawStatus("FORMAL"));

        assertThrows(IllegalArgumentException.class,
                () -> svc.decide(DRAFT, ApprovalAction.APPROVE, admin(), NOW));
        // 抛错路径禁留下任何留痕或写库（异常发生在裁决判定之前）
        verify(auditMapper, never()).insert(any(OneTicketApprovalAuditPO.class));
        verify(draftMapper, never()).compareAndSetStatus(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("SV-25 动作枚举封闭：未知值抛错、大小写不宽容、两动作目标态互不相同")
    void actionClosed() {
        assertSame(TicketDraftStatus.APPROVED, ApprovalAction.APPROVE.targetStatus());
        assertSame(TicketDraftStatus.REJECTED, ApprovalAction.REJECT.targetStatus());
        assertEquals(ApprovalAction.APPROVE, ApprovalAction.fromStorage("APPROVE"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalAction.fromStorage("approve"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalAction.fromStorage("AUDIT"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalAction.fromStorage(null));
        assertEquals(2, ApprovalAction.values().length);
    }

    @Test
    @DisplayName("SV-26 结论对象恒带留痕快照（拒绝也返回快照供调用方追账）")
    void outcomeAlwaysCarriesReceipt() {
        TicketApprovalService svc = newService(TTL, true);
        when(draftMapper.selectByDraftId(DRAFT)).thenReturn(null);
        ApprovalOutcome out = svc.decide(DRAFT, ApprovalAction.REJECT, admin(), NOW);
        assertNotNull(out.receipt());
        assertNotNull(out.receipt().auditId());
        assertEquals(ResultCode.TICKET_DRAFT_NOT_FOUND.getCode(), out.codeValue(),
                "码值须取自 ResultCode，禁在调用侧自造数字");
    }

    private OneTicketDraftPO draftRowWithRawStatus(String raw) {
        OneTicketDraftPO po = draft(TicketDraftStatus.PENDING_APPROVAL, NOW.minusSeconds(60));
        po.setDraftStatus(raw);
        return po;
    }
}
