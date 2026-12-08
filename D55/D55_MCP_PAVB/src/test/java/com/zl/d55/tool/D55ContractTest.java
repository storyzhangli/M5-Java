package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.common.ResultCode;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C 系契约消费（D49 C8）：SHA 恒等（H5）、catalog 消费面（H4 原样）、5030 唯一性、
 * meta 校验真跑、oneOf 行为、ToolRiskMetadata 对齐、D45 原条目完整性。
 */
class D55ContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /** classpath 资源 SHA-256（小写十六进制）。 */
    private static String sha256Of(String resource) throws Exception {
        try (InputStream in = new org.springframework.core.io.ClassPathResource(resource)
                .getInputStream()) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(in.readAllBytes()));
        }
    }

    @Test
    @DisplayName("C-01 H5：T4/T5 classpath Schema SHA 与 P1 冻结台账逐字恒等")
    void schemaShasIdentical() throws Exception {
        assertEquals("ab7ae9f37c497cc1c9b6e29ceb6375be282c0458e1b74b493a1e7966f4364ea2",
                sha256Of(ToolDefinitionFactory.T4_SCHEMA_RESOURCE),
                "T4 迁入件 SHA 漂移（KP3 恒等承诺被破坏）");
        // T5 锚更正（P-1 结案）：原期望值 d78d384d… 是 <b>D49 件</b>哈希，被代际迁移带入后
        // 对 D50 件恒不成立——D50 件的 $id 已由 zl.d49 迁为 zl.d50（迁移应然），
        // description 少 4 字节代际 token（迁移副损），二者均为 annotation 关键字，
        // 校验语义零变化。逐行差异留痕 docs/evidence/D50/r01/t5-schema-drift.md；
        // "只差这两处、结构全等"由 D51SchemaDescriptorGuardTest 的 T5-vs-D49 深度相等断言锁定，
        // 故本行不是放宽契约，而是把锚钉到本代真实件并另设结构护栏。
        // D51 再漂移（偏差 D47）：骨架迁移把本件 $id 由 zl.d50 改写为 zl.d51，
        // 于是本代实测 SHA = 65cfc068…，而 D50 基准是 ff26fbf2…，字节数仍 1306（等长 token 替换）。
        // 这不是放宽契约——下面第二行以「反向归一 + 重算哈希」把定性做成机器证明：
        // 把本件内的 zl.d51 还原成 zl.d50 后，哈希必须恰等于 D50 基准；
        // 任何内容级改动（字段、约束、描述）都会让该等式失败，比裸比哈希更有判别力。
        // zl.d55（本件内 zl.d5x 仅 1 处，实测偏移 81），本代 SHA = 27a0d063…、字节仍 1,306
        // （等长 token 替换）。锚由 9f369acb…（M4/D54 实测）前移：b644bb0 把 zl.d54→zl.d55 等长改写
        // （偏差 D132）。反向归一自证仍指向 D52 基准 e1119b58… 逐字成立 → 差异仅由 $id 代际 token 造成。
        assertEquals("27a0d063788f9d9786aaf339fcd19cd32d6107873d5d53c3e37ff61465811bdd",
                sha256Of(ToolDefinitionFactory.T5_SCHEMA_RESOURCE),
                "T5 本代件 SHA 与 D55 实测锚不符（本行只在件内容变动时红）");
        assertEquals("e1119b58b4c8613dc82ab6ce7e134907b0da0134c7846ff17aab6151e93d0443",
                sha256OfWithTokenRevert(ToolDefinitionFactory.T5_SCHEMA_RESOURCE, "zl.d55", "zl.d52"),
                "偏差 D47 族复现定性：T5 件与 D52 基准的差异必须仅由 $id 代际 token 造成");
        // T3 未动回归（Y 系并核）
        assertEquals("82eac28fbb2243656ecf4aacf869b8bba9cfcae42cdb8d5e28be3b65d7d9e8ff",
                sha256Of(ToolDefinitionFactory.T3_SCHEMA_RESOURCE));
    }

    /**
     * 读 classpath 资源，先把 {@code from} 串还原为 {@code to} 串再算 SHA-256（小写十六进制）。
     *
     * <p>用途：判别「代际 token 改写」与「内容改动」两类漂移——前者还原后哈希回归基准，
     * 后者还原后仍不等。缺了这一步，锚值一旦更新就再也说不出漂移是哪一种。</p>
     */
    private static String sha256OfWithTokenRevert(String resource, String from, String to) throws Exception {
        try (InputStream in = new org.springframework.core.io.ClassPathResource(resource)
                .getInputStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(from))
                    .matcher(text);
            int hits = 0;
            while (m.find()) {
                hits++;
            }
            assertTrue(hits > 0, "代际 token 未命中，还原前提不成立：" + from + " 在 " + resource + " 内出现 0 次");
            byte[] reverted = text.replace(from, to).getBytes(StandardCharsets.UTF_8);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(reverted));
        }
    }

    @Test
    @DisplayName("C-02 H4：D45 冻结 catalog 恒 5 工具在册（本代 T6 不入冻结件）；T4 原 6 字段序保持+扩展键独立位；T5 十字段=metadata 键序")
    void catalogConsumption() throws Exception {
        JsonNode catalog = mapper.readTree(ToolTestSupport.d45Asset("tool-catalog.json").toFile());
        JsonNode tools = catalog.path("tools");
        assertEquals(5, tools.size(), "catalog 冻结 4 + D49 追加 1");
        JsonNode t4 = null;
        JsonNode t5 = null;
        for (JsonNode t : tools) {
            if ("query_spare_part".equals(t.path("name").asText())) {
                t4 = t;
            }
            if ("query_spare_stock".equals(t.path("name").asText())) {
                t5 = t;
            }
        }
        assertTrue(t4 != null && t5 != null);
        List<String> t4Base = new ArrayList<>();
        t4.path("allowedFields").forEach(n -> t4Base.add(n.asText()));
        assertEquals(List.of("chunkId", "documentId", "section", "page", "excerpt", "origin"),
                t4Base, "D45 原条目字段序禁被改写（纯增原则）");
        List<String> ext = new ArrayList<>();
        t4.path("allowedFieldsExtendedD49").fieldNames().forEachRemaining(ext::add);
        // registration=追加登记说明位（描述性元数据，非出参字段）+ 三个时效字段
        assertEquals(List.of("registration", "docVersion", "docUpdatedAt", "excerptStaleness"), ext);
        assertTrue(t4.path("allowedFieldsExtendedD49").path("registration").isTextual());
        List<String> t5Fields = new ArrayList<>();
        t5.path("allowedFields").forEach(n -> t5Fields.add(n.asText()));
        assertEquals(t5Fields, ToolRiskMetadata.T5_SPARE_STOCK.allowedFields(),
                "白名单单一来源断裂（H4）");
        assertEquals("d45-r01", catalog.path("catalogVersion").asText(),
                "版本位保持（追加不改身份）");
    }

    @Test
    @DisplayName("C-03 ToolNames 五常量=catalog 名逐字（H4/D1 纠偏后身份位）")
    void toolNamesAligned() {
        assertEquals("query_spare_part", ToolNames.QUERY_SPARE_PART);
        assertEquals("query_spare_stock", ToolNames.QUERY_SPARE_STOCK);
        assertEquals("get_device_status", ToolNames.GET_DEVICE_STATUS);
        assertEquals("search_fault_manual", ToolNames.SEARCH_FAULT_MANUAL);
        assertEquals("query_maintenance_ticket", ToolNames.QUERY_MAINTENANCE_TICKET);
    }

    @Test
    @DisplayName("C-04 码位在册且全枚举无重码（5030 为前代唯一新增；本代另增审批域码，断言不变）")
    void errorCodeUnique() {
        assertEquals(5030, ResultCode.DATA_SOURCE_UNAVAILABLE.getCode());
        Set<Integer> seen = new HashSet<>();
        for (ResultCode rc : ResultCode.values()) {
            assertTrue(seen.add(rc.getCode()), "ResultCode 重复码位: " + rc.getCode());
        }
    }

    @Test
    @DisplayName("C-05 meta 校验真跑：T4/T5 Schema 对 2020-12 meta 零违规")
    void schemasMetaValid() {
        ToolInputValidator v = new ToolInputValidator();
        assertTrue(v.validateSchemaAgainstMeta(ToolDefinitionFactory.rawT4Schema()).isEmpty(),
                "T4 meta 违规: " + v.validateSchemaAgainstMeta(
                        ToolDefinitionFactory.rawT4Schema()));
        assertTrue(v.validateSchemaAgainstMeta(ToolDefinitionFactory.rawT5Schema()).isEmpty());
    }

    @Test
    @DisplayName("C-06 oneOf/pattern 行为：恰选其一通过；同缺同填、pattern 越界、未知键全拒")
    void validatorBehaviors() {
        ToolInputValidator v = new ToolInputValidator();
        assertTrue(v.validateSpareStockInput("{\"partCode\":\"P-1\"}").isEmpty());
        assertTrue(v.validateSpareStockInput("{\"deviceModel\":\"M-1\"}").isEmpty());
        assertTrue(v.validateSpareStockInput("{}").size() > 0, "oneOf 同缺必须拒");
        assertTrue(v.validateSpareStockInput(
                "{\"partCode\":\"P-1\",\"deviceModel\":\"M-1\"}").size() > 0, "oneOf 同填必须拒");
        assertTrue(v.validateSpareStockInput(
                "{\"partCode\":\"P-1\",\"tenantId\":\"T\"}").size() > 0,
                "additionalProperties=false 越权键必须拒");
        assertTrue(v.validateSparePartInput(
                "{\"partKeyword\":\"密封圈\",\"faultCode\":\"e-102\"}").size() > 0,
                "faultCode 小写越 pattern 必须拒");
        assertTrue(v.validateSparePartInput(
                "{\"partKeyword\":\"密封圈\"}").isEmpty());
        assertTrue(v.validateSparePartInput("{\"faultCode\":\"E1\"}").size() > 0,
                "partKeyword required 缺位必须拒");
    }

    @Test
    @DisplayName("C-07 ToolRiskMetadata：T4 六字段原序+dataOrigin MISSING 留痕；T5 十字段；of() 双分支")
    void riskMetadataAligned() {
        assertEquals(List.of("chunkId", "documentId", "section", "page", "excerpt", "origin"),
                ToolRiskMetadata.T4_SPARE_PART.allowedFields());
        assertEquals("MISSING", ToolRiskMetadata.T4_SPARE_PART.dataOrigin(),
                "corpus 路转正前 MISSING 留痕（H11）");
        assertEquals("AVAILABLE", ToolRiskMetadata.T5_SPARE_STOCK.dataOrigin(),
                "建表后 T5 转正（KP9 快照实证支持）");
        assertEquals(8000L, ToolRiskMetadata.T4_SPARE_PART.deadlineMs());
        assertEquals(8000L, ToolRiskMetadata.T5_SPARE_STOCK.deadlineMs());
        assertEquals("R2", ToolRiskMetadata.of(ToolNames.QUERY_SPARE_PART).riskLevel());
        assertEquals("R2", ToolRiskMetadata.of(ToolNames.QUERY_SPARE_STOCK).riskLevel());
    }

    @Test
    @DisplayName("C-08 D45 原条目完整性：前四工具名序与 catalogVersion 逐字保持（禁改原面）")
    void originalEntriesIntact() throws Exception {
        JsonNode catalog = mapper.readTree(ToolTestSupport.d45Asset("tool-catalog.json").toFile());
        List<String> names = new ArrayList<>();
        catalog.path("tools").forEach(t -> names.add(t.path("name").asText()));
        assertEquals(List.of("get_device_status", "search_fault_manual",
                "query_maintenance_ticket", "query_spare_part", "query_spare_stock"), names);
    }
}
