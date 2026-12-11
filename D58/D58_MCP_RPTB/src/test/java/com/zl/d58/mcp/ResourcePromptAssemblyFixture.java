// [D58-R01] 新增支撑件（任务书 §9.2 合计行：10 新增类共享夹具，仿 DeviceToolAssemblyFixture 体例，@Test=0）。
package com.zl.d58.mcp;

import com.zl.d58.knowledge.KnowledgeCorpus;
import com.zl.d58.prompt.PromptTemplateRepository;
import com.zl.d58.prompt.PromptTemplateService;
import com.zl.d58.prompt.PromptTemplateValidator;
import com.zl.d58.prompt.model.PromptTemplateEntity;
import com.zl.d58.prompt.model.TemplateStatus;
import com.zl.d58.prompt.model.TemplateVariable;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：L2/单元测试族的<b>共享装配夹具</b>（非测试类，不带 Test 后缀，@Test=0——件数尺 23 的支撑 3 件之一）。
 * 判据来源：任务书 §9.2 合计行（A-62 不批 → 夹具全内存构造）、§7.4（prompt 数据只读复用，
 * 测试禁写真库——内存 fake repo 是"权限夹具全内存"决策在模板面的镜像）。
 *
 * <p><b>为什么不复用 {@code InMemoryPromptTemplateRepository}</b>：该实现标注 @Deprecated
 * 且禁止新代码注入（§1.16 精读结论）；本夹具自带最小 {@link FakeRepo}——只有 service 三方法
 * （detail/resolveEnabledRoleTemplate/render）实际触达的 4 个接口面，deleted 标志独立可控
 * （R-8 的 DISABLED/deleted 双态负向需要）。</p>
 *
 * <p><b>两支设备模板的构造口径</b>：templateId==scene==name 的 F-17 真值形态 + H81 逐字
 * description + 单变量（required=false 带默认值）。渲染正文用最小占位符形态，避免把 ST4
 * 语法测试（前代在册）重复搬进本代。</p>
 */
final class ResourcePromptAssemblyFixture {

    /** H81 逐字（禁改写——契约测试断言源）。 */
    static final String DESC_TECH_ENGINEER =
            "D18 技术工程师：归纳故障现象、形成工单分类候选与信息缺口，不自动建单派单。";
    static final String DESC_DEVICE_CUSTOMER_SERVICE =
            "D18 设备客服：受理设备故障、澄清缺失信息、表达不确定性，不伪造知识库引用。";

    private ResourcePromptAssemblyFixture() {
    }

    /** 最小内存仓储 fake：4 接口面 + deleted 独立位（findAllActive 过滤 deleted）。 */
    static final class FakeRepo implements PromptTemplateRepository {

        private final Map<String, PromptTemplateEntity> store = new ConcurrentHashMap<>();

        FakeRepo saveAll(List<PromptTemplateEntity> entities) {
            entities.forEach(e -> store.put(e.getTemplateId(), e));
            return this;
        }

        /** 数据漂移模拟位：直改状态（R-8 臂的 DISABLED/deleted 触发通道，禁走 service 写面）。 */
        void mutate(String templateId, TemplateStatus status, boolean deleted) {
            PromptTemplateEntity e = store.get(templateId);
            if (e == null) {
                throw new IllegalStateException("fixture 无此模板: " + templateId);
            }
            e.setStatus(status);
            e.setDeleted(deleted);
        }

        @Override
        public List<PromptTemplateEntity> findAllActive() {
            List<PromptTemplateEntity> out = new ArrayList<>();
            for (PromptTemplateEntity e : store.values()) {
                if (!e.isDeleted()) {
                    out.add(e);
                }
            }
            return List.copyOf(out);
        }

        @Override
        public Optional<PromptTemplateEntity> findActiveById(String templateId) {
            return findAnyById(templateId).filter(e -> !e.isDeleted());
        }

        @Override
        public Optional<PromptTemplateEntity> findAnyById(String templateId) {
            return Optional.ofNullable(store.get(templateId));
        }

