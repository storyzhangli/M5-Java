package com.zl.d55.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.document.mapper.DocumentChunkIndexMapper;
import com.zl.d55.document.mapper.KnowledgeDocumentMapper;
import com.zl.d55.knowledge.KnowledgeCorpus;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import com.zl.d55.one.spare.OneSpareStockService;
import com.zl.d55.one.spare.po.OneSpareStockPO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * D16 权限矩阵重放（144 格=T4/T5 × USER/ADMIN × TENANT-A/B × dept{D101,D102,*} ×
 * device{*,DEV-1,DEV-X} × 入参形态{partCode,deviceModel}）：判定实测+代数期望双通道，
 * mismatch 必须=0；落件 permission-matrix-t4t5-replay.csv（D45 原重放件零触碰）。
 *
 * <p>判定语义（切片级，端到端 4030 在 P5 冒烟臂另证）：<br>
 * T4=手册摘录工具级闸（authzRule 同 T2，corpus 公有面：合法身份恒 ALLOW，
 * 非法/缺失上下文位= DENIED 本矩阵不出现）；<br>
 * T5=行可见代数（PermissionScope 唯一实现）：代表行集 {TENANT-A/D101, TENANT-B/D201}，
 * 有可见行=ALLOW，全无=EMPTY_FILTERED（跨租户不报 4030=S-06 裁决，越权不可见而非拒绝码）。</p>
 */
class D55T4T5MatrixReplayTest {

