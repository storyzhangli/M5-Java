package com.zl.d55.tool.draft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U1 幂等键纯函数面（任务书 §5.1 U1，要求 ≥12，本类 17）。
 *
 * <p><b>期望值来源</b>：H24 只给公式不给向量，故 6 个键向量由本代自设，
 * 并在 shell 侧用独立实现（.NET SHA-256）实算后写死为本类常量——
 * 若 Java 侧实现有偏差，这些值是<b>外部</b>锚，不会被一起改错。</p>
 */
class D55IdempotencyKeyFactoryTest {

    /** 窗口秒数（与 application.yml 缺省同值；本类是纯函数，不依赖注入）。 */
    private static final long W = 3600L;

    // ---- 外部实算锚（docs/evidence/D51/r01/key-vectors.json 同源） ----
    private static final String SHA_V1 = "c9f192233f615643cca8f7e4eb6efbc7a1ac53ae0b1d4e5a954601b0fe3192b1";
    private static final String SHA_NA = "388f58ff97ea10bbce4f6e89b587cd893cf65738e1842f84d55cb2a5baf4f345";
    private static final String SHA_NEXT_WINDOW = "414e2bcc09fc173fcc4ec2da3ac46cccfb7f738816a5c6f9897802695cf88c72";
    private static final String SHA_OTHER_USER = "f9ec57638bab2daee8f91a6cf9dd26fc7235432684b90d86921b1e6e480d94a9";

    @Test
    @DisplayName("K-01 三段拼接形态：userId|故障码归一|窗口起点，段间恰一个竖线")
    void canonicalShape() {
        assertEquals("u-1|E-42|1701338400",
                IdempotencyKeyFactory.canonicalSegmentString("u-1", "E-42", 1701340000L, W));
    }

