package com.zl.d61.mcp;

import io.modelcontextprotocol.client.transport.ServerParameters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TD-01～TD-06：传输决策记录的可执行面——本代<b>只做 stdio，不做"多传输支持"</b>（A-98 前置裁定，
 * 任务书 §6.1／§6.4）。
 *
 * <p>D61 新增件（非迁入）。尺分三层：常量面（源码里只有一个传输常量）、装载面
 * （{@code validate()} 与 {@code McpClientSessionFactory} 构造期的拒非-stdio）、
 * spawn 面（子进程 argv 只有 stdio 键、绝无端口键）、证据面（r01 协商件把实际传输钉成 stdio）。</p>
 *
 * <p><b>设计册勘误（登记 D277）</b>：任务书 §8.1 记有"{@code McpLocalSpec.TRANSPORTS} 六值数组"
 * 与"{@code McpTransportKind} 枚举"，实测二者<b>在本仓不存在</b>；且非-stdio 抛的是
 * {@link IllegalStateException}（非 IllegalArgumentException），transport 检查的唯一落点是
 * {@code McpLocalProperties#validate()}（工厂构造期调用），工厂自身无独立 transport 分支。
 * 本类一律以实测落点为尺。</p>
 */
class McpTransportDecisionTest {

    @Test
    @DisplayName("td8 G-19 尺：主码 HTTP 系传输类零命中，且 McpServer.sync( 构造点唯一（剥注释口径）")
    void mainCodeHasNoHttpTransportAndSingleSyncSite() throws IOException {
        java.io.File mainRoot = new java.io.File(System.getProperty("user.dir"), "src/main/java");
        List<java.io.File> files = GuardSourceScanner.javaFilesUnder(mainRoot);
        Pattern forbidden = Pattern.compile(
                "McpStreamableServerTransportProvider|McpStatelessServerTransport"
                        + "|WebMvcStreamable\\w*|HttpServletStreamable\\w*|\\bsse\\b");
        List<String> forbiddenHits = new ArrayList<>();
        List<String> syncSites = new ArrayList<>();
        for (java.io.File f : files) {
            forbiddenHits.addAll(GuardSourceScanner.codeHits(f, forbidden));
            syncSites.addAll(GuardSourceScanner.codeHits(f, Pattern.compile("McpServer\\.sync\\(")));
        }
        System.err.println("TD8-DUMP mainFiles=" + files.size()
                + " forbiddenHits=" + forbiddenHits.size() + " syncSites=" + syncSites.size());
        assertTrue(forbiddenHits.isEmpty(), "G-19：HTTP 系传输类在代码区零命中（注释提及不计）: "
                + forbiddenHits);
        assertEquals(1, syncSites.size(), "G-19：装配点唯一（C17 单构造面）: " + syncSites);
        assertTrue(syncSites.get(0).startsWith("McpLocalServer.java"),
                "唯一构造点须在 McpLocalServer: " + syncSites);
    }

    /** §6.1 在册的"本代不做"传输取值（值集由任务书字面给出，非源码数组）。 */
    private static final List<String> NON_STDIO = List.of("sse", "streamable-http", "websocket", "http", "tcp");

    @Test
    @DisplayName("td1 常量面：McpLocalSpec 只有 TRANSPORT_STDIO 一个传输常量，且无传输枚举件")
    void transportConstantSurfaceIsStdioOnly() throws IOException {
        assertEquals("stdio", McpLocalSpec.TRANSPORT_STDIO);
        List<String> transportFields = new ArrayList<>();
        for (Field f : McpLocalSpec.class.getDeclaredFields()) {
            if (f.getType() == String.class && f.getName().startsWith("TRANSPORT")) {
                transportFields.add(f.getName());
            }
        }
        assertEquals(List.of("TRANSPORT_STDIO"), transportFields,
                "本代不得出现第二个传输常量（多传输支持属 §6.4 显式不做）");

        Path kindFile = Path.of(System.getProperty("user.dir"), "src", "main", "java",
                "com", "zl", "d61", "mcp", "McpTransportKind.java");
        assertFalse(Files.exists(kindFile.normalize()),
                "设计册 §8.1 记的 McpTransportKind 实测不存在（D277）: " + kindFile.normalize());
    }

    @Test
    @DisplayName("td2 装载面：stdio 的大小写与前后空白形态均放行（不因字面抖动拒启）")
    void validateAcceptsStdioInAnyCaseOrPadding() {
        for (String raw : List.of("stdio", "STDIO", " Stdio ", "stdio\t")) {
            McpLocalProperties p = new McpLocalProperties();
            p.setTransport(raw);
            assertDoesNotThrow(p::validate, "stdio 变体应放行: [" + raw + "]");
        }
    }

    @ParameterizedTest(name = "td3 非法传输值=[{0}] 必被 validate 拒绝")
    @ValueSource(strings = {"sse", "streamable-http", "websocket", "http", "tcp", ""})
    @DisplayName("td3 装载面：五值＋空值一律 IllegalStateException，消息含键名与 stdio 出路")
    void validateRejectsNonStdioWithActionableMessage(String value) {
        McpLocalProperties p = new McpLocalProperties();
        p.setTransport(value);
        IllegalStateException e = assertThrows(IllegalStateException.class, p::validate,
                "非-stdio 必须拒装载: [" + value + "]");
        System.err.println("TD3-DUMP value=[" + value + "] exception=" + e.getClass().getName()
                + " message=" + e.getMessage());
        assertTrue(e.getMessage().contains("app.mcp.transport"),
                "消息须点名 offending 键（可定位性，C21 同族要求）");
        assertTrue(e.getMessage().contains(McpLocalSpec.TRANSPORT_STDIO),
                "消息须给出唯一受传出路 stdio");
    }

    @Test
    @DisplayName("td4 工厂面：非-stdio 在 SessionFactory 构造期即拒，spawn 前不发生任何进程动作")
    void factoryRejectsNonStdioBeforeSpawningAnything() {
        McpLocalProperties p = new McpLocalProperties();
        p.setEnabled(true);
        p.setTransport("sse");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new McpClientSessionFactory(p),
                "工厂须在构造期就拒（否则已 spawn 才发现＝滞留子进程）");
        System.err.println("TD4-DUMP factory-reject=" + e.getMessage());
        assertTrue(e.getMessage().contains("app.mcp.transport"),
                "拒因必须是传输检查，而非 spawn/端口异常");
    }

    @Test
    @DisplayName("td5 spawn 面：argv 钉死 stdio 键、透传注入键、零端口类参数、主类居末")
    void spawnArgvCarriesStdioAndNoPortKeys() {
        ServerParameters params = McpLocalClient.serverParameters("fake-java.exe", "fake;cp",
                List.of("-Dd61.test.bind=user", "-Dd61.test.slowms=9000"),
                McpTestServerMain.class.getName());
        List<String> argv = params.getArgs();
        assertNotNull(argv);
        System.err.println("TD5-DUMP command=" + params.getCommand() + " argv=" + argv);
        assertEquals("fake-java.exe", params.getCommand(), "命令位取入参 javaExecutable");
        assertTrue(argv.contains("-Dd61.mcp.transport=" + McpLocalSpec.TRANSPORT_STDIO),
                "子进程传输位必须显式钉 stdio，不靠默认值: " + argv);
        assertTrue(argv.contains("-Dd61.mcp.enabled=true"), "开关位显式下发: " + argv);
        assertTrue(argv.contains("-Dd61.test.bind=user"), "注入键须透传给子进程: " + argv);
        assertEquals(McpTestServerMain.class.getName(), argv.get(argv.size() - 1),
                "主类名居末（ServerParameters 装配形态）");
        assertTrue(argv.stream().noneMatch(a -> a.startsWith("--")
                        || a.toLowerCase().contains("server.port")
                        || a.toLowerCase().contains("--port")),
                "本代 stdio 路线零端口，argv 不得出现端口/HTTP 类参数: " + argv);
    }

    @Test
    @DisplayName("td6 证据面：r01 协商件把实际传输与协议版本钉为 stdio/2024-11-05")
    void negotiationEvidencePinsStdioTransport() throws IOException {
        Path evidence = Path.of(System.getProperty("user.dir"), "..", "..",
                "docs", "evidence", "D61", "r01", "protocol", "client-negotiation.json")
                .normalize();
        assertTrue(Files.isRegularFile(evidence),
                "传输决策的实测锚未产出（应由 r3.11 协商臂落盘）: " + evidence);
        String json = Files.readString(evidence, StandardCharsets.UTF_8);
        System.err.println("TD6-DUMP evidence=" + evidence + " bytes="
                + Files.size(evidence));
        assertTrue(json.contains("\"transport\" : \"stdio\""),
                "证据件的实际传输位须为 stdio: " + json.substring(0, Math.min(400, json.length())));
        assertTrue(json.contains("\"protocolVersion\" : \"2024-11-05\""),
                "协商版本须与在册协议版本一致");
        assertTrue(json.contains("\"" + McpLocalSpec.SERVER_NAME + "\"")
                        || json.contains("d61-local-server"),
                "serverInfo 面须可追溯到本代服务名");
    }

    @Test
    @DisplayName("td7 决策一致性：§6.4 显式不做清单里的每个传输值都无对应实现类")
    void noTransportImplementationClassExistsForRejectedValues() throws IOException {
        Path pkg = Path.of(System.getProperty("user.dir"), "src", "main", "java",
                "com", "zl", "d61", "mcp").normalize();
        List<String> files = new ArrayList<>();
        try (var walk = Files.list(pkg)) {
            walk.filter(Files::isRegularFile).forEach(f -> files.add(f.getFileName().toString()));
        }
        for (String rejected : NON_STDIO) {
            String needle = rejected.replace("-", "");
            assertTrue(files.stream().noneMatch(n -> n.toLowerCase().contains(needle.toLowerCase())),
                    "被拒传输 [" + rejected + "] 不得有实现类残留: " + files);
        }
        System.err.println("TD7-DUMP pkgFiles=" + files.size() + " rejectedScanned=" + NON_STDIO.size());
    }
}
