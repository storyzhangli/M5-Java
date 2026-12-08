package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.common.ResultCode;
import com.zl.d55.config.ToolGuardConfigurer;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.tool.meta.ToolDescriptor;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D50 R01 —— H15（工具输入校验登记表化收敛）与 H16（三处同源描述符）的<b>守卫自证</b>。
 *
 * <p>本类不是"再验一遍 Schema 能不能拦"，而是锁三件<b>结构不变量</b>，缺一即 H15/H16 失效：</p>
 * <ol>
 *   <li><b>唯一分派面</b>：未登记工具名必须 fail-closed（放行=绕过全部 Schema 防御，属 P0）；
 *       具名入口降级为薄委托后，其结果必须与 {@code validate(name, json)} <b>逐条全等</b>，
 *       否则迁移等于偷偷换了校验语义。</li>
 *   <li><b>同源真值</b>：描述符的名称/元数据/开关键必须与 {@link ToolNames}、
 *       {@link ToolRiskMetadata}、执行体 {@code @Value} 实注值一致。<b>开关键尤其要紧</b>——
 *       它的真值散在 yml 与三个构造器注解里，只改描述符而漏改消费方，键名漂移会静默
 *       退化为"永远取默认值 false"（禁用态），且编译与现有测试都不会红。</li>
 *   <li><b>零第二份字面量</b>（§8.2 硬约束）：机械扫描装配面与执行体源码，工具名字面量
 *       只允许出现在真值源（{@code ToolNames} / {@code ToolDescriptor} / Schema 件）。</li>
 * </ol>
 *
 * <p>样本构造依据为 {@code src/main/resources/tools/*.schema.json} 实测约束
 * （pattern / enum / minLength / maximum / additionalProperties=false / T3 anyOf / T5 oneOf），
 * 非凭记忆书写，见 {@link D55SchemaDescriptorGuardTest} 各用例注释。</p>
 */
@DisplayName("D50 H15/H16 校验登记表与同源描述符守卫")
class D55SchemaDescriptorGuardTest {

    private final ToolInputValidator validator = new ToolInputValidator();

    /**
     * 六个在册工具名（{@code ToolNames} 无 {@code all()} 聚合入口，故在此显式列举一次）。
     * 注意：本表是<b>测试侧</b>的期望集，不是生产代码的第二份真值源——它故意与
     * {@code ToolNames}/{@code ToolDescriptor} 独立书写，才能判别"两边同时漏登记"这一失效模式。
     */
    private static final List<String> ALL_TOOL_NAMES = List.of(
            ToolNames.GET_DEVICE_STATUS,
            ToolNames.SEARCH_FAULT_MANUAL,
            ToolNames.QUERY_MAINTENANCE_TICKET,
            ToolNames.QUERY_SPARE_PART,
            ToolNames.QUERY_SPARE_STOCK,
            ToolNames.CREATE_TICKET_DRAFT);

    // ============================================================ H15 唯一分派面

    @Test
    @DisplayName("V-01 未登记工具名 fail-closed：拼写漂移名不得静默放行")
    void unregisteredNameFailsClosed() {
        // 取真实漂移形态（少一个字母 i），其 JSON 对 T1 Schema 完全合法——
        // 若分派面按"名不匹配即跳过校验"实现，本样本必然放行，故此断言具有判别力。
        String driftingName = ToolNames.GET_DEVICE_STATUS.replace("status", "statuz");
        List<String> errs = validator.validate(driftingName, "{\"deviceSerial\":\"SN-0001\"}");

        assertFalse(errs.isEmpty(), "未登记工具名被静默放行，Schema 防御可被改名绕过");
        assertTrue(errs.get(0).contains("未登记"), "拒绝理由未指明未登记：" + errs);
    }

    @Test
    @DisplayName("V-02 null 工具名 fail-closed，且不得抛 NPE 逃出校验层")
    void nullNameFailsClosedWithoutThrowing() {
        List<String> errs = assertDoesNotThrowList(() -> validator.validate(null, "{}"));
        assertFalse(errs.isEmpty(), "null 工具名被放行");
    }

    @Test
    @DisplayName("V-03 登记表恰含六个已登记名，且保持 T1→T6 稳定序（台账可读性）")
    void registryHoldsExactlySixOrderedNames() {
        Set<String> registered = validator.registeredToolNames();
        assertEquals(Set.copyOf(ALL_TOOL_NAMES), registered,
                "登记表与 ToolNames 不同源：缺失=" + diff(Set.copyOf(ALL_TOOL_NAMES), registered)
                        + " 多余=" + diff(registered, Set.copyOf(ALL_TOOL_NAMES)));
        assertEquals(new ArrayList<>(List.of(
                        ToolNames.GET_DEVICE_STATUS,
                        ToolNames.SEARCH_FAULT_MANUAL,
                        ToolNames.QUERY_MAINTENANCE_TICKET,
                        ToolNames.QUERY_SPARE_PART,
                        ToolNames.QUERY_SPARE_STOCK,
                        ToolNames.CREATE_TICKET_DRAFT)),
                new ArrayList<>(registered), "登记表顺序非 T1→T6");
    }

    @Test
    @DisplayName("V-04 登记表构造期封死：运行期不得追加/覆盖 Schema")
    void registryIsImmutable() {
        assertThrows(UnsupportedOperationException.class,
                () -> validator.registeredToolNames().add("evil_tool"),
                "已登记名集合可写，运行期可注入伪 Schema");
    }

    @Test
    @DisplayName("V-05 五个具名入口＝薄委托：合法样本结果逐条全等")
    void namedEntriesDelegateEquivalentlyOnValidInput() {
        Map<String, String> valid = validSamples();
        for (Map.Entry<String, String> e : valid.entrySet()) {
            List<String> viaRegistry = validator.validate(e.getKey(), e.getValue());
            List<String> viaNamed = callNamedEntry(e.getKey(), e.getValue());
            assertTrue(viaRegistry.isEmpty(), e.getKey() + " 合法样本被判违规：" + viaRegistry);
            assertEquals(viaRegistry, viaNamed, e.getKey() + " 具名入口与唯一分派面结果不等价");
        }
    }

    @Test
    @DisplayName("V-06 五个具名入口＝薄委托：非法样本结果逐条全等（等价性必须含违规面）")
    void namedEntriesDelegateEquivalentlyOnInvalidInput() {
        Map<String, String> invalid = invalidSamples();
        for (Map.Entry<String, String> e : invalid.entrySet()) {
            List<String> viaRegistry = validator.validate(e.getKey(), e.getValue());
            List<String> viaNamed = callNamedEntry(e.getKey(), e.getValue());
            assertFalse(viaRegistry.isEmpty(), e.getKey() + " 非法样本被放行：" + e.getValue());
            assertEquals(viaRegistry, viaNamed, e.getKey() + " 违规判定在两个入口不一致");
        }
    }

    @Test
    @DisplayName("V-07 不可解析 JSON 前置拒绝（INVALID_ARGS 语义），不得抛解析异常逃到调用方")
    void unparseableJsonIsRejectedNotThrown() {
        List<String> errs = assertDoesNotThrowList(
                () -> validator.validate(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\": "));
        assertFalse(errs.isEmpty(), "残缺 JSON 被判通过");
        assertTrue(errs.get(0).contains("不是合法 JSON"), "拒绝理由未指明 JSON 非法：" + errs);
    }

    @Test
    @DisplayName("V-08 null toolInput 同样前置拒绝（模型侧缺参的真实形态）")
    void nullInputIsRejected() {
        assertFalse(validator.validate(ToolNames.QUERY_SPARE_STOCK, null).isEmpty(),
                "null toolInput 被放行");
    }

    @Test
    @DisplayName("V-09 多实例行为恒等：登记表非静态可变缓存，懒加载残影已清除")
    void independentInstancesBehaveIdentically() {
        ToolInputValidator other = new ToolInputValidator();
        String probe = "{\"deviceSerial\":\"@@@\"}";
        assertEquals(validator.validate(ToolNames.GET_DEVICE_STATUS, probe),
                other.validate(ToolNames.GET_DEVICE_STATUS, probe),
                "两实例判定不一致，说明存在跨实例可变状态");
        assertEquals(validator.registeredToolNames(), other.registeredToolNames());
    }

    @Test
    @DisplayName("V-10 分派确实按名选件：同一样本在 T1 通过、在 T5 因 oneOf 违反被拒")
    void dispatchSelectsSchemaByToolName() {
        String sample = "{\"deviceSerial\":\"SN-0001\"}";
        assertTrue(validator.validate(ToolNames.GET_DEVICE_STATUS, sample).isEmpty(),
                "T1 合法样本基线不成立，V-10 失去判别力");
        assertFalse(validator.validate(ToolNames.QUERY_SPARE_STOCK, sample).isEmpty(),
                "T5 未走自身 Schema——分派未按名选件，五份 Schema 已塌为一份");
    }

    // ============================================================ H15 约束生效面（防御纵深）

    @Test
    @DisplayName("V-11 pattern 违规拒绝（deviceSerial 含非法字符）")
    void patternViolationRejected() {
        assertFalse(validator.validate(ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"SN 0001!/\"}").isEmpty(), "pattern 约束未生效");
    }

    @Test
    @DisplayName("V-12 additionalProperties=false 拒未知字段（防参数注入夹带）")
    void unknownPropertyRejected() {
        assertFalse(validator.validate(ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"SN-0001\",\"role\":\"ADMIN\"}").isEmpty(),
                "未知字段被放行，Schema 无封闭性");
    }

    @Test
    @DisplayName("V-13 T5 oneOf：同缺与同填均拒，恰选其一通过")
    void t5OneOfEnforcesExactlyOneSelector() {
        assertFalse(validator.validate(ToolNames.QUERY_SPARE_STOCK, "{}").isEmpty(),
                "oneOf 同缺未拒");
        assertFalse(validator.validate(ToolNames.QUERY_SPARE_STOCK,
                "{\"partCode\":\"P-1\",\"deviceModel\":\"M-1\"}").isEmpty(),
                "oneOf 同填未拒（可放大为全量枚举）");
        assertTrue(validator.validate(ToolNames.QUERY_SPARE_STOCK,
                "{\"partCode\":\"P-1\"}").isEmpty(), "oneOf 恰选其一被误拒");
    }

    @Test
    @DisplayName("V-14 T3 anyOf：无任何过滤条件即拒（防全量枚举，LLM06 谓词约束）")
    void t3RejectsEmptyFilterSet() {
        assertFalse(validator.validate(ToolNames.QUERY_MAINTENANCE_TICKET, "{}").isEmpty(),
                "T3 空参数可全量枚举，anyOf 谓词约束失效");
    }

    @Test
    @DisplayName("V-15 topK 界（1..5）与 enum 白名单同时生效")
    void t2BoundsAndEnumEnforced() {
        assertFalse(validator.validate(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却异常\",\"topK\":6}").isEmpty(), "topK 上界未生效");
        assertFalse(validator.validate(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却异常\",\"documentId\":\"DOC-NOT-EXIST\"}").isEmpty(),
                "documentId enum 白名单未生效");
    }

    // ============================================================ H16 三处同源

    @Test
    @DisplayName("D-01 all() 恰六件、名称唯一、与 ToolNames 集合全等")
    void descriptorsCoverAllToolsExactlyOnce() {
        List<ToolDescriptor> all = new ArrayList<>(ToolDescriptor.all());
        assertEquals(6, all.size(), "描述符件数≠6");
        Set<String> uniq = new LinkedHashSet<>();
        for (ToolDescriptor d : all) {
            assertTrue(uniq.add(d.name()), "描述符名称重复：" + d.name());
            assertNotNull(d.meta(), d.name() + " 元数据缺失");
            assertNotNull(d.argsType(), d.name() + " 入参类型缺失");
            assertFalse(d.schemaResource().isEmpty(), d.name() + " Schema 资源名缺失");
        }
        assertEquals(Set.copyOf(ALL_TOOL_NAMES), uniq, "描述符名集与 ToolNames 不同源");
    }

    @Test
    @DisplayName("D-02 描述符名与元数据名同源（H16 去重的直接断言）")
    void descriptorNameMatchesMetaToolName() {
        for (ToolDescriptor d : ToolDescriptor.all()) {
            assertEquals(d.name(), d.meta().toolName(),
                    d.name() + "：描述符名与 ToolRiskMetadata.toolName 漂移");
        }
    }

    @Test
    @DisplayName("D-03 元数据 toolName 引用 ToolNames 常量而非重复字面量（改名漂移根因已消除）")
    void metadataNameSourcedFromToolNames() {
        List<String> literals = new ArrayList<>();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            ToolRiskMetadata m = d.meta();
            if (!Set.copyOf(ALL_TOOL_NAMES).contains(m.toolName())) {
                literals.add(m.toolName());
            }
        }
        assertTrue(literals.isEmpty(), "存在不在 ToolNames 内的元数据工具名：" + literals);

        // 源码级自证：ToolRiskMetadata 构造实参须写 ToolNames.X，禁再出现工具名字符串字面量。
        String src = readSource("com/zl/d55/tool/meta/ToolRiskMetadata.java");
        for (String name : ALL_TOOL_NAMES) {
            assertFalse(src.contains("\"" + name + "\""),
                    "ToolRiskMetadata 仍含工具名字面量 \"" + name + "\"，未走 ToolNames 常量");
        }
        assertTrue(src.contains("import com.zl.d55.tool.ToolNames;"),
                "ToolRiskMetadata 未 import ToolNames");
    }

    @Test
    @DisplayName("D-04 of(name) 反查与常量同一实例（无第二份对象）")
    void lookupReturnsSameInstance() {
        assertSame(ToolDescriptor.T1, ToolDescriptor.of(ToolNames.GET_DEVICE_STATUS));
        assertSame(ToolDescriptor.T5, ToolDescriptor.of(ToolNames.QUERY_SPARE_STOCK));
    }

    @Test
    @DisplayName("D-05 T1/T2 无三态开关用显式占位串，禁 null")
    void noSwitchToolsUseExplicitEmptyKey() {
        for (ToolDescriptor d : List.of(ToolDescriptor.T1, ToolDescriptor.T2)) {
            assertEquals(ToolDescriptor.ENABLED_KEY_NONE, d.enabledKey(),
                    d.name() + " 无开关应取 ENABLED_KEY_NONE");
            assertFalse(d.hasEnabledKey(), d.name() + " 误报有开关");
        }
    }

    @Test
    @DisplayName("D-06 开关键常量值与 yml 在册键一致（描述符不得指向不存在的配置）")
    void enabledKeysExistInApplicationYaml() {
        String yml = readClasspath("application.yml");
        Set<String> paths = yamlFlatKeys(yml);

        for (String key : List.of(ToolDescriptor.T3_ENABLED_KEY,
                ToolDescriptor.T4_ENABLED_KEY, ToolDescriptor.T5_ENABLED_KEY)) {
            assertTrue(paths.contains(key), "描述符开关键 " + key + " 在 application.yml 未在册（点路径展平比对）");
        }
        assertEquals("app.tool.t3.enabled", ToolDescriptor.T3_ENABLED_KEY);
        assertEquals("app.tool.t4.enabled", ToolDescriptor.T4_ENABLED_KEY);
        assertEquals("app.tool.t5.enabled", ToolDescriptor.T5_ENABLED_KEY);
        assertEquals("false", yamlLeafDefault(yml, ToolDescriptor.T3_ENABLED_KEY), "T3 缺省应为禁用");
        assertEquals("false", yamlLeafDefault(yml, ToolDescriptor.T4_ENABLED_KEY), "T4 缺省应为禁用");
        assertEquals("false", yamlLeafDefault(yml, ToolDescriptor.T5_ENABLED_KEY), "T5 缺省应为禁用");
        // H17/H18 两新键在册且默认值与预算推导同源（4 = maxToolCallsPerTurn；29000 = 60000-30000-1000）
        assertTrue(paths.contains("app.tool.concurrency.max-inflight"), "并发闸键未在册");
        assertTrue(paths.contains("app.tool.chain.max-wall-ms"), "链级墙钟键未在册");
        assertEquals("4", yamlLeafDefault(yml, "app.tool.concurrency.max-inflight"), "max-inflight 默认漂移");
        assertEquals("29000", yamlLeafDefault(yml, "app.tool.chain.max-wall-ms"), "链级墙钟默认漂移");
    }

    @Test
    @DisplayName("D-07 执行体 @Value 实注键＝描述符常量（消费方接线自证，防只改描述符漏改注入点）")
    void toolValueAnnotationsReadDescriptorKeys() throws Exception {
        assertValueKeyWired(ToolDescriptor.T3, MaintenanceTicketTool.class,
                "com/zl/d55/tool/MaintenanceTicketTool.java", "T3_ENABLED_KEY");
        assertValueKeyWired(ToolDescriptor.T4, SparePartTool.class,
                "com/zl/d55/tool/SparePartTool.java", "T4_ENABLED_KEY");
        assertValueKeyWired(ToolDescriptor.T5, SpareStockTool.class,
                "com/zl/d55/tool/SpareStockTool.java", "T5_ENABLED_KEY");
    }

    @Test
    @DisplayName("D-08 argsType 为对应执行体的嵌套入参类型（装配面与执行体同一反序列化目标）")
    void argsTypesAreToolInnerRecords() {
        Map<ToolDescriptor, Class<?>> expect = Map.of(
                ToolDescriptor.T1, DeviceStatusTool.DeviceStatusArgs.class,
                ToolDescriptor.T2, FaultManualSearchTool.FaultManualArgs.class,
                ToolDescriptor.T3, MaintenanceTicketTool.TicketArgs.class,
                ToolDescriptor.T4, SparePartTool.SparePartArgs.class,
                ToolDescriptor.T5, SpareStockTool.SpareStockArgs.class);
        for (Map.Entry<ToolDescriptor, Class<?>> e : expect.entrySet()) {
            assertSame(e.getValue(), e.getKey().argsType(), e.getKey().name() + " argsType 漂移");
            assertTrue(e.getValue().isRecord(), e.getKey().argsType().getSimpleName() + " 非 record");
        }
    }

    @Test
    @DisplayName("D-09 Schema 资源名可在 classpath 命中，且与工厂读取的原文一致")
    void schemaResourcesResolveAndMatchFactory() {
        Map<ToolDescriptor, String> raw = Map.of(
                ToolDescriptor.T1, ToolDefinitionFactory.rawT1Schema(),
                ToolDescriptor.T2, ToolDefinitionFactory.rawT2Schema(),
                ToolDescriptor.T3, ToolDefinitionFactory.rawT3Schema(),
                ToolDescriptor.T4, ToolDefinitionFactory.rawT4Schema(),
                ToolDescriptor.T5, ToolDefinitionFactory.rawT5Schema());
        for (Map.Entry<ToolDescriptor, String> e : raw.entrySet()) {
            ClassPathResource res = new ClassPathResource(e.getKey().schemaResource());
            assertTrue(res.exists(),
                    e.getKey().name() + " Schema 资源不存在：" + e.getKey().schemaResource());
            String onDisk = readClasspath(e.getKey().schemaResource());
            assertEquals(onDisk, e.getValue(), e.getKey().name() + " 工厂原文与磁盘件不一致");
            assertTrue(onDisk.contains(e.getKey().name()),
                    e.getKey().name() + " Schema 件内 title/name 未含工具名");
        }
    }

    @Test
    @DisplayName("D-10 装配面与执行体源码零工具名字面量（§8.2 禁第二份副本，机械核验）")
    void noSecondCopyOfToolNameLiterals() {
        List<String> offenders = new ArrayList<>();
        for (String path : List.of(
                "com/zl/d55/tool/ToolRegistry.java",
                "com/zl/d55/tool/ToolInputValidator.java",
                "com/zl/d55/tool/meta/ToolRiskMetadata.java",
                "com/zl/d55/tool/MaintenanceTicketTool.java",
                "com/zl/d55/tool/SparePartTool.java",
                "com/zl/d55/tool/SpareStockTool.java")) {
            String src = readSource(path);
            for (String name : ALL_TOOL_NAMES) {
                if (src.contains("\"" + name + "\"")) {
                    offenders.add(path + " -> \"" + name + "\"");
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                "存在第二份工具名字面量副本（§8.2 违例）：" + offenders);
    }

    @Test
    @DisplayName("D-11 deadline 唯一取自元数据且在 R1 上限内（链级预算的可算前提）")
    void deadlinesSourcedFromMetaWithinCap() {
        long chainWorst = ToolDescriptor.T1.meta().deadlineMs();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            long ms = d.meta().deadlineMs();
            assertTrue(ms > 0 && ms <= 30_000L, d.name() + " deadline 越界：" + ms);
        }
        // 口径与 yml L269-270 / d51-protocol.json §4 完全一致（先前写作"3 轮工具"是弱化版，
        // 漏了 T2 的 5000，会把 59000 的低估值当成达标）：
        //   首轮模型 30000 + 工具轮 T2+T3+T4+T5（= MAX_TOOL_CALLS_PER_TURN 次）
        long toolWall = ToolDescriptor.T2.meta().deadlineMs()
                + ToolDescriptor.T3.meta().deadlineMs()
                + ToolDescriptor.T4.meta().deadlineMs()
                + ToolDescriptor.T5.meta().deadlineMs();
        long reachable = 30_000L + toolWall;
        assertEquals(29_000L, toolWall, "工具轮墙钟求和应=29000（T2 5000 + T3/T4/T5 各 8000）");
        assertEquals(59_000L, reachable, "可达最坏链应=59000（对 60000 余 1000，H18）");
        assertTrue(reachable <= 60_000L, "可达最坏链耗时超 60000ms 预算：" + reachable);
        // 链级工具墙钟必须等于工具轮求和——两处推导同源，禁各写一个 29000
        assertEquals(toolWall, ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS,
                "DEFAULT_CHAIN_MAX_WALL_MS 与 deadline 求和脱钩（DEF-A 回退）");
        assertTrue(chainWorst > 0);
    }

    // ==================================================== 缺陷扫描整改自证（DEF-A/B/C）

    @Test
    @DisplayName("D-12 T5 Schema 与 D49 件仅 $id/description 不同，校验结构逐字节等（P-1 定性）")
    void t5SchemaDiffersFromD49OnlyInAnnotationKeywords() throws Exception {
        // D49 件不在 classpath（跨模块），按仓库相对路径取；解析不到即抛，禁静默跳过。
        // D55 收口（D131/D133）：本仓无 D49 模块目录，原 "../../D49/D49_ROQOSPI/..." 属跨仓相对路径，
        // 换仓即失效；改读逐字节快照（源件与哈希见 prereq-m5/README.md），判别力不变。
        java.nio.file.Path d49 = ToolTestSupport.prereqRoot().resolve("D49").resolve("r01")
                .resolve("query_spare_stock.schema.json").normalize();
        assertTrue(java.nio.file.Files.exists(d49),
                "D49 T5 件不可达，本断言失去判别力：" + d49.toAbsolutePath());

        ObjectMapper om = new ObjectMapper();
        JsonNode d50 = om.readTree(ToolDefinitionFactory.rawT5Schema());
        JsonNode ref = om.readTree(java.nio.file.Files.readString(d49, StandardCharsets.UTF_8));

        assertTrue(d50.has("$id") && ref.has("$id"), "两件应均含 $id");
        assertTrue(d50.get("$id").asText().contains("d55"),
                "D52 件 $id 未迁代际：" + d50.get("$id").asText());
        assertTrue(ref.get("$id").asText().contains("d49"),
                "D49 件 $id 异常：" + ref.get("$id").asText());

        // 剥掉两个 annotation 关键字后必须深度相等：证明 4 字节差只在叙事文本，无约束漂移。
        ((com.fasterxml.jackson.databind.node.ObjectNode) d50).remove("$id");
        ((com.fasterxml.jackson.databind.node.ObjectNode) d50).remove("description");
        ((com.fasterxml.jackson.databind.node.ObjectNode) ref).remove("$id");
        ((com.fasterxml.jackson.databind.node.ObjectNode) ref).remove("description");
        assertEquals(ref, d50,
                "T5 Schema 结构相对 D49 发生非 annotation 漂移（oneOf/required/enum 等约束被改动）");
    }

    @Test
    @DisplayName("D-13 DEF-C 收敛后回包串与收敛前逐字恒等，且与 ResultCode 同源")
    void backendFailPayloadUnchangedAfterDedup() throws Exception {
        Field cf = ToolExecutionService.class.getDeclaredField("BACKEND_FAIL_CODE");
        Field mf = ToolExecutionService.class.getDeclaredField("BACKEND_FAIL_MESSAGE");
        Field pf = ToolExecutionService.class.getDeclaredField("BACKEND_FAIL_PAYLOAD");
        cf.setAccessible(true);
        mf.setAccessible(true);
        pf.setAccessible(true);

        // H21 等价基线：5 处收敛为一个常量后，回包串必须与重构前那 5 份字面量逐字节相同。
        assertEquals("{\"error\":\"BACKEND_FAIL\",\"code\":\"5000\",\"message\":\"系统繁忙，请稍后重试\"}",
                pf.get(null),
                "DEF-C 改变了回给模型的 JSON 串（模型可见输出漂移，属行为变更）");

        // 与 common 层枚举的一致性：本类不 import ResultCode，故在此机器锁定，防两路各说各话。
        assertEquals(String.valueOf(ResultCode.SYSTEM_ERROR.getCode()), cf.get(null),
                "类内 5000 与 ResultCode.SYSTEM_ERROR 码位脱钩");
        assertEquals(ResultCode.SYSTEM_ERROR.getMsg(), mf.get(null),
                "类内文案与 ResultCode.SYSTEM_ERROR.msg 脱钩（原为逐字重复，收敛后须仍可证一致）");
    }

    @Test
    @DisplayName("D-14 链级预算由 deadline 推导且取值恒等 29000（DEF-A 不回退）")
    void chainWallDerivedFromDeadlines() {
        long expect = ToolRiskMetadata.T2_FAULT_MANUAL.deadlineMs()
                + ToolRiskMetadata.T3_MAINTENANCE_TICKET.deadlineMs()
                + ToolRiskMetadata.T4_SPARE_PART.deadlineMs()
                + ToolRiskMetadata.T5_SPARE_STOCK.deadlineMs();
        assertEquals(expect, ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS,
                "链级缺省不再是 deadline 求和（DEF-A 副本回退）");
        assertEquals(29_000L, ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS,
                "链级缺省取值变化（整改前后须恒等，否则 H21 基线破裂）");
        // T1 不进工具轮（首轮恒被占），故不得计入链级工具墙钟
        assertTrue(ToolRiskMetadata.T1_DEVICE_STATUS.deadlineMs() > 0);
    }

    @Test
    @DisplayName("D-15 装配桥确实写入服务（配置生效性自证，非只声明不接线）")
    void guardConfigurerActuallyWritesThrough() {
        // 本用例只验"桥 -> 服务字段"接线，不验执行语义，故沿用 Z2/Z3/Z4 的 mock 构造范式。
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        ToolExecutionService svc = new ToolExecutionService(
                org.mockito.Mockito.mock(DeviceStatusTool.class), new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());

        long before = svc.chainWallBudgetMs();
        assertEquals(ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS, before,
                "未装配时应取类内缺省（29000）");

        new ToolGuardConfigurer(svc, 7, 12_345L);
        assertEquals(12_345L, svc.chainWallBudgetMs(), "桥未把链级值写入服务（接线断链）");
        assertEquals(7, svc.concurrencyGate().maxInFlight(), "桥未把并发上限写入闸（接线断链）");

        // 空值必须被忽略而非覆盖成 0/null——容器缺参时保持缺省，禁静默关闸
        new ToolGuardConfigurer(svc, null, null);
        assertEquals(12_345L, svc.chainWallBudgetMs(), "null 入参覆盖了已装配值");
        assertEquals(7, svc.concurrencyGate().maxInFlight(), "null 入参重置了闸上限");

        // 上限非正数不得建 0 许可闸（0 许可=全拒=静默禁用工具执行）
        new ToolGuardConfigurer(svc, 0, null);
        assertEquals(7, svc.concurrencyGate().maxInFlight(), "0 值被当作有效上限写入，会导致全拒");
    }
    // ============================================================ 辅助

    /** 断言执行体构造器上的 {@code @Value} 实注值就是描述符键（接线未漏改）。 */
    private static void assertValueKeyWired(ToolDescriptor d, Class<?> toolClass,
            String sourcePath, String fieldName) throws Exception {
        String expected = "${" + d.enabledKey() + ":false}";
        List<String> seen = new ArrayList<>();
        boolean matched = false;
        for (Constructor<?> c : toolClass.getDeclaredConstructors()) {
            for (Parameter p : c.getParameters()) {
                Value v = p.getAnnotation(Value.class);
                if (v == null) {
                    continue;
                }
                seen.add(v.value());
                if (v.value().contains(d.enabledKey())) {
                    matched = true;
                    assertEquals(expected, v.value(),
                            d.name() + " 执行体注入串与描述符键不同源：" + v.value());
                }
            }
        }
        assertTrue(matched, d.name() + " 执行体未按描述符键注入 @Value，实见=" + seen);

        // 变异正例：只比运行时值不足以判别"漏改注入点"——键字面量与常量拼出的串完全相同。
        // 故必须源码级断言 @Value 行引用描述符常量字段，否则 8.2 的"禁第二份字面量"不可证。
        List<String> valueLines = new ArrayList<>();
        for (String line : readSource(sourcePath).split("\n")) {
            if (line.contains("@Value") && (line.contains("enabled") || line.contains("ENABLED"))) {
                valueLines.add(line.trim());
            }
        }
        assertFalse(valueLines.isEmpty(), d.name() + " 源码无 @Value 开关注入行");
        for (String vl : valueLines) {
            assertTrue(vl.contains("ToolDescriptor." + fieldName),
                    d.name() + " @Value 仍写键字面量而非引描述符常量：" + vl);
        }
    }

    /** 具名入口分派表（与 ToolInputValidator 的薄委托一一对应）。 */
    private List<String> callNamedEntry(String toolName, String json) {
        if (ToolNames.GET_DEVICE_STATUS.equals(toolName)) {
            return validator.validateDeviceStatusInput(json);
        }
        if (ToolNames.SEARCH_FAULT_MANUAL.equals(toolName)) {
            return validator.validateFaultManualInput(json);
        }
        if (ToolNames.QUERY_MAINTENANCE_TICKET.equals(toolName)) {
            return validator.validateMaintenanceTicketInput(json);
        }
        if (ToolNames.QUERY_SPARE_PART.equals(toolName)) {
            return validator.validateSparePartInput(json);
        }
        if (ToolNames.QUERY_SPARE_STOCK.equals(toolName)) {
            return validator.validateSpareStockInput(json);
        }
        throw new IllegalArgumentException("无具名入口: " + toolName);
    }

    private static Map<String, String> validSamples() {
        return Map.of(
                ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"SN-CNC-0001\"}",
                ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却泵异常\",\"topK\":3,\"documentId\":\"DOC-CNC-COOLING-001\"}",
                ToolNames.QUERY_MAINTENANCE_TICKET, "{\"deviceSerial\":\"SN-CNC-0001\"}",
                ToolNames.QUERY_SPARE_PART, "{\"partKeyword\":\"轴承\",\"faultCode\":\"E-102\"}",
                ToolNames.QUERY_SPARE_STOCK, "{\"partCode\":\"P-1001\"}");
    }

    private static Map<String, String> invalidSamples() {
        return Map.of(
                ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"@@\"}",
                ToolNames.SEARCH_FAULT_MANUAL, "{\"query\":\"冷\",\"topK\":99}",
                ToolNames.QUERY_MAINTENANCE_TICKET, "{}",
                ToolNames.QUERY_SPARE_PART, "{\"partKeyword\":\"轴\"}",
                ToolNames.QUERY_SPARE_STOCK, "{\"partCode\":\"P-1\",\"deviceModel\":\"M-1\"}");
    }

    private static Set<String> diff(Set<String> a, Set<String> b) {
        Set<String> r = new LinkedHashSet<>(a);
        r.removeAll(b);
        return r;
    }

    private static String readClasspath(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("读取 classpath 失败: " + path + " -> " + e, e);
        }
    }

    /**
     * 读主源码文本做源码级自证。surefire 工作目录＝模块 basedir（实测本仓 pom 未覆写
     * {@code workingDirectory}），故相对路径 {@code src/main/java/...} 稳定可解析；
     * 解析不到即抛，<b>禁静默跳过</b>（跳过会让 D-03/D-10 变成假绿）。
     */
    private static String readSource(String relativePath) {
        java.nio.file.Path p = java.nio.file.Path.of("src/main/java", relativePath);
        if (!java.nio.file.Files.exists(p)) {
            throw new AssertionError("主源码不可达（工作目录假设破裂）：" + p.toAbsolutePath());
        }
        try {
            return java.nio.file.Files.readString(p, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("读源码失败: " + p, e);
        }
    }

    /** 断言"调用本身不抛"，把异常与校验失败区分开（H15 要求拒绝走返回值不走异常）。 */
    private static List<String> assertDoesNotThrowList(java.util.function.Supplier<List<String>> s) {
        try {
            return s.get();
        } catch (Throwable t) {
            throw new AssertionError("校验层抛出异常而非返回拒绝（应为 INVALID_ARGS 返回值）：" + t, t);
        }
    }
    /**
     * 把嵌套树形 YAML 按缩进栈展平为点路径集合（只推键路径，不解析值语义）。
     * 零依赖：本模块测试类路径的 snakeyaml 可用性<b>未实证</b>（dep-tree 证据件为裁剪件，
     * 不可据"没写"断言"没有"），故不引入新依赖，自实现确定性展平。
     */
    private static Set<String> yamlFlatKeys(String yml) {
        Set<String> out = new LinkedHashSet<>();
        List<String> keys = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();
        for (String line : yml.split("\n")) {
            if (line.isBlank() || line.stripLeading().startsWith("#")
                    || line.stripLeading().startsWith("- ")) {
                continue;
            }
            int ci = line.indexOf(':');
            if (ci <= 0) {
                continue;
            }
            String key = line.substring(0, ci).trim();
            if (!key.matches("[A-Za-z0-9_.-]+")) {
                continue;
            }
            int indent = line.length() - line.stripLeading().length();
            while (!cols.isEmpty() && cols.get(cols.size() - 1) >= indent) {
                cols.remove(cols.size() - 1);
                keys.remove(keys.size() - 1);
            }
            keys.add(key);
            cols.add(indent);
            out.add(String.join(".", keys));
        }
        return out;
    }

    /** 取点路径叶子 {@code ${ENV:default}} 的 default 段；无占位符时返回原值串。 */
    private static String yamlLeafDefault(String yml, String dottedPath) {
        String[] parts = dottedPath.split("\\.");
        List<String> keys = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();
        for (String line : yml.split("\n")) {
            if (line.isBlank() || line.stripLeading().startsWith("#")
                    || line.stripLeading().startsWith("- ")) {
                continue;
            }
            int ci = line.indexOf(':');
            if (ci <= 0) {
                continue;
            }
            String key = line.substring(0, ci).trim();
            if (!key.matches("[A-Za-z0-9_.-]+")) {
                continue;
            }
            int indent = line.length() - line.stripLeading().length();
            while (!cols.isEmpty() && cols.get(cols.size() - 1) >= indent) {
                cols.remove(cols.size() - 1);
                keys.remove(keys.size() - 1);
            }
            keys.add(key);
            cols.add(indent);
            if (keys.size() != parts.length) {
                continue;
            }
            boolean hit = true;
            for (int i = 0; i < parts.length; i++) {
                if (!keys.get(i).equals(parts[i])) {
                    hit = false;
                    break;
                }
            }
            if (!hit) {
                continue;
            }
            String val = line.substring(ci + 1).trim();
            int d = val.lastIndexOf(':');
            if (val.startsWith("${") && val.endsWith("}") && d > 2) {
                return val.substring(d + 1, val.length() - 1);
            }
            return val;
        }
        throw new AssertionError("YAML 点路径未命中（yml 与描述符不同源）: " + dottedPath);
    }
}
