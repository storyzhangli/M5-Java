# D59-R2 质量报告（生产装配轮）

## 1. 覆盖矩阵（五条需求 × 证据件）

| 需求 | 主证 | 复证 |
|---|---|---|
| ①生产装配（零第二通道） | McpProductionAssemblyR2Test 11 例 | probe2-stderr.txt 真进程 production-assembled 行 |
| ②对话链路 ToolCallback 接入 | McpToolTurnRouterR2Test 10 例（四路由） | r17 E1 真模型触发→桥→治理→回答全链 |
| ③真实生产 E2E | McpProductionDialogE2eR2Test 2 例 | frameprobe-out-r02.txt 帧级 8 步 + e2e-sequence-r02.md |
| ④生产形态四异常 | process 13 例（r14 全绿） | 断连=kill 臂/超时=slow 臂/不可用=拒连臂/变更=快照差臂 |
| ⑤身份宿主绑定 | bind 三键 G-5r2 三向互证 | p6/e2：模型参数带身份键=4001 整包拒收（比剥离更严） |

## 2. 纯度与纪律

- C1 invokers 单源：装配仅取 `ObjectProvider<ToolExecutionService>` 委派，零旁路执行体（G-2r2 PASS）。
- C9 禁乐观回落：桥不可用→BACKEND_FAIL 5000 禁回落（Router 规则 2，c1/r16 实测）。
- D183 mcp 包禁数据访问：装配件落 config 包（A-82），mcp 包数据访问零命中（G-4r2 PASS）。
- 日志信道：stdio 形下 logback-mcp-stdio.xml 恒 err（G-11r2 PASS，Stdout=纯协议帧实证 frameprobe 4 帧）。

## 3. NOT RUN（如实申报，禁称已验）

1. **服务端慢注入钩子的请求级超时臂（生产装配形态）**：超时异常在 R01 stdio 直连形态已验（#5 族），
   生产装配形态（Dialog 桥→Server）未重注入慢钩子——等价申报=超时语义在链路层由
   BACKEND_FAIL 兜底（p 系列+桥单测覆盖映射），**不称**已做生产形态请求级超时实测。
2. **动态 addTool 真臂**：工具列表变更以**能力快照差**（capabilities listChanged=true 协商实证 +
   tools/list 两次集合对照）等价口径申报；未做运行期动态注册→推送通知→客户端自刷新的全活体臂。
3. **生产形态服务不可用的进程级 kill -9 臂**：不可用臂以"端口拒连/进程未起"形态实测；SIGKILL 级
   中途断供在 R01 断连族覆盖，R2 装配形态未复跑。
4. **多并发对话轮压测**：本轮单轮 E2E×2，未做并发窗口。

## 4. 风险与后续

- D236（R01 测试件自写锚路径）为长期纪律项：任何后续跑批后收工必须恢复该件。
- 装配启动成本实测 ~10s（probe2 Started 10.187s + initialize 12.2s 帧账）——生产接入前建议预热窗口设计。
- AI_API_KEY env 注入（len=35 在位），无硬编码残留（G-1r2 PASS 尺）。
