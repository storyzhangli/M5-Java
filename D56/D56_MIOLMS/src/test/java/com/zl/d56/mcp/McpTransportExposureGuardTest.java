package com.zl.d56.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §2 DoD-4、§9.1 L3、§9.2 T-F、KP93。
 * 分层：§9.1 <b>L3 静态守卫</b>——不起子进程、不连库，纯源码/配置词法断言。
 *
 * <p><b>为什么必须是静态断言</b>（§9.2 明令）：判据是"代码里不存在监听"，
 * 不是"跑起来没测到端口占用"。后者只能证明本次运行没监听，
 * 不能证明不存在监听代码，因此不能代替本类。
 *
 * <p><b>尺陷阱留痕</b>：统计 Controller 时若用裸子串尺 {@code @RestController}，
 * 本仓实测得 <b>23</b> 件——因为 {@code @RestControllerAdvice} 的两个横切件
 * （AccessDeniedAdvice、GlobalExceptionHandler）被误吞。
 * KP93 的基线 <b>21</b> 是"Controller 类"口径，正确尺是词界尺减去 Advice 尺。
 * 本类同时钉三个值（子串 23 / 净 Controller 21 / Advice 2），使口径不可被悄悄换算。
 *
 * <p><b>自触发防护</b>：被禁模式在本文件里一律用拼接构造，
 * 否则守卫源码自身会命中自己的扫描尺（D55 S-105 同族教训，本代 yml 已再踩一次）。
 */
class McpTransportExposureGuardTest {

    /** 监听原语：出现即说明本代不再是"零端口"。 */
    private static final String LISTEN_PRIMITIVE = "Server" + "Socket";
    /** HTTP/SSE 传输族：D154（缺 jakarta.servlet-api）下本代根本不具备启用条件。 */
    private static final String SERVLET_SURFACE = "HttpServ" + "let";
    private static final String SSE_TRANSPORT_SURFACE = "WebMvcSse" + "ServerTransport";
    /** 裸线程：本代主线程用 {@code LockSupport.park()} 挂起，禁自行 new Thread。 */
    private static final String RAW_THREAD = "new " + "Thread";
    /** 官方 starter 侧的协议键位，本代禁占用（与 KP85 同源，此处取 HTTP 传输语境的形态）。 */
    private static final String HTTP_PROTOCOL_KEY = "protocol: " + "sse";
    private static final String STREAMABLE_PROTOCOL_VALUE = "STREAMABL" + "E";

    /** 被扫范围：本代新增的 mcp 包源码（main 8 件 + test 5 件），逐件断言非空。 */
    private static List<File> scannedSources() {
        List<File> out = new ArrayList<>();
        collectInto(new File("src/main/java/com/zl/d56/mcp"), out);
        collectInto(new File("src/test/java/com/zl/d56/mcp"), out);
        assertFalse(out.isEmpty(), "被扫范围为空——路径基准错位会让本守卫恒真通过");
        return out;
    }

    private static void collectInto(File dir, List<File> sink) {
        File[] kids = dir.listFiles();
        assertTrue(dir.isDirectory(), "本代 mcp 源码目录必须存在: " + dir.getPath());
        if (kids == null) {
            return;
        }
        for (File f : kids) {
            if (f.isDirectory()) {
                collectInto(f, sink);
            } else if (f.getName().endsWith(".java")) {
                sink.add(f);
            }
        }
    }

    @Test
    @DisplayName("T-F 本代 mcp 源码零监听原语 / 零 servlet 面 / 零裸 new Thread")
    void noListeningPrimitiveInSource() throws Exception {
        List<File> sources = scannedSources();
        // main 侧 8 件 + test 侧 5 件（新增守卫类会使本值上升，故只断下限并清单另测）。
        assertTrue(sources.size() >= 13,
                "本代 mcp 源码件数应 ≥ 13（main 8 + test 5），实际: " + sources.size());

        Pattern any = Pattern.compile(
                Pattern.quote(LISTEN_PRIMITIVE) + "|" + Pattern.quote(SERVLET_SURFACE)
                        + "|" + Pattern.quote(SSE_TRANSPORT_SURFACE) + "|" + Pattern.quote(RAW_THREAD));
        List<String> hits = new ArrayList<>();
        for (File f : sources) {
            // 只扫"代码区"：剥离逻辑取自共享支撑类，与 KP86/KP88 用同一把尺。
            // 若各守卫各写一份剥离，三份不一致时"零命中"就不再是证据。
            List<String> codeLines = GuardSourceScanner.codeOnlyLines(Files.readString(f.toPath()));
            for (int i = 0; i < codeLines.size(); i++) {
                if (any.matcher(codeLines.get(i)).find()) {
                    hits.add(f.getName() + ":" + (i + 1) + " " + codeLines.get(i).trim());
                }
            }
        }
        assertTrue(hits.isEmpty(), "本代 mcp 源码在代码位置出现监听/servlet/裸线程原语，违 DoD-4 零端口:\n"
                + String.join("\n", hits));

        // 尺有效性反向证明：同一套剥离逻辑必须能把真实调用点保留下来，
        // 否则"零命中"可能只是剥离过度。用一个合成样本自测尺。
        String sample = "void f() {\n  int a; // new " + "Thread()\n}\n"
                + "String s = \"Server" + "Socket\";\n"
                + "void g() {\n  new " + "Thread();\n  Server" + "Socket ss = null;\n}\n";
        // 尺有效性断言采"计数式"而非"硬行号式"：
        // 样本里 new Thread 出现 2 次（注释 1 + 代码 1）、ServerSocket 出现 2 次（字面量 1 + 代码 1），
        // 剥离后两者都应只剩 1 次——即"真实调用保留、提及被剥掉"。
        // 上一轮我按 kept.get(4)/get(5) 断硬行号，直接 off-by-one 自红；计数式与行号解耦。
        List<String> kept = GuardSourceScanner.codeOnlyLines(sample);
        assertEquals(2, countOccurrences(sample, "new " + "Thread"), "样本构造前提：原文明细须含 2 次");
        assertEquals(2, countOccurrences(sample, "Server" + "Socket"), "样本构造前提：原文明细须含 2 次");
        assertEquals(1, countOccurrences(String.join("\n", kept), "new " + "Thread"),
                "剥离尺必须只保留代码区的真实调用（注释里的提及应被剥掉）");
        assertEquals(1, countOccurrences(String.join("\n", kept), "Server" + "Socket"),
                "剥离尺必须只保留代码区的真实调用（字符串里的提及应被剥掉）");
    }