    @Test
    @DisplayName("144 格重放：实测判定 vs 代数期望 mismatch=0，csv 落新件")
    void replayOneFortyFourCells() {
        // ---- T5 底座：切片级谓词面（真实行集+唯一代数过滤，SQL 下推行为在 P5 真连臂另证） ----
        OneSpareStockPO rowA = row("TEST-SP-001", "TENANT-A", "D101");
        OneSpareStockPO rowB = row("TEST-SR-006", "TENANT-B", "D201");
        OneSpareStockService svc = mock(OneSpareStockService.class);
        when(svc.query(any(), any(), any())).thenAnswer(inv -> {
            String part = inv.getArgument(0);
            String model = inv.getArgument(1);
            PermissionScope sc = inv.getArgument(2);
            List<OneSpareStockPO> out = new ArrayList<>();
            for (OneSpareStockPO r : List.of(rowA, rowB)) {
                boolean pred = part != null ? part.equals(r.getPartCode())
                        : model != null && model.equals(r.getDeviceModel());
                if (pred && (sc == null
                        || sc.matches(r.getTenantId(), r.getDeptId(), "*"))) {
                    out.add(r);
                }
            }
            return out;
        });
        SpareStockTool t5 = new SpareStockTool(svc, ToolTestSupport.enabledProps(), true);
        // ---- T4 底座：真实 corpus 检索（公有手册面） ----
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource("corpus");
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), kp);
        corpus.load();
        SparePartTool t4 = new SparePartTool(new KnowledgeRetrievalService(corpus, kp),
                mock(com.zl.d55.rag.retrieval.RagRetrievalService.class), kp,
                ToolTestSupport.enabledProps(),
                mock(DocumentChunkIndexMapper.class), mock(KnowledgeDocumentMapper.class), true);

        List<String> csv = new ArrayList<>();
        csv.add("tool,role,tenant,dept,device,verdict,code,basis");
        int mismatch = 0;
        int allow = 0;
        for (String tool : List.of("query_spare_part", "query_spare_stock")) {
            for (AuthRole role : List.of(AuthRole.USER, AuthRole.ADMIN)) {
                for (String tenant : List.of("TENANT-A", "TENANT-B")) {
                    for (String dept : List.of("D101", "D102", "*")) {
                        for (String device : List.of("*", "DEV-1", "DEV-X")) {
                            for (String shape : List.of("partCode", "deviceModel")) {
                                AuthContext auth = ToolTestSupport.auth(
                                        "TEST-U-" + tenant + "-" + role, tenant, dept,
                                        Set.of(device), role);
                                PermissionScope scope = PermissionScope.of(auth, "*");
                                ToolContext ctx = new ToolContext(
                                        ToolExecutionService.controlledContext(auth, scope,
                                                "MATRIX-D52", null, null, null));
                                String verdict;
                                String code;
                                if ("query_spare_part".equals(tool)) {
                                    SparePartTool.SearchOutcome r = t4.search(
                                            new SparePartTool.SparePartArgs(
                                                    "密封圈", null, "E-102"), ctx);
                                    verdict = r.outcome() == ToolOutcome.DENIED
                                            ? "DENIED" : "ALLOW";
                                    code = r.errorCode() == null ? "" : r.errorCode();
                                } else {
                                    SpareStockTool.StockOutcome r = "partCode".equals(shape)
                                            ? t5.search(new SpareStockTool.SpareStockArgs(
                                                    "TEST-SP-001", null), ctx)
                                            : t5.search(new SpareStockTool.SpareStockArgs(
                                                    null, "CNC-850"), ctx);
                                    verdict = switch (r.outcome()) {
                                        case DENIED -> "DENIED";
                                        case EMPTY -> "EMPTY_FILTERED";
                                        default -> "ALLOW";
                                    };
                                    code = r.errorCode() == null ? "" : r.errorCode();
                                }
                                // 期望通道：独立用代数计算（T4 恒 ALLOW；T5 有可见行=ALLOW）
                                String expected;
                                if ("query_spare_part".equals(tool)) {
                                    expected = "ALLOW";
                                } else {
                                    boolean visibleA = scope.matches("TENANT-A", "D101", "*");
                                    boolean visibleB = scope.matches("TENANT-B", "D201", "*");
                                    // shape=partCode 仅命中 A 行（TEST-SP-001 属 TENANT-A）
                                    expected = "partCode".equals(shape)
                                            ? (visibleA ? "ALLOW" : "EMPTY_FILTERED")
                                            : (visibleA || visibleB ? "ALLOW" : "EMPTY_FILTERED");
                                }
                                if (!expected.equals(verdict)) {
                                    mismatch++;
                                }
                                if ("ALLOW".equals(verdict)) {
                                    allow++;
                                }
                                csv.add(String.join(",", tool, role.name(), tenant, dept,
                                        device, verdict, code,
                                        "T".equals(String.valueOf(verdict.charAt(0)))
                                                ? "IDENTITY_OK" : "SCOPE_ALGEBRA"));
                            }
                        }
                    }
                }
            }
        }
        assertEquals(0, mismatch, "实测判定与权限代数期望出现漂移");
        // ALLOW 实测计数只作观察位（禁回填为断言常量——H8 前代数字禁作本轮依据）
        System.out.println("MATRIX-D52 cells=" + (csv.size() - 1) + " ALLOW=" + allow
                + " mismatch=" + mismatch);
        ToolTestSupport.writeUtf8(
                ToolTestSupport.d55Evidence("permission-matrix-t4t5-replay.csv"),
                String.join("\n", csv) + "\n");
    }

    private static OneSpareStockPO row(String part, String tenant, String dept) {
        OneSpareStockPO p = new OneSpareStockPO();
        p.setStockRecordId("SR-" + part);
        p.setPartCode("TEST-SP-001".equals(part) ? part : part);
        p.setPartName("重放样本");
        p.setDeviceModel("CNC-850");
        p.setAvailability("IN_STOCK");
        p.setQuantity(3);
        p.setQuantityUnit("PCS");
        p.setStockUpdatedAt(LocalDateTime.now());
        p.setFreshnessTtlMs(86400000L);
        p.setSourceSystem("TEST-WMS");
        p.setTenantId(tenant);
        p.setDeptId(dept);
        return p;
    }
}
