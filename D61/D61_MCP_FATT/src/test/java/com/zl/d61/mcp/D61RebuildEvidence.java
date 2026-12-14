package com.zl.d61.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 重建／重启协商证据落盘（§10.1 必落件 {@code r01/protocol/d61-rebuild-negotiation.json}）。
 *
 * <p>只登记实测值：协议版本、serverInfo、子进程 pid、握手耗时；不落口令、不落原始帧体
 * （G-24）。文件由测试运行期用 Jackson 生成，禁手编；{@code sessions[]} 供 rb3／rb4 的
 * "重建次数可判"取数，{@code rebuildAfter[]}／{@code restartAfter[]} 满足 §10.1
 * "重建后与重启后各一份"的字段要求（同一条会话可同时写入两类，标签由 {@code kind} 决定）。</p>
 *
 * <p>类名不用代际前缀（线级 §4）。</p>
 */
final class D61RebuildEvidence {

    /** 落盘路径（{@code user.dir}＝模块目录，与既有证据件定式一致）。 */
    static final Path PATH = Path.of(System.getProperty("user.dir"),
            "..", "..", "docs", "evidence", "D61", "r01", "protocol",
            "d61-rebuild-negotiation.json").normalize();

    private static final Object LOCK = new Object();

    private D61RebuildEvidence() {
    }

    /** 已登记的会话事件数（用于臂内前后差值判定）。 */
    static int sessionCount() throws IOException {
        synchronized (LOCK) {
            Map<String, Object> node = read();
            Object s = node.get("sessions");
            return s instanceof List<?> list ? list.size() : 0;
        }
    }

    /**
     * 追加一条会话事件。
     *
     * @param kind       rebuild 或 restart（§10.1 两类各一份）
     * @param arm        臂号（rb1…rs5），便于回溯
     * @param client     已完成握手的同步客户端
     * @param childPid   服务自报的子进程 pid
     * @param elapsedMs  initialize 往返耗时
     */
    static void record(String kind, String arm, io.modelcontextprotocol.client.McpSyncClient client,
            long childPid, long elapsedMs) throws IOException {
        synchronized (LOCK) {
            McpSchema.InitializeResult result = client.getCurrentInitializationResult();
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("kind", kind);
            event.put("arm", arm);
            event.put("capturedAt", Instant.now().toString());
            event.put("protocolVersion", result == null ? "NOT_INITIALIZED" : result.protocolVersion());
            event.put("serverInfo", result == null || result.serverInfo() == null
                    ? "null"
                    : Map.of("name", result.serverInfo().name(),
                            "version", String.valueOf(result.serverInfo().version())));
            event.put("childPid", childPid);
            event.put("initializeElapsedMs", elapsedMs);
            event.put("isInitialized", client.isInitialized());

            Map<String, Object> node = read();
            List<Object> sessions = sessions(node);
            sessions.add(event);
            node.put("sessionCount", sessions.size());
            node.put(kind + "After", event);
            // §10.4：自建 json 必须 UTF-8 无 BOM + LF。Jackson 的 pretty printer 在 Windows 落
            // CRLF（首跑实测 418 个 CR），故先序列化为串再统一换行后写盘（D284）。
            String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(node)
                    .replace("\r\n", "\n").replace("\r", "\n");
            Files.writeString(PATH, json.endsWith("\n") ? json : json + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> sessions(Map<String, Object> node) {
        Object s = node.get("sessions");
        if (s instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list);
            node.put("sessions", copy);
            return copy;
        }
        List<Object> fresh = new ArrayList<>();
        node.put("sessions", fresh);
        return fresh;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> read() throws IOException {
        Files.createDirectories(PATH.getParent());
        if (!Files.exists(PATH)) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("source", "com.zl.d61.mcp.D61RebuildEvidence — D61 FT-02/FT-03 运行期实测落盘"
                    + "（Jackson 序列化，非手编；raw wire-frame 不经 SDK 公开 API 暴露，"
                    + "故记 InitializeResult 实测字段）");
            node.put("capturedBy", "McpSyncClient#getCurrentInitializationResult()");
            node.put("transport", "stdio");
            node.put("jdk", System.getProperty("java.version"));
            node.put("cwd", System.getProperty("user.dir"));
            node.put("sessions", new ArrayList<>());
            node.put("sessionCount", 0);
            return node;
        }
        return new ObjectMapper().readValue(PATH.toFile(), LinkedHashMap.class);
    }
}
