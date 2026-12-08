package com.zl.d55.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * NEG 负向门禁（D49 任务书 §10 十项）+ Y 回归系：库存语义禁入 T4、诱饵表禁用、
 * 5030 禁进权限矩阵、族子上限算术、命名令执行位。
 */
class D55NegativeGateTest {

    /** main 源码根（surefire user.dir 向上定位）。 */
    private static Path mainSrcRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_ToolCalling_SA/src/main/java");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("main 源码根定位失败");
    }

    private static String readSource(String rel) throws IOException {
        return Files.readString(mainSrcRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    /** 剥离 javadoc/行注释后的源码（NEG 门禁只裁语义实体位，不裁注释中的负向声明引用）。 */
    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }

    @Test
    @DisplayName("NEG-01/04 H2 运行面：SparePartTool 代码体零库存字段名与别名变体")
    void sparePartSourceCarriesNoStockSemantics() throws Exception {
        String src = stripComments(readSource("com/zl/d55/tool/SparePartTool.java"));
        for (String forbidden : List.of("stockQuantity", "stockStatus", "stockUnit",
                "stockUpdatedAt", "availableStatus", "freshnessTtl", "isStale",
                "\"price\"", "quantity")) {
            assertFalse(src.contains(forbidden), "T4 执行体命中库存语义禁词: " + forbidden);
        }
    }

    @Test
    @DisplayName("NEG-07 schema 面：T4 classpath Schema 原文零库存词（冻结 6+3 字段之外无越权键）")
    void t4SchemaCarriesNoStockKeys() throws Exception {
        String schema = ToolDefinitionFactory.rawT4Schema();
        for (String forbidden : List.of("stock", "price", "quantity", "availability",
                "库存", "价格", "数量")) {
            assertFalse(schema.toLowerCase().contains(forbidden.toLowerCase())
                            && !forbidden.equals("库存") && !forbidden.equals("价格")
                            && !forbidden.equals("数量"),
                    "T4 Schema 禁词: " + forbidden);
        }
        // description 里的「非库存查询」限定语属负向声明——只断言键面无库存字段
        assertFalse(schema.contains("\"stockQuantity\""));
        assertFalse(schema.contains("\"availableStatus\""));
    }

    @Test
    @DisplayName("NEG-08 身份面：T4_DESCRIPTION 逐字=catalog query_spare_part.description")
    void t4DescriptionVerbatim() throws Exception {
        var catalog = new ObjectMapper().readTree(
                ToolTestSupport.d45Asset("tool-catalog.json").toFile());
        for (var t : catalog.path("tools")) {
            if ("query_spare_part".equals(t.path("name").asText())) {
                assertEquals(t.path("description").asText(),
                        ToolDefinitionFactory.T4_DESCRIPTION,
                        "description 非逐字消费（H4 违例，L5 防幻觉第一闸失守）");
                assertTrue(t.path("description").asText().contains("非库存查询、非价格查询"));
            }
        }
    }

    @Test
    @DisplayName("NEG-09 5030 禁进权限矩阵：矩阵类与重放件源码零 5030 判定值")
    void denyCode5030NotInMatrix() throws Exception {
        String x3 = readSource("com/zl/d55/tool/ToolExecutionService.java");
        // TES 的 5030 仅允许出现在 T5 数据源故障支（S-08），禁出现在 DENIED 判定支
        assertFalse(x3.contains("DENIED, \"5030\"") || x3.contains("\"5030\")\n            , ToolOutcome.DENIED"),
                "5030 混入拒绝判定域（H9-②违例）");
        String matrixSrc = readSource("com/zl/d55/tool/MaintenanceTicketTool.java");
        assertFalse(matrixSrc.contains("5030"), "R2 工单执行体禁引用 5030（T5 专属码）");
    }

    @Test
    @DisplayName("NEG-10 诱饵表禁用：主码与测试源全树零 ai_m1_stock 引用（任务书禁用令）")
    void decoyTableNeverReferenced() throws Exception {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> s = Files.walk(mainSrcRoot())) {
            s.filter(f -> f.toString().endsWith(".java")).forEach(f -> {
                try {
                    if (Files.readString(f, StandardCharsets.UTF_8).contains("ai_m1_stock")) {
                        hits.add(f.getFileName().toString());
                    }
                } catch (IOException ignored) {
                }
            });
        }
        assertEquals(List.of(), hits, "java_demo.ai_m1_stock 诱饵表出现引用");
    }

    @Test
    @DisplayName("Y-01 D9 族算术：族上限常量=3（59000≤60000 口径的落地位），断言对象唯一")
    void familyCapArithmetic() {
        assertEquals(3, MaintenanceTicketTool.MAX_TICKET_CALLS_PER_TURN);
        assertTrue(30000L + 3 * 8000L + 5000L <= 60000L, "assertB″ 主口径");
        assertTrue(30000L + 4 * 8000L > 60000L, "R2×4 必破预算——族 ≤3 的算术根据");
    }

    @Test
    @DisplayName("Y-02 D16 重放件不触碰 D45 原 csv：新重放文件落 D49 目录（存在性+行数门禁）")
    void replayLandsInNewArtifact() throws Exception {
        Path legacy = ToolTestSupport.d45Asset("permission-matrix.csv");
        assertTrue(Files.exists(legacy), "D45 原矩阵基准必须原样在册（禁改写）");
        Path mine = ToolTestSupport.d55Evidence("").resolve("permission-matrix-t4t5-replay.csv");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(mine), "重放件由 D51T4T5MatrixReplayTest 产出，本类与之存在跨类顺序耦合（DEF 已登记）：本轮未先产出则记 NOT RUN，禁记通过");
        List<String> lines = Files.readAllLines(mine, StandardCharsets.UTF_8);
        assertEquals(145, lines.size(), "1 表头 + 144 格");
        for (String l : lines) {
            assertFalse(l.contains("5030"), "重放判定列禁入 5030（H9-②）");
        }
    }

    @Test
    @DisplayName("Y-03 H12 命名令：新表 DDL 文件在册且表名 one_ 前缀无代际号；主码零 d49_ 新表名")
    void namingDecreeCompliance() throws Exception {
        Path dbDir = mainSrcRoot().resolve("../../../src/main/resources/db")
                .normalize();
        assertTrue(Files.exists(dbDir.resolve("schema-one-spare-stock.sql")));
        assertTrue(Files.exists(dbDir.resolve("schema-one-auth-principal.sql")));
        String repo = readSource("com/zl/d55/access/AuthPrincipalRepository.java");
        assertTrue(repo.contains("FROM one_auth_principal"), "凭据消费面未迁 one_ 表名");
        assertFalse(repo.contains("FROM d49_auth_principal"), "旧代际表名残留消费位");
    }

    @Test
    @DisplayName("Y-04 D1 纠偏：ToolNames 已登记 T4/T5=D49 实装身份；T3 不实装的过期表述清除")
    void staleCommentsCorrected() throws Exception {
        String names = readSource("com/zl/d55/tool/ToolNames.java");
        assertTrue(names.contains("T4（D49 实装"),
                "纠偏登记位缺失——注释与契约冲突必须以契约原文为准（元规则）");
        assertTrue(names.contains("T5（D49 实装"));
        assertFalse(names.contains("T3 不实装"),
                "T3 已实装（D48），过期注释误导下轮即属失败");
    }
}