        @Override
        public PromptTemplateEntity save(PromptTemplateEntity entity) {
            store.put(entity.getTemplateId(), entity);
            return entity;
        }
    }

    /** 模板构造（templateId==scene 的 F-17 真值形态；vars 直接给声明表）。 */
    static PromptTemplateEntity template(String templateId, String scene, TemplateStatus status,
                                         boolean deleted, String description, String content,
                                         List<TemplateVariable> vars) {
        PromptTemplateEntity e = new PromptTemplateEntity();
        e.setTemplateId(templateId);
        e.setName(templateId);
        e.setScene(scene);
        e.setDescription(description);
        e.setContent(content);
        e.setVariables(new ArrayList<>(vars));
        e.setStatus(status);
        e.setDeleted(deleted);
        e.setCreatedAt(LocalDateTime.now());
        e.setUpdatedAt(LocalDateTime.now());
        return e;
    }

    /** 白名单两支的默认 ENABLED 形态（R-1 契约臂取用；description 逐字 H81）。 */
    static List<PromptTemplateEntity> twoDeviceTemplates() {
        return List.of(
                template("technical_engineer", "technical_engineer", TemplateStatus.ENABLED, false,
                        DESC_TECH_ENGINEER,
                        "你是设备技术工程师。请基于工程范围给出故障归纳：{engineering_scope}",
                        List.of(new TemplateVariable("engineering_scope", false,
                                "本次排查涉及的工程范围", "通用设备故障排查"))),
                template("device_customer_service", "device_customer_service", TemplateStatus.ENABLED, false,
                        DESC_DEVICE_CUSTOMER_SERVICE,
                        "你是设备客服。请先澄清设备上下文再答复：{device_context}",
                        List.of(new TemplateVariable("device_context", false,
                                "用户描述的设备上下文", "未提供设备信息"))));
    }

    static FakeRepo repoOf(List<PromptTemplateEntity> templates) {
        return new FakeRepo().saveAll(templates);
    }

    /** 真 service（只 stub 仓储——§3.2 C1 业务留在原服务，本代 Prompt 面零重写）。 */
    static PromptTemplateService promptService(FakeRepo repo) {
        return new PromptTemplateService(repo, new PromptTemplateValidator());
    }

    /** 真语料（classpath 单源装载链，G-1 的合规入口；构造=ObjectMapper+KnowledgeProperties，
     * load 为 void 装载臂——D195 实测签名，禁 fluent 假设）。 */
    static KnowledgeCorpus corpus() {
        KnowledgeCorpus c = new KnowledgeCorpus(new com.fasterxml.jackson.databind.ObjectMapper(),
                new com.zl.d58.knowledge.KnowledgeProperties());
        c.load();
        return c;
    }

    static FaultManualResourceProvider resourceProvider(int maxChars) {
        return new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(), corpus(), maxChars);
    }

    /** 合成超长快照臂（真实语料不触发预算，§1.11 限额可测性——内存造，禁塞临时文件）。 */
    static FaultManualResourceProvider resourceProviderWithChunks(
            int maxChars, com.zl.d58.knowledge.KnowledgeChunk... chunks) {
        return new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                () -> List.of(chunks), maxChars);
    }

    static EquipmentPromptProvider promptProvider(PromptTemplateService service) {
        return new EquipmentPromptProvider(service);
    }

    /** 开关位组合（§7.2 拒启矩阵的四个维度一次给齐）。 */
    static McpLocalProperties props(boolean totalEnabled, boolean resourceEnabled,
                                    int maxChars, boolean promptEnabled) {
        McpLocalProperties p = new McpLocalProperties();
        p.setEnabled(totalEnabled);
        p.getResource().setEnabled(resourceEnabled);
        p.getResource().setMaxChars(maxChars);
        p.getPrompt().setEnabled(promptEnabled);
        return p;
    }

    static McpLocalProperties rptOn(int maxChars) {
        return props(true, true, maxChars, true);
    }
}
