package com.zl.d56.mcp;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 角色：L3 守卫的<b>共享支撑类</b>（非测试类，故不带 {@code Test} 后缀，
 * surefire 与 JUnit 均不会把它当用例）。
 *
 * <p><b>为什么必须共享</b>：暴露面守卫（T-F）、JSON 入口守卫（KP86）、
 * 信道纯净守卫（KP88）都要回答同一个问题——"这个原语是<b>被调用</b>了，
 * 还是只是<b>被提到</b>了"。各写一份剥离逻辑必然出现三份不一致的尺，
 * 而尺不一致时"零命中"就不再是证据。</p>
 *
 * <p><b>剥离口径</b>：行注释（{@code //} 之后整段丢弃）、块注释（跨行，含 javadoc）、
 * 字符串/字符字面量内容（保留定界符，内容丢弃）、text block（整体吞掉）。
 * 保留行号一一对应，使失败信息能直接定位到原文件行。</p>
 *
 * <p>text block 采用简化处理：本代 mcp 源码中唯一的 text block 是工具入参 schema，
 * 不含任何被禁原语，故按普通字符串跨行吞并即可。为一条用例引入完整 Java 词法器
 * 属于过度设计，此处显式记录边界而不是假装它不存在。</p>
 */
final class GuardSourceScanner {

    private GuardSourceScanner() {
    }

    /** 目录下全部 .java 件（递归）。目录不存在即抛，防"扫了个空目录"伪装成零命中。 */
    static List<File> javaFilesUnder(File dir) {
        if (!dir.isDirectory()) {
            throw new IllegalStateException("扫描目录不存在，尺无效: " + dir.getPath());
        }
        List<File> out = new ArrayList<>();
        collect(dir, out);
        if (out.isEmpty()) {
            throw new IllegalStateException("扫描结果为空，尺无效: " + dir.getPath());
        }
        return out;
    }

    private static void collect(File dir, List<File> sink) {
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File f : kids) {
            if (f.isDirectory()) {
                collect(f, sink);
            } else if (f.getName().endsWith(".java")) {
                sink.add(f);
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

    /** 在源码"代码区"里找某个原语的首个命中位置，形如 {@code File.java:12}；无命中返回 null。 */
    static String firstCodeHit(File file, String needle) throws Exception {
        List<String> lines = codeOnlyLines(java.nio.file.Files.readString(file.toPath()));
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(needle)) {
                return file.getName() + ":" + (i + 1);
            }
        }
        return null;
    }
}