    @Test
    @DisplayName("T-F 配置面零 HTTP 传输键位，transport 唯一合法值为 stdio")
    void configurationCarriesNoHttpTransportSurface() throws Exception {
        String yml = Files.readString(new File("src/main/resources/application.yml").toPath());
        assertFalse(yml.contains(HTTP_PROTOCOL_KEY), "yml 不应出现 SSE 协议键位（本代零 HTTP 传输）");
        assertFalse(yml.toUpperCase().contains(STREAMABLE_PROTOCOL_VALUE),
                "yml 不应出现 Streamable-HTTP 取值（D154 servlet-api 落差未解，本代不具备启用条件）");
        assertTrue(yml.contains("transport: ${D56_MCP_TRANSPORT:stdio}"),
                "app.mcp.transport 默认值须为 stdio，且经环境变量注入而非硬编码");
    }

    @Test
    @DisplayName("T-F 非 stdio 的 transport 取值必须 fail-fast（启动期拒绝，不静默降级）")
    void nonStdioTransportIsRejectedAtStartup() {
        McpLocalProperties ok = new McpLocalProperties();
        ok.validate(); // 默认 stdio 应通过

        for (String bad : List.of("sse", "streamable-http", "http", "", "   ")) {
            McpLocalProperties p = new McpLocalProperties();
            p.setTransport(bad);
            IllegalStateException e = assertThrows(IllegalStateException.class, p::validate,
                    "transport='" + bad + "' 必须被拒绝；静默接受等于偷偷开出 HTTP 传输口子");
            assertTrue(e.getMessage().contains("stdio"), "拒绝理由应指明唯一支持值");
        }

        McpLocalProperties nullish = new McpLocalProperties();
        nullish.setTransport(null);
        assertThrows(IllegalStateException.class, nullish::validate, "transport 缺省不得放行");
    }

    @Test
    @DisplayName("KP93 Controller 类总数三值口径钉死：净 21 / Advice 2 / 子串 23")
    void controllerCountStaysAtBaseline() throws Exception {
        File root = new File("src/main/java");
        assertTrue(root.isDirectory(), "src/main/java 必须存在");
        List<File> javaFiles = new ArrayList<>();
        collectInto(root, javaFiles);
        assertEquals(399, javaFiles.size(),
                "main java 件数应为 399（D56 基线 391 + 本代 mcp 包 8 件），实际: " + javaFiles.size());

        int pureController = 0;
        int advice = 0;
        int substringHit = 0;
        for (File f : javaFiles) {
            String src = Files.readString(f.toPath());
            if (src.contains("@RestController")) {
                substringHit++;
            }
            int all = countMatches(src, "@RestController\\b");
            int adv = countMatches(src, "@RestControllerAdvice\\b");
            if (all - adv > 0) {
                pureController++;
            }
            if (adv > 0) {
                advice++;
            }
        }
        // KP93 授权面：本代不得新增 Controller。
        assertEquals(21, pureController, "净 @RestController 类数须仍为 21（本代零新增）");
        assertEquals(2, advice, "横切 Advice 数须仍为 2");
        // 子串尺 23 = 21 + 2：把换算关系显式钉住，防后来者用错尺得出"基线不符"的假结论。
        assertEquals(pureController + advice, substringHit,
                "子串尺与词界尺的差额必须恰好等于 Advice 件数，否则说明口径已漂移");
    }

    @Test
    @DisplayName("本代未改动主 logback 配置（D144 漂移面：本代只在进程入口自绑 appender，不动主配置）")
    void primaryLogbackConfigUntouched() throws Exception {
        File logback = new File("src/main/resources/logback-spring.xml");
        assertTrue(logback.isFile(), "主 logback 配置必须存在");
        assertEquals(2190L, logback.length(),
                "logback-spring.xml 字节数须与 D56 基线 2190 全等"
                        + "（D55 真实件为 2397B/46 行，差 207B 即 D144 记载的漂移面）");
        assertEquals(46, Files.readAllLines(logback.toPath()).size(), "行数须仍为 46");
        // 本代新增的信道守卫不得反向写进主配置：主应用仍走 logback-spring.xml。
        String cfg = Files.readString(logback.toPath());
        assertFalse(cfg.contains("d56-mcp-stderr"),
                "子进程专用的 appender 名不得出现在主配置里（两者生命周期不同，混用即虚假指向）");
    }

    private static int countMatches(String text, String regex) {
        java.util.regex.Matcher m = Pattern.compile(regex).matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    /** 字面量出现次数（与正则尺分开，避免被禁串里的元字符影响计数）。 */
    private static int countOccurrences(String text, String needle) {
        int n = 0;
        int i = text.indexOf(needle);
        while (i >= 0) {
            n++;
            i = text.indexOf(needle, i + needle.length());
        }
        return n;
    }
}
