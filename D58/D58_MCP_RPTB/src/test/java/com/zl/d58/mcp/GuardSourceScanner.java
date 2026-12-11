// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import java.io.File;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L3 守卫的<b>共享支撑类</b>（非测试类，不带 Test 后缀，surefire 不当用例）。
 * 判据来源：任务书 §9.4 扫描两条既有教训 + D56 同名件重建（D173，形似而尺新）。
 *
 * <p><b>为什么必须共享</b>：委派纯度守卫（G-2/G-3/G-4）、内联契约钉（类 2）、
 * 命名尺守卫都要回答同一个问题——"这个原语是<b>被调用</b>了，还是只是<b>被提到</b>了"。
 * 各写一份剥离逻辑必然出现多份不一致的尺，而尺不一致时"零命中"不再是证据
 * （F-36 假阳现场：裸子串尺 System.out 命中 9，剥注释后 0）。</p>
 *
 * <p><b>剥离口径（与 D56 同名件一致）</b>：行注释（{@code //} 之后整段丢弃）、块注释
 * （跨行，含 javadoc）、字符串/字符字面量内容（保留定界符，内容丢弃）、text block（整体吞掉）。
 * 保留行号一一对应，使失败信息能直接定位原文件行。</p>
 *
 * <p><b>D57 新增口径（§9.4 教训①）</b>：按后缀捞文件时，UTF-8 不可解码件<b>不静默跳过</b>——
 * {@link #javaFilesUnder(File, List)} 把被跳件收集进 outSkipped 参数，由守卫断言其
 * 类型与数量（防 GBK/二进制静默漏扫造成的假阴）。text block 仍按简化跨行吞并处理：
 * 本代 mcp 源码中唯一 text block 是 D56 工具入参 schema，不含任何被禁原语，
 * 为一条用例引入完整词法器属过度设计，边界显式登记。</p>
 */
final class GuardSourceScanner {

    private GuardSourceScanner() {
    }

    /**
     * 目录下全部 .java 件（递归）。目录不存在即抛，防"扫了个空目录"伪装成零命中。
     *
     * @param outSkipped UTF-8 不可解码而被跳过的文件（调用方必须断言其数量，教训①）
     */
    static List<File> javaFilesUnder(File dir, List<File> outSkipped) {
        if (!dir.isDirectory()) {
            throw new IllegalStateException("扫描目录不存在，尺无效: " + dir.getPath());
        }
        List<File> out = new ArrayList<>();
        collect(dir, out, outSkipped);
        if (out.isEmpty()) {
            throw new IllegalStateException("扫描结果为空，尺无效: " + dir.getPath());
        }
        return out;
    }

    /** 无跳过收集需求的便捷形态（调用方确认目录内全件可解码时使用）。 */
    static List<File> javaFilesUnder(File dir) {
        return javaFilesUnder(dir, new ArrayList<>());
    }

    private static void collect(File dir, List<File> sink, List<File> skipped) {
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File f : kids) {
            if (f.isDirectory()) {
                collect(f, sink, skipped);
            } else if (f.getName().endsWith(".java")) {
                try {
                    java.nio.file.Files.readString(f.toPath(), StandardCharsets.UTF_8);
                    sink.add(f);
                } catch (IOException e) {
                    // CharacterCodingException（不可解码）与 IO 失败同列：均须上报而非静默跳过（教训①）
                    skipped.add(f);
                }
            }
        }
    }

    /**
     * 逐行剥注释与字面量，返回与原文行号一一对应的纯代码行。
     *
     * @param src 源文件全文
     * @return 下标 i 对应原文第 i+1 行的代码区（无可见代码时为空串）
     */
    static List<String> codeOnlyLines(String src) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inBlock = false;
        boolean inStr = false;
        boolean inChar = false;
        boolean inTextBlock = false;
        boolean esc = false;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            char n = (i + 1 < src.length()) ? src.charAt(i + 1) : '\0';
            if (c == '\n') {
                out.add(cur.toString());
                cur.setLength(0);
                inStr = false; // 普通字符串不跨行；块注释与 text block 可跨行
                esc = false;
                continue;
            }
            if (inTextBlock) {
                if (c == '"' && n == '"' && i + 2 < src.length() && src.charAt(i + 2) == '"') {
                    inTextBlock = false;
                    i += 2;
                }
                continue;
            }
            if (inBlock) {
                if (c == '*' && n == '/') {
                    inBlock = false;
                    i++;
                }
                continue;
            }
            if (inStr || inChar) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (inStr && c == '"') {
                    inStr = false;
                    cur.append(c);
                } else if (inChar && c == '\'') {
                    inChar = false;
                    cur.append(c);
                }
                continue; // 字面量内容一律丢弃
            }
            if (c == '/' && n == '/') {
                while (i < src.length() && src.charAt(i) != '\n') {
                    i++;
                }
                i--; // 交给换行分支统一收尾
                continue;
            }
            if (c == '/' && n == '*') {
                inBlock = true;
                i++;
                continue;
            }
            if (c == '"' && n == '"' && i + 2 < src.length() && src.charAt(i + 2) == '"') {
                inTextBlock = true;
                i += 2;
                continue;
            }
            if (c == '"') {
                inStr = true;
                cur.append(c);
                continue;
            }
            if (c == '\'') {
                inChar = true;
                cur.append(c);
                continue;
            }
            cur.append(c);
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    /** 文件代码区全文（行以 \n 连接），供多原语计数使用。 */
    static String codeArea(File file) throws IOException {
        List<String> lines = codeOnlyLines(java.nio.file.Files.readString(file.toPath()));
        return String.join("\n", lines);
    }

    /** 在源码"代码区"里找某个原语的首个命中位置，形如 {@code File.java:12}；无命中返回 null。 */
    static String firstCodeHit(File file, String needle) throws IOException {
        List<String> lines = codeOnlyLines(java.nio.file.Files.readString(file.toPath()));
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(needle)) {
                return file.getName() + ":" + (i + 1);
            }
        }
        return null;
    }

    /** 本模块源码目录解析（surefire basedir=模块根；向上找 src 防工作目录漂移）。 */
    static File moduleSrcDir(String relative) {
        File direct = new File(relative);
        if (direct.isDirectory()) {
            return direct;
        }
        File viaParent = new File(new File(".."), relative);
        if (viaParent.isDirectory()) {
            return viaParent;
        }
        throw new IllegalStateException("源码目录定位失败（尺无效）: " + relative);
    }
}
