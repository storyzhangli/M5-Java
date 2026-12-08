package com.zl.d55.tool;

import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * X1–X5 测试共用支撑（非断言逻辑；证据根定位=从 user.dir 向上找 docs\evidence，
 * 兼容 surefire 工作目录=模块 basedir 与 IDE 两种运行方式）。
 *
 * <p>写证据是<b>运行产物落盘</b>（审计三态样例、矩阵重放结果），与主代码日志同理，
 * 禁手编；定位失败即断言失败（fail-loud，禁静默跳过 C09/C16 留证）。</p>
 */
final class ToolTestSupport {

    private ToolTestSupport() {
    }

    /** 仓库 docs 目录（E:\...\M4-Java\docs）。找不到=直接抛断言。 */
    static Path repoDocs() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("docs").resolve("evidence");
            if (Files.isDirectory(candidate)) {
                return p.resolve("docs");
            }
        }
        throw new IllegalStateException("证据根 docs\\evidence 未从 user.dir 向上定位到，拒绝静默跳过留证");
    }

    static Path d45Asset(String relative) {
        return repoDocs().resolve("evidence").resolve("D45").resolve("r01").resolve(relative);
    }

    static Path d55Evidence(String relative) {
        Path target = repoDocs().resolve("evidence").resolve("D55").resolve("r01").resolve(relative);
        try {
            Path parent = target.getParent() == null ? target : target.getParent();
            Files.createDirectories(parent);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return target;
    }

    static void writeUtf8(Path file, String content) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("证据落盘失败（不静默）: " + file, e);
        }
    }

    static List<String> readUtf8Lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("D45 只读证据消费失败: " + file, e);
        }
    }

    static AuthContext auth(String userId, String tenantId, String deptId, Set<String> devices, AuthRole role) {
        return new AuthContext(userId, tenantId, deptId, devices, role);
    }

    /** 打开态 AccessProperties（denyCode=4030 与生产默认一致；enabled=true 使权限代数真实生效）。 */
    static AccessProperties enabledProps() {
        AccessProperties props = new AccessProperties();
        props.setEnabled(true);
        props.setDenyCode(4030);
        props.setWildcardSentinel("*");
        return props;
    }
}

