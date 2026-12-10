package com.zl.d57.mcp;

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
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D57「暴露设备查询 MCP Tool」（2026-12）。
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
 * {@code target/d57-l2/} 供收工复制留痕。</p>
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class DeviceToolInProcessRoundTripTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final File TRANSCRIPT_DIR = new File("target/d57-l2");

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
                    "clientInfo", Map.of("name", "d57-l2-raw-client", "version", "0.0.1")));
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

    /** 四管道互联 + 被测服务端启动（D57 装配位），返回回环载体。 */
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
                .description("D57 L2 反向对照件：声明 required 但 handler 零校验，用于证明 SDK 不代拦（D149）")
                .inputSchema(mapper, echoSchema)
                .build();
        StdioServerTransportProvider transport = new StdioServerTransportProvider(mapper, serverIn, serverOut);
        loop.raw = McpServer.sync(transport)
                .serverInfo("d57-l2-echo", "0.0.1")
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
}