    @Test
    @DisplayName("K-02 基准向量摘要钉死（外部实算值，改算法即红）")
    void v1HashPinned() {
        assertEquals(SHA_V1, IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", 1701340000L, W));
    }

    @Test
    @DisplayName("K-03 故障码小写归一后同键（大小写不得分裂出两条草稿）")
    void lowercaseFaultCodeSameKey() {
        assertEquals(SHA_V1, IdempotencyKeyFactory.deriveDraftKey("u-1", "e-42", 1701340000L, W));
    }

    @Test
    @DisplayName("K-04 故障码首尾空格裁剪后同键")
    void surroundSpaceSameKey() {
        assertEquals(SHA_V1, IdempotencyKeyFactory.deriveDraftKey("u-1", " e-42 ", 1701340000L, W));
    }

    @Test
    @DisplayName("K-05 null 故障码折叠 NA 且摘要钉死")
    void nullFaultCodeFoldsToNa() {
        assertEquals("u-1|NA|1701338400",
                IdempotencyKeyFactory.canonicalSegmentString("u-1", null, 1701340000L, W));
        assertEquals(SHA_NA, IdempotencyKeyFactory.deriveDraftKey("u-1", null, 1701340000L, W));
    }

    @Test
    @DisplayName("K-06 空白故障码与 null 同折叠，二者必须同键")
    void blankFaultCodeSameAsNull() {
        assertEquals(SHA_NA, IdempotencyKeyFactory.deriveDraftKey("u-1", "   ", 1701340000L, W));
        assertEquals(IdempotencyKeyFactory.deriveDraftKey("u-1", null, 1701340000L, W),
                IdempotencyKeyFactory.deriveDraftKey("u-1", "   ", 1701340000L, W));
    }

    @Test
    @DisplayName("K-07 同窗末端秒（桶内 +1999s）与桶起点同键")
    void sameWindowBoundarySameKey() {
        assertEquals(SHA_V1, IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", 1701341999L, W));
    }

    @Test
    @DisplayName("K-08 跨窗首秒必须换键（去重窗口的边界语义，锚实算值）")
    void nextWindowDifferentKey() {
        assertEquals(1701342000L, IdempotencyKeyFactory.windowBucket(1701342000L, W));
        assertEquals(SHA_NEXT_WINDOW, IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", 1701342000L, W));
        assertNotEquals(SHA_V1, IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", 1701342000L, W));
    }

    @Test
    @DisplayName("K-09 换去重主体必换键（同故障码不同用户不得互相吞单）")
    void differentUserDifferentKey() {
        assertEquals(SHA_OTHER_USER, IdempotencyKeyFactory.deriveDraftKey("u-2", "E-42", 1701340000L, W));
        assertNotEquals(SHA_V1, SHA_OTHER_USER);
    }

    @Test
    @DisplayName("K-10 桶值语义=窗口起点而非商：同窗内任意秒映射到同一起点")
    void bucketAlignsToWindowStart() {
        assertEquals(1701338400L, IdempotencyKeyFactory.windowBucket(1701338400L, W));
        assertEquals(1701338400L, IdempotencyKeyFactory.windowBucket(1701340000L, W));
        assertEquals(1701338400L, IdempotencyKeyFactory.windowBucket(1701341999L, W));
        assertEquals(1701342000L, IdempotencyKeyFactory.windowBucket(1701342000L, W));
    }

    @Test
    @DisplayName("K-11 非正窗口一律拒绝（0 或负数会让 floorDiv 产同桶或异常分布）")
    void nonPositiveWindowRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> IdempotencyKeyFactory.windowBucket(1701340000L, 0L));
        assertThrows(IllegalArgumentException.class,
                () -> IdempotencyKeyFactory.windowBucket(1701340000L, -1L));
    }

    @Test
    @DisplayName("K-12 负 epoch 取整方向须为 floor（禁向零截断致跨窗错位）")
    void negativeEpochUsesFloorDiv() {
        assertEquals(-3600L, IdempotencyKeyFactory.windowBucket(-1L, W));
    }

    @Test
    @DisplayName("K-13 userId 空/空白/纯空格三类均拒绝（幂等主体缺失禁派生键）")
    void requireUserIdRejectsBlank() {
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireUserId(null));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireUserId(""));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireUserId("   "));
    }

    @Test
    @DisplayName("K-14 userId 含段分隔符必拒（真实碰撞面：三段拼接可被拼出同一串）")
    void requireUserIdRejectsSeparatorCollision() {
        // ("A|B","",100) 与 ("A","B|",100) 在未封口时会拼出同一串 "A|B||100"
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireUserId("A|B"));
        assertThrows(IllegalArgumentException.class,
                () -> IdempotencyKeyFactory.deriveDraftKey("A|B", "E-1", 1701340000L, W));
    }

    @Test
    @DisplayName("K-15 显式键字符集与长度上限（128 通过，129 拒；非法字符拒）")
    void explicitKeyConstraints() {
        String ok = "k-1_2.3:" + "x".repeat(120);   // 前缀 8 字符 + 120 = 128（上限整点）
        assertEquals(128, ok.length());
        assertEquals(ok, IdempotencyKeyFactory.requireExplicitKey(ok));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireExplicitKey("x".repeat(129)));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireExplicitKey("k y"));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireExplicitKey("k|y"));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireExplicitKey(null));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKeyFactory.requireExplicitKey("  "));
    }

    @Test
    @DisplayName("K-16 摘要形态恒为 64 位小写十六进制（列宽 CHAR(64) 前提）")
    void digestShape() {
        String key = IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", 1701340000L, W);
        assertEquals(64, key.length());
        assertTrue(key.matches("^[0-9a-f]{64}$"), "键必须为小写十六进制：=" + key);
    }

    @Test
    @DisplayName("K-17 同入参重复调用键值稳定（无时间/随机因子混入）")
    void deterministicAcrossCalls() throws Exception {
        String a = IdempotencyKeyFactory.deriveDraftKey("u-9", "e1", 1700000000L, 900L);
        String b = IdempotencyKeyFactory.deriveDraftKey("u-9", "e1", 1700000000L, 900L);
        assertEquals(a, b);
        // 交叉实现核验：与 JDK 原生 MessageDigest 直算同串一致（防十六进制编码表写错）
        byte[] d = MessageDigest.getInstance("SHA-256")
                .digest(("u-9|E1|" + IdempotencyKeyFactory.windowBucket(1700000000L, 900L))
                        .getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte x : d) {
            sb.append(String.format("%02x", x));
        }
        assertEquals(sb.toString(), a);
        assertFalse(a.equals(IdempotencyKeyFactory.sha256HexLower("u-9|E1|other")));
    }
}
