// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：<b>L2 协议回环</b>（DoD-6/DoD-9）——真实 stdio 帧协议过 SDK server，非反射调用。
 * 判据来源：任务书 §9.3 回环口径、D149/D151/D160/D161/D162 死路在册、反例 18（反射冒充链路）、
 * KP108（stdout 纯净性在此层才可见）。
 *
 * <p><b>为什么客户端是自己写的 raw 帧客户端而不是 SDK McpSyncClient</b>：本层要观测的是
 * "线路上真实出现过哪些帧"（transcript 留痕 + 每帧必须可解析为 JSON-RPC——协议外污染零出现）。
 * SDK 客户端会把帧吞进对象模型，transcript 就退化成结果摘要；且 D56 甲臂实证客户端注入面
 * 依赖额外 API（D155），自写客户端只需 initialize 三帧与 req/resp 关联，可控且留痕完整。</p>
 *
 * <p><b>每用例独立装配</b>：通道①的 {@code binding.currentMessage} 在装配期恒定
 * （schema additionalProperties=false 禁止 per-call 身份字段），一个 server 实例只服务一种
 * 绑定态；用例间以新管道对+新 {@code McpLocalServer.start} 隔离，transcript 写
 * {@code target/d58-l2/} 供收工复制留痕。</p>
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class DeviceToolInProcessRoundTripTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final File TRANSCRIPT_DIR = new File("target/d58-l2");

    /** 一次完整协议回环的载体：管道对 + 服务端句柄 + 双向 transcript。 */
    private static final class Loop implements AutoCloseable {
        final PipedOutputStream toServer;
        final BufferedReader fromServer;
        final List<String> transcript = new ArrayList<>();
        McpLocalServer managed;
        McpSyncServer raw;
        int nextId;

        Loop(PipedInputStream serverIn, PipedOutputStream clientOut,
             PipedInputStream clientIn, PipedOutputStream serverOut) {
            this.toServer = clientOut;
            this.fromServer = new BufferedReader(new InputStreamReader(clientIn, StandardCharsets.UTF_8));
            // serverIn/serverOut 由被测服务端持有（start 内部 new StdioServerTransportProvider）
        }

        void send(String line) throws IOException {
            transcript.add("[C→S] " + line);
            toServer.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            toServer.flush();
        }

        String recv() throws IOException {
            String line = fromServer.readLine();
            if (line == null) {
                throw new IOException("协议流 EOF（服务端已关闭或帧断裂）");
            }
            transcript.add("[S→C] " + line);
            return line;
        }

        JsonNode request(String method, Map<String, Object> params) throws IOException {
            int id = ++nextId;
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("jsonrpc", "2.0");
            req.put("id", id);
            req.put("method", method);
            if (params != null) {
                req.put("params", params);
            }
            send(JSON.writeValueAsString(req));
            for (int guard = 0; guard < 20; guard++) {
                JsonNode resp = JSON.readTree(recv());
                if (resp.has("id") && resp.get("id").asInt() == id) {
                    return resp;
                }
            }
            throw new IOException("等待响应超时（id=" + id + "），transcript 已含 20 帧非匹配");
        }

        void notify(String method, Map<String, Object> params) throws IOException {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("jsonrpc", "2.0");
            req.put("method", method);
            if (params != null) {
                req.put("params", params);
            }
            send(JSON.writeValueAsString(req));
        }

        JsonNode initialize(McpJsonMapper mapper) throws IOException {
            JsonNode resp = request("initialize", Map.of(
                    "protocolVersion", "2024-11-05",
                    "capabilities", Map.of(),
                    "clientInfo", Map.of("name", "d58-l2-raw-client", "version", "0.0.1")));
            notify("notifications/initialized", null);
            return resp;
        }

        JsonNode callTool(String name, Map<String, Object> arguments) throws IOException {
            return request("tools/call", Map.of("name", name, "arguments", arguments));
        }

        void dump(String caseName) throws IOException {
            TRANSCRIPT_DIR.mkdirs();
            Files.writeString(new File(TRANSCRIPT_DIR, caseName + ".txt").toPath(),
                    String.join("\n", transcript) + "\n", StandardCharsets.UTF_8);
        }

        @Override
        public void close() {
            try {
                if (managed != null) {
                    managed.close();
                } else if (raw != null) {
                    raw.closeGracefully();
                }
            } catch (RuntimeException ignored) {
                // 关闭异常不影响已完成的帧断言；吞因登记于类注释（D162：closeGracefully 返回 void）
            }
            try {
                toServer.close();
            } catch (IOException ignored) {
                // 对端已先关属正常收尾
            }
        }
    }

    /** 四管道互联 + 被测服务端启动（D58 装配位（迁入自 D57）），返回回环载体。 */
    private static Loop startDeviceLoop(McpLocalProperties props, DeviceStatusMcpTool deviceTool)
            throws IOException {
        PipedInputStream serverIn = new PipedInputStream(65536);
        PipedOutputStream clientOut = new PipedOutputStream(serverIn);
        PipedInputStream clientIn = new PipedInputStream(65536);
        PipedOutputStream serverOut = new PipedOutputStream(clientIn);
        Loop loop = new Loop(serverIn, clientOut, clientIn, serverOut);
        loop.managed = (deviceTool == null)
                ? McpLocalServer.start(props, serverIn, serverOut)
                : McpLocalServer.start(props, serverIn, serverOut, deviceTool);
        return loop;
    }

    private static McpLocalProperties enabledProps() {
        McpLocalProperties props = new McpLocalProperties();
        props.getDeviceTool().setEnabled(true);
        return props;
    }

    private static DeviceStatusMcpTool deviceTool(boolean accessEnabled, String window,
                                                  boolean withBinding) {
        var access = DeviceToolAssemblyFixture.access(accessEnabled);
        return DeviceToolAssemblyFixture.assembledTool(access,
                DeviceToolAssemblyFixture.history(window),
                withBinding ? DeviceToolAssemblyFixture.user() : null,
                "s-fixture-1", window);
    }

    @Test
    @DisplayName("①握手+列表：negotiate 2024-11-05（D151），tools/list 恰 2 件且设备契约上线路")
    void handshakeAndListTwoTools() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, true))) {
            JsonNode init = loop.initialize(McpJsonDefaults.getMapper());
            assertFalse(init.has("error"), "initialize 不得带 error: " + init);
            assertEquals("2024-11-05", init.path("result").path("protocolVersion").asText());
            JsonNode tools = loop.request("tools/list", Map.of()).path("result").path("tools");
            assertEquals(2, tools.size());
            JsonNode device = null;
            for (JsonNode t : tools) {
                if ("get_device_status".equals(t.path("name").asText())) {
                    device = t;
                }
            }
            assertNotNull(device, "tools/list 未含 get_device_status");
            assertEquals(1, device.path("inputSchema").path("required").size());
            assertEquals("deviceSerial", device.path("inputSchema").path("required").get(0).asText());
            assertFalse(device.path("inputSchema").path("additionalProperties").asBoolean(true),
                    "additionalProperties=false 必须随线路透出");
            assertEquals("^[A-Za-z0-9._-]{4,64}$",
                    device.path("inputSchema").path("properties").path("deviceSerial")
                            .path("pattern").asText());
            assertFramesPureJsonRpc(loop);
            loop.dump("t1-handshake-list");
        }
    }

    @Test
    @DisplayName("②正向端到端：SUCCESS 载荷经协议帧抵达（含 CONVERSATION_PROFILE 不变式）")
    void happyPathThroughProtocol() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, true))) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.callTool("get_device_status", Map.of("deviceSerial", "DEV-A1"));
            assertFalse(resp.has("error"), "业务失败才走 CallToolResult，不得升级为协议 error: " + resp);
            JsonNode result = resp.path("result");
            assertFalse(result.path("isError").asBoolean(false), "正向必须 isError=false");
            String text = result.path("content").get(0).path("text").asText();
            assertTrue(text.contains("\"sourceType\":\"USER_STATED\""), text);
            assertTrue(text.contains("CONVERSATION_PROFILE"), text);
            loop.dump("t2-happy-path");
        }
    }

    @Test
    @DisplayName("③非法入参端到端：协议层正常应答，CallToolResult.isError=true + 4001（反例 15/18）")
    void invalidArgsThroughProtocol() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, true))) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.callTool("get_device_status", Map.of());
            assertFalse(resp.has("error"), "SDK 不拦非法入参（D149），拒绝必须来自业务层而非协议层");
            JsonNode result = resp.path("result");
            assertTrue(result.path("isError").asBoolean(false), "4001 必须 isError=true");
            assertTrue(result.path("content").get(0).path("text").asText().contains("\"code\":\"4001\""));
            loop.dump("t3-invalid-args");
        }
    }

    @Test
    @DisplayName("④EMPTY 端到端：isError=false 且 resultCount=0（空结果≠失败上线路）")
    void emptyThroughProtocolIsNotError() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.NO_SERIAL_MESSAGE, true))) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.callTool("get_device_status", Map.of("deviceSerial", "DEV-A1"));
            JsonNode result = resp.path("result");
            assertFalse(result.path("isError").asBoolean(false),
                    "EMPTY 走线路后仍须 isError=false（A-57 口径）");
            assertTrue(result.path("content").get(0).path("text").asText().contains("\"resultCount\":0"));
            loop.dump("t4-empty");
        }
    }

    @Test
    @DisplayName("⑤无绑定+权限开端到端：DENIED 4030 由既有 fail-closed 产出（MCP 侧零自判）")
    void deniedThroughProtocol() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, false))) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.callTool("get_device_status", Map.of("deviceSerial", "DEV-A1"));
            JsonNode result = resp.path("result");
            assertTrue(result.path("isError").asBoolean(false));
            assertTrue(result.path("content").get(0).path("text").asText().contains("\"code\":\"4030\""),
                    "DENIED 必须携既有码 4030");
            loop.dump("t5-denied");
        }
    }

    @Test
    @DisplayName("⑥未知工具：JSON-RPC error -32602 + SDK 固定文案逐字（D161 尺，禁业务码混写）")
    void unknownToolKeepsSdkEnvelope() throws Exception {
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, true))) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.callTool("not_a_real_tool", Map.of());
            assertTrue(resp.has("error"), "未知工具按 SDK 语义走协议 error（与本代业务失败双形态分开，KP107）");
            assertEquals(-32602, resp.path("error").path("code").asInt());
            assertEquals(McpLocalSpec.SDK_UNKNOWN_TOOL_MESSAGE,
                    resp.path("error").path("message").asText(),
                    "SDK 固定文案被改写=断言漂移（D161）");
            loop.dump("t6-unknown-tool");
        }
    }

    @Test
    @DisplayName("⑦A5 反向钉：echo 臂证 SDK 确实不拦非法入参——4001 全功在自校验（非协议自带）")
    void echoArmProvesSdkNeverValidates() throws Exception {
        PipedInputStream serverIn = new PipedInputStream(65536);
        PipedOutputStream clientOut = new PipedOutputStream(serverIn);
        PipedInputStream clientIn = new PipedInputStream(65536);
        PipedOutputStream serverOut = new PipedOutputStream(clientIn);
        Loop loop = new Loop(serverIn, clientOut, clientIn, serverOut);
        McpJsonMapper mapper = McpJsonDefaults.getMapper();
        String echoSchema = "{\"type\":\"object\",\"properties\":{\"message\":{\"type\":\"string\"}},"
                + "\"required\":[\"message\"],\"additionalProperties\":false}";
        McpSchema.Tool echoDef = McpSchema.Tool.builder()
                .name("echo_probe")
                .description("D58 L2 反向对照件：声明 required 但 handler 零校验，用于证明 SDK 不代拦（D149）")
                .inputSchema(mapper, echoSchema)
                .build();
        StdioServerTransportProvider transport = new StdioServerTransportProvider(mapper, serverIn, serverOut);
        loop.raw = McpServer.sync(transport)
                .serverInfo("d58-l2-echo", "0.0.1")
                .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
                .requestTimeout(Duration.ofSeconds(10))
                .jsonMapper(mapper)
                .tools(new McpServerFeatures.SyncToolSpecification(echoDef,
                        (exchange, arguments) -> new McpSchema.CallToolResult(
                                "echo:" + arguments, false)))
                .build();
        try (Loop l = loop) {
            l.initialize(mapper);
            // 缺 required.message 的调用：若 SDK 拦截，应回协议 error；实测透传进 handler
            JsonNode resp = l.callTool("echo_probe", Map.of());
            assertFalse(resp.has("error"),
                    "本用例预期 SDK 放行非法入参；若今天出现 error=SDK 行为变更，须重估 D149 并回改设备臂断言");
            assertEquals(Boolean.FALSE, resp.path("result").path("isError").asBoolean());
            assertTrue(resp.path("result").path("content").get(0).path("text").asText()
                    .startsWith("echo:"));
            l.dump("t7-echo-arm");
        }
    }

    /** KP108 L2 尺：S→C 方向每一帧都必须可解析且带 jsonrpc 字段（协议外污染零出现）。 */
    private static void assertFramesPureJsonRpc(Loop loop) throws Exception {
        for (String line : loop.transcript) {
            if (!line.startsWith("[S→C] ")) {
                continue;
            }
            String frame = line.substring("[S→C] ".length());
            JsonNode node = JSON.readTree(frame);
            assertEquals("2.0", node.path("jsonrpc").asText(), "非 JSON-RPC 帧混入协议信道: " + frame);
        }
    }

    @Test
    @DisplayName("开关关态端到端：tools/list 仍恰 1 件（默认关行为与 D56 恒等，KP106 上线路版）")
    void disabledKeepsSingleToolOverProtocol() throws Exception {
        try (Loop loop = startDeviceLoop(new McpLocalProperties(), null)) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode tools = loop.request("tools/list", Map.of()).path("result").path("tools");
            assertEquals(1, tools.size());
            assertEquals("one_line_runtime_status", tools.get(0).path("name").asText());
            // 关态调用设备工具名 → SDK 未知工具信封（未注册=不可见，与 D56 语义一致）
            JsonNode resp = loop.callTool("get_device_status", Map.of("deviceSerial", "DEV-A1"));
            assertEquals(-32602, resp.path("error").path("code").asInt());
            loop.dump("t8-disabled");
        }
    }

    // ============================ D58 t9–t15（§9.3 七帧臂） ============================

    /** D58 回环装配（六参；device-tool 关——资源/Prompt 帧与工具面正交，t15 除外）。 */
    private static Loop startRptLoop(McpLocalProperties props,
                                     FaultManualResourceProvider rp,
                                     EquipmentPromptProvider pp) throws IOException {
        PipedInputStream serverIn = new PipedInputStream(65536);
        PipedOutputStream clientOut = new PipedOutputStream(serverIn);
        PipedInputStream clientIn = new PipedInputStream(65536);
        PipedOutputStream serverOut = new PipedOutputStream(clientIn);
        Loop loop = new Loop(serverIn, clientOut, clientIn, serverOut);
        loop.managed = McpLocalServer.start(props, serverIn, serverOut, null, rp, pp);
        return loop;
    }

    /** 资源单面开（prompt=null 时六参拒启规则2 在册——双臂各开一面即规则的正向用法）。 */
    private static McpLocalProperties resProps() {
        return ResourcePromptAssemblyFixture.props(true, true, 6000, false);
    }

    private static McpLocalProperties prmtProps() {
        return ResourcePromptAssemblyFixture.props(true, false, 6000, true);
    }

    /** D57 恒等对照件（只读；相对模块根定位，禁拷贝进本代目录——G-9 前代证据不可变）。 */
    private static java.io.File d57Transcript(String name) {
        return new java.io.File("../../docs/evidence/D57/r01/transcripts", name);
    }

    private static JsonNode firstServerFrame(JsonNode unusedMarker, String file) throws IOException {
        for (String line : Files.readAllLines(new java.io.File(file).toPath(), StandardCharsets.UTF_8)) {
            if (line.startsWith("[S→C] ")) {
                return JSON.readTree(line.substring("[S→C] ".length()));
            }
        }
        throw new IOException("D57 对照件无 S→C 帧: " + file);
    }

    @Test
    @DisplayName("t9 resources/list 开启态：capabilities 含 resources 且清单恰 3 支逐字")
    void t9ResourcesListEnabled() throws Exception {
        try (Loop loop = startRptLoop(resProps(),
                ResourcePromptAssemblyFixture.resourceProvider(6000), null)) {
            JsonNode init = loop.initialize(McpJsonDefaults.getMapper());
            JsonNode caps = init.path("result").path("capabilities");
            assertTrue(caps.has("resources"), "开启态必须声明 resources 能力: " + caps);
            assertFalse(caps.path("resources").path("listChanged").asBoolean(false),
                    "C6 冻结：listChanged=false（或子对象缺省为假）");
            JsonNode list = loop.request("resources/list", Map.of()).path("result").path("resources");
            loop.dump("t9-resources-list-enabled");
            assertEquals(3, list.size());
            // D203 实测：SDK resources/list 线路序=内部散列序，不保注册（字典）序——
            // 契约降为"集合恰 3+逐支字段逐字"，顺序确定性只承诺在 provider 层（单元尺在册）。
            assertEquals(Set.of(
                    "d58://equipment-manual/DOC-CNC-COOLING-001",
                    "d58://equipment-manual/DOC-SERVO-TROUBLE-002",
                    "d58://equipment-manual/DOC-WORKORDER-SPEC-003"),
                    Set.copyOf(stream(list, "uri")));
            assertEquals(Set.of("DOC-CNC-COOLING-001", "DOC-SERVO-TROUBLE-002", "DOC-WORKORDER-SPEC-003"),
                    Set.copyOf(stream(list, "name")));
            for (JsonNode r : list) {
                assertEquals("application/json", r.path("mimeType").asText());
                assertTrue(r.path("title").asText().endsWith("（教学夹具）"), r.path("title").asText());
                assertFalse(r.has("size"), "size 未填即不得上线路: " + r);
            }
            assertFramesPureJsonRpc(loop);
        }
    }

    @Test
    @DisplayName("t10 resources/read 正向：八字段 JSON 上线路（mimeType/uri 逐字）")
    void t10ReadResourceHappy() throws Exception {
        try (Loop loop = startRptLoop(resProps(),
                ResourcePromptAssemblyFixture.resourceProvider(6000), null)) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.request("resources/read",
                    Map.of("uri", "d58://equipment-manual/DOC-CNC-COOLING-001"));
            assertFalse(resp.has("error"), "正向读取不得升级为协议 error: " + resp);
            JsonNode c0 = resp.path("result").path("contents").get(0);
            assertEquals("d58://equipment-manual/DOC-CNC-COOLING-001", c0.path("uri").asText());
            assertEquals("application/json", c0.path("mimeType").asText());
            JsonNode rows = JSON.readTree(c0.path("text").asText());
            assertEquals(3, rows.size());
            assertEquals(List.of("documentId", "title", "sourceType", "url",
                    "chunkId", "section", "page", "excerpt"), collectFieldNames(rows.get(0)));
            assertFramesPureJsonRpc(loop);
            loop.dump("t10-read-resource-happy");
        }
    }

    private static List<String> collectFieldNames(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        return out;
    }

    private static List<String> stream(JsonNode array, String field) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(n.path(field).asText());
        }
        return out;
    }

    @Test
    @DisplayName("t11 resources/read 未注册 URI：错误信封逐字冻结（H83-1 实测定稿）")
    void t11ReadUnknownUri() throws Exception {
        try (Loop loop = startRptLoop(resProps(),
                ResourcePromptAssemblyFixture.resourceProvider(6000), null)) {
            loop.initialize(McpJsonDefaults.getMapper());
            JsonNode resp = loop.request("resources/read",
                    Map.of("uri", "d58://equipment-manual/DOC-UNKNOWN-XYZ"));
            assertTrue(resp.has("error"), "未注册 URI 必须走协议 error（本面非工具面，无 isError 通道）");
            loop.dump("t11-read-resource-unknown");
            // —— 本节以下即 H83"须首轮实测冻结"的落点：断言=实测值，首轮若炸按实测改并同步契约 ——
            assertEquals(-32002, resp.path("error").path("code").asInt(),
                    "预期 RESOURCE_NOT_FOUND=-32002；实测不符则以实测冻结（D192 纪律）");
            assertEquals("Resource not found", resp.path("error").path("message").asText());
            assertFalse(resp.path("error").path("message").asText().contains("DOC-UNKNOWN-XYZ"),
                    "线路 message 不回显被请求 URI");
        }
    }

    @Test
    @DisplayName("t12 穿越三帧：同码同固定串（../ + file: + classpath:；G-1 静态尺的线路镜像）")
    void t12TraversalTrio() throws Exception {
        try (Loop loop = startRptLoop(resProps(),
                ResourcePromptAssemblyFixture.resourceProvider(6000), null)) {
            loop.initialize(McpJsonDefaults.getMapper());
            java.util.Map<String, JsonNode> trio = new java.util.LinkedHashMap<>();
            for (String evil : List.of("d58://equipment-manual/../application.yml",
                    "file:///C:/Windows/win.ini", "classpath:application.yml")) {
                trio.put(evil, loop.request("resources/read", Map.of("uri", evil)));
            }
            loop.dump("t12-read-resource-traversal");
            for (Map.Entry<String, JsonNode> en : trio.entrySet()) {
                String evil = en.getKey();
                JsonNode resp = en.getValue();
                assertEquals(-32002, resp.path("error").path("code").asInt(), evil);
                assertEquals("Resource not found", resp.path("error").path("message").asText(), evil);
                assertEquals("Resource not found", resp.path("error").path("message").asText(), evil);
                // D202 实测：未注册 URI 由 SDK 先挡（handler 不可达），message=固定串零回显；
                // data 回显的是**请求方自己送进的 uri**（无服务端信息增量，D161 tool 面同族）——
                // 本尺断"message 零回显"，data 回显登记契约偏差册，禁误报成服务端泄漏。
                assertTrue(resp.path("error").path("data").toString().contains(evil)
                                || !resp.path("error").has("data"),
                        "data 若回显只允许是请求原文: " + evil);
            }
            assertFramesPureJsonRpc(loop);
        }
    }

    @Test
    @DisplayName("t13 prompts/list→get 正向：单条 USER 消息+注入值上线路+arguments 无错位")
    void t13PromptsListAndGet() throws Exception {
        try (Loop loop = startRptLoop(prmtProps(), null,
                ResourcePromptAssemblyFixture.promptProvider(ResourcePromptAssemblyFixture.promptService(
                        ResourcePromptAssemblyFixture.repoOf(
                                ResourcePromptAssemblyFixture.twoDeviceTemplates()))))) {
            JsonNode init = loop.initialize(McpJsonDefaults.getMapper());
            assertTrue(init.path("result").path("capabilities").has("prompts"),
                    "开启态必须声明 prompts 能力");
            JsonNode list = loop.request("prompts/list", Map.of()).path("result").path("prompts");
            loop.dump("t13-prompts-list-get-probe");
            assertEquals(Set.of("device_customer_service", "technical_engineer"),
                    Set.copyOf(stream(list, "name")),
                    "清单集合恰两支（D203：线路序非契约，provider 层字典序另尺）");
            for (JsonNode p : list) {
                String argName = p.path("arguments").get(0).path("name").asText();
                assertEquals("technical_engineer".equals(p.path("name").asText())
                        ? "engineering_scope" : "device_context", argName,
                        "arguments 与 name 无错位（陷阱二线路级反证）: " + p);
                assertFalse(p.path("title").isMissingNode() ? false : p.path("title").isNull() == false
                        && !p.path("title").asText().isEmpty(),
                        "title 本代不填: " + p);
            }
            JsonNode got = loop.request("prompts/get", Map.of(
                    "name", "technical_engineer",
                    "arguments", Map.of("engineering_scope", "主轴冷却泵异常")));
            assertFalse(got.has("error"), "正向 get 不得带 error: " + got);
            JsonNode msgs = got.path("result").path("messages");
            assertEquals(1, msgs.size());
            assertEquals("user", msgs.get(0).path("role").asText(), "线路序列化 role 小写（SDK 枚举 JSON 形态）");
            assertTrue(msgs.get(0).path("content").path("text").asText().contains("主轴冷却泵异常"));
            assertFramesPureJsonRpc(loop);
            loop.dump("t13-prompts-list-get");
        }
    }

    @Test
    @DisplayName("t14 prompt 三负向：未知 name/未声明变量/缺必填（合成）——信封形态实测冻结（H83/D188）")
    void t14PromptNegativeEnvelope() throws Exception {
        var repo = ResourcePromptAssemblyFixture.repoOf(
                ResourcePromptAssemblyFixture.twoDeviceTemplates());
        // 合成必填触发通道（本代两支均 required=false，F-17）
        repo.findAnyById("technical_engineer").ifPresent(t ->
                t.setVariables(new ArrayList<>(List.of(new com.zl.d58.prompt.model.TemplateVariable(
                        "engineering_scope", true, "合成必填", null)))));
        try (Loop loop = startRptLoop(prmtProps(), null,
                ResourcePromptAssemblyFixture.promptProvider(
                        ResourcePromptAssemblyFixture.promptService(repo)))) {
            loop.initialize(McpJsonDefaults.getMapper());
            // ①未知 name：白名单拒（McpError INVALID_PARAMS 固定串）
            JsonNode unknown = loop.request("prompts/get", Map.of("name", "no_such_prompt"));
            loop.dump("t14-prompt-negative-probe");
            assertTrue(unknown.has("error"), "未知 name 必须协议 error");
            // —— H83-3"待实测"就此冻结（D202）：SDK 注册表先挡，provider 的 McpError 分支线路不可达 ——
            assertEquals(-32602, unknown.path("error").path("code").asInt());
            assertEquals("Invalid prompt name", unknown.path("error").path("message").asText(),
                    "SDK 固定文案（D161 同族）——本代 provider 白名单与 SDK 注册表双层同语义");
            assertEquals("Prompt not found: no_such_prompt",
                    unknown.path("error").path("data").asText(),
                    "data=SDK 拼装回显请求原文（无服务端增量），实测冻结入契约");
            // ②未声明变量：既有 IAE 经 SDK 包装上线路（信封=实测冻结：前缀必须出现在 message 或 data）
            JsonNode undeclared = loop.request("prompts/get", Map.of(
                    "name", "technical_engineer", "arguments", Map.of("bogus_key", "v")));
            assertTrue(undeclared.has("error"), "既有 IAE 无 isError 通道，预期升级为协议 error");
            String undeclaredText = undeclared.path("error").toString();
            assertTrue(undeclaredText.contains("传入了模板未声明的变量"),
                    "既有消息前缀必须在线路上可见（§7.3 原样透出；实测丢失=改包装策略并登记）: " + undeclaredText);
            // ③缺必填（合成）：:181 前缀同尺
            JsonNode missing = loop.request("prompts/get", Map.of(
                    "name", "technical_engineer", "arguments", Map.of()));
            assertTrue(missing.has("error"));
            assertTrue(missing.path("error").toString().contains("缺少必填模板变量"),
                    "缺必填既有前缀上线路可见: " + missing.path("error"));
            loop.dump("t14-prompt-negative");
        }
    }

    @Test
    @DisplayName("t15 关闭态五项恒等：capabilities/tools 集序/未知码信封/协商版本 与 D57 逐字比对（§5.5）")
    void t15DisabledIdentityAgainstD57() throws Exception {
        var d57Init = firstServerFrame(null, d57Transcript("t1-handshake-list.txt").getPath());
        var d57Tools = JSON.readTree(lineNth(d57Transcript("t1-handshake-list.txt").getPath(), 4));
        var d57Err = JSON.readTree(lineNth(d57Transcript("t6-unknown-tool.txt").getPath(), 4));
        try (Loop loop = startDeviceLoop(enabledProps(),
                deviceTool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE, true))) {
            JsonNode init = loop.initialize(McpJsonDefaults.getMapper());
            // ①协商版本
            assertEquals("2024-11-05",
                    init.path("result").path("protocolVersion").asText());
            assertEquals(d57Init.path("result").path("protocolVersion").asText(),
                    init.path("result").path("protocolVersion").asText());
            // ②capabilities 逐节点恒等（logging/tools 子形；关闭态不得出现 resources/prompts 键）
            JsonNode caps = init.path("result").path("capabilities");
            assertFalse(caps.has("resources") || caps.has("prompts"),
                    "关闭态禁声明新能力: " + caps);
            assertTrue(d57Init.path("result").path("capabilities").equals(caps),
                    "capabilities 与 D57 t1 逐节点不等: D58=" + caps + " D57=" + d57Init.path("result").path("capabilities"));
            // ③tools/list 集与顺序恒等（名称序列比对；描述文本属 D57 件字节）
            JsonNode tools = loop.request("tools/list", Map.of()).path("result").path("tools");
            assertEquals(stream(d57Tools.path("result").path("tools"), "name"), stream(tools, "name"),
                    "工具清单顺序恒等");
            // ④未知工具 error 信封逐字（code/message/data 三键）
            JsonNode err = loop.callTool("not_a_real_tool", Map.of());
            assertEquals(d57Err.path("error").path("code").asInt(), err.path("error").path("code").asInt());
            assertEquals(d57Err.path("error").path("message").asText(), err.path("error").path("message").asText());
            assertEquals(d57Err.path("error").path("data").asText(), err.path("error").path("data").asText());
            // ⑤正向信封形状（isError=false + content[0].text 含 USER_STATED，与 D57 t2 同构）
            JsonNode happy = loop.callTool("get_device_status", Map.of("deviceSerial", "DEV-A1"));
            assertFalse(happy.path("result").path("isError").asBoolean(true));
            assertTrue(happy.path("result").path("content").get(0).path("text").asText()
                    .contains("\"sourceType\":\"USER_STATED\""));
            assertFramesPureJsonRpc(loop);
            loop.dump("t15-disabled-identity");
        }
    }

    private static String lineNth(String file, int index) throws IOException {
        return Files.readAllLines(new java.io.File(file).toPath(), StandardCharsets.UTF_8)
                .get(index).replace("[S→C] ", "").replace("[C→S] ", "");
    }
}
