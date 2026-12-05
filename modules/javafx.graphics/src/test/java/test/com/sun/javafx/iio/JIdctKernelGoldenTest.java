/*
 * Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package test.com.sun.javafx.iio;

import com.sun.javafx.iio.jpeg.ijg.IjgShim;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The 32 inverse DCTs of the Java port of {@code jidctint.c}, each pinned by one SHA-256 per arithmetic width of
 * C's {@code INT32} over what it writes for a fixed set of seeded coefficient blocks.
 * <p>
 * The decoder runs the kernels that compute {@code INT32} in {@code long} where C's {@code long} has 64 bits, and
 * their twins that compute it in {@code int} where it has 32 (Windows). The corpus goldens of a platform therefore
 * check one set of bodies only, and a slip in one kernel can pass every one of them. Here every kernel runs through
 * both dispatchers on every platform: the {@code int} twins always give the 32-bit values, so Linux and macOS check
 * them too; the {@code long} kernels narrow through {@code JInt32}, so they give the 64-bit values where C's
 * {@code long} has 64 bits and the 32-bit values on Windows, which checks their bodies there in that mode.
 * <p>
 * The blocks come from {@link SplitMix64}, written out here and seeded with {@link #SEED}, a third of them each:
 * <ul>
 * <li><b>realistic</b>: the quantization tables of the JPEG standard scaled to a random quality, and coefficients
 *     that thin out and shrink with frequency, as an encoder leaves them;</li>
 * <li><b>sparse</b>: a single non-zero coefficient at each of the 64 positions with magnitudes up to the
 *     {@code short} range, then DC only, the first row or column only, whole AC columns or rows of zeros and a
 *     single AC term, which take the kernels' all-zero shortcuts;</li>
 * <li><b>adversarial</b>: 16-bit quantizers and coefficients over the whole {@code short} range, whose products
 *     and sums pass 31 bits, where the two widths of {@code INT32} part.</li>
 * </ul>
 * Each block is run on a sample buffer of {@link #ROWS} rows of {@link #COLS} samples, filled first with the
 * block's sentinel byte, with the output placed at the block's row and column offset; the hash covers the whole
 * buffer, so a write outside the kernel's output shows too.
 * <p>
 * The golden file was tied to the C once: the same blocks through the kernels of {@code jidctint.c}, built as the
 * golden file's header says, gave every {@code long} hash with a 64-bit {@code INT32} and every {@code int} hash
 * with a 32-bit one. With {@code -Djfx.iio.jpeg.capture=true -Djfx.iio.jpeg.regenerate=true} this test rewrites the
 * golden file instead of comparing with it, and only extends it, as {@code JpegCorpusGenerator} extends its goldens:
 * every value this platform computes has to be the file's, and none changes. Moving a value is a behaviour change
 * of the decoder, never a fix to this test.
 */
public class JIdctKernelGoldenTest {

    /** Next to {@code jpeg-goldens.txt}. */
    static final String GOLDEN_FILE = "jpeg-kernel-goldens.txt";

    static final long SEED = 0x4A49444354474F4CL;

    /** Blocks per category; every kernel runs every block, in both widths. */
    static final int BLOCKS_PER_CATEGORY = 7000;

    static final int ROWS = 20;
    static final int COLS = 32;

    /** The kernels whose arithmetic is {@code DCTELEM} ({@code int}) alone, the same code in both widths. */
    static final List<String> DCTELEM_KERNELS = List.of("2x2", "1x1", "2x1", "1x2");

    /** The {@code INT32} widths: 64 bits, as LP64 C computes, and 32 bits, as LLP64 C and the {@code int} twins do. */
    static final String LONG = "long";
    static final String INT = "int";

    private static final String CAPTURE_PROPERTY = "jfx.iio.jpeg.capture";
    private static final String REGENERATE_PROPERTY = "jfx.iio.jpeg.regenerate";
    private static final String SOURCE_DIR = "src/test/resources/test/com/sun/javafx/iio/jpeg";
    private static final String CLASSES_DIR = "target/test-classes/test/com/sun/javafx/iio/jpeg";

    /** The run that tied the golden file to the C, written into its header by a capture. */
    static final List<String> C_CONFIRMATION = List.of(
            "Tied to the C on 2026-12-04: these blocks (blocks.digest) through jidctint.c of commit 696152852542,",
            "built with GCC 15.2.0 for Linux amd64 with INT32 = long (64 bits), gave every kernel.*.long hash, and",
            "built with GCC 15.2.0 with INT32 = int (-DXMD_H, -fwrapv) and with MSVC 19.44 (Visual Studio 2022,",
            "14.44.35207) for Windows x64 (32 bits), gave every kernel.*.int hash; all 64 values matched.");

    /** The standard luminance and chrominance quantization tables (ITU-T T.81 Annex K), in natural order. */
    private static final int[] LUMINANCE = {
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55,
        14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
        18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92,
        49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99};
    private static final int[] CHROMINANCE = {
        17, 18, 24, 47, 99, 99, 99, 99, 18, 21, 26, 66, 99, 99, 99, 99,
        24, 26, 56, 99, 99, 99, 99, 99, 47, 66, 99, 99, 99, 99, 99, 99,
        99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99,
        99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99};

    /** Sixteenths of a chance that a realistic AC term at diagonal {@code row + column} is non-zero. */
    private static final int[] DENSITY = {16, 10, 8, 6, 4, 3, 2, 2, 1, 1, 1, 1, 1, 1, 1};
    private static final int[] MAGNITUDES = {1, 2, 5, 31, 255, 1023, 32767, 32768};
    private static final int[] SPECIAL_QUANTIZERS = {0, 1, 255, 256, 32767, 32768, 65534, 65535};
    private static final short[] SPECIAL_COEFFICIENTS = {32767, -32768, 0, -32767, 32766};

    private static Map<String, String> computed;

    /** One input of the kernels: coefficients and multipliers in natural order, output offset and fill byte. */
    record Block(short[] coef, int[] quant, int outRow, int outCol, int sentinel) {
    }

    /**
     * Every kernel writes for the seeded blocks exactly what the golden file pins: through the {@code int}
     * dispatcher the 32-bit value, through the {@code long} one the value of this platform's {@code INT32} width.
     */
    @Test
    void everyKernelWritesWhatItsGoldenPins() throws IOException {
        Map<String, String> now = hashes();
        if (Boolean.getBoolean(CAPTURE_PROPERTY)) {
            capture(now);
            return;
        }
        JpegGoldens golden = JpegGoldens.load(GOLDEN_FILE);
        String platformWidth = IjgShim.int32Is32Bits() ? INT : LONG;
        List<String> wrong = new ArrayList<>();
        int compared = 0;
        for (String key : List.of("blocks", "blocks.digest")) {
            compared++;
            if (!golden.require(key).equals(now.get(key))) {
                wrong.add(key + ": golden " + golden.require(key) + ", now " + now.get(key));
            }
        }
        for (String kernel : kernelNames()) {
            for (String dispatcher : List.of(LONG, INT)) {
                String width = dispatcher.equals(LONG) ? platformWidth : INT;
                String expected = golden.require(key(kernel, width));
                String actual = now.get(key(kernel, dispatcher));
                compared++;
                if (!expected.equals(actual)) {
                    wrong.add(key(kernel, width) + " through the " + dispatcher + " dispatcher: golden " + expected
                            + ", now " + actual);
                }
            }
        }
        System.out.println("compared " + compared + " values with " + GOLDEN_FILE + ": " + kernelNames().size()
                + " kernels through both dispatchers, " + now.get("blocks") + " blocks each, the long dispatcher"
                + " against the " + platformWidth + " values; " + wrong.size() + " differ");
        assertEquals(32, kernelNames().size(), "the port has not 32 IDCT kernels");
        assertEquals(List.of(), wrong, "kernel outputs that differ from " + GOLDEN_FILE);
    }

    /**
     * The adversarial blocks part the widths: the golden file holds different 64-bit and 32-bit values for at
     * least one kernel, and where C's {@code long} has 64 bits the two dispatchers differ for exactly those.
     */
    @Test
    void theWidthsGiveDifferentSamplesForSomeKernel() {
        JpegGoldens golden = JpegGoldens.load(GOLDEN_FILE);
        Map<String, String> now = hashes();
        List<String> inGolden = new ArrayList<>();
        List<String> computedNow = new ArrayList<>();
        for (String kernel : kernelNames()) {
            if (!golden.require(key(kernel, LONG)).equals(golden.require(key(kernel, INT)))) {
                inGolden.add(kernel);
            }
            if (!now.get(key(kernel, LONG)).equals(now.get(key(kernel, INT)))) {
                computedNow.add(kernel);
            }
        }
        System.out.println("kernels whose two widths differ on these blocks: " + inGolden.size() + " " + inGolden);
        assertFalse(inGolden.isEmpty(), "no kernel differs between the widths, so these blocks cannot tell a"
                + " kernel of one width from the other");
        if (!IjgShim.int32Is32Bits()) {
            assertEquals(inGolden, computedNow, "the kernels whose dispatchers differ here");
        }
    }

    /** The four kernels without {@code INT32} arithmetic run the same code, and give the same values, in both. */
    @Test
    void theDctelemKernelsGiveTheSameSamplesInBothWidths() {
        JpegGoldens golden = JpegGoldens.load(GOLDEN_FILE);
        Map<String, String> now = hashes();
        for (String kernel : DCTELEM_KERNELS) {
            assertEquals(golden.require(key(kernel, LONG)), golden.require(key(kernel, INT)),
                    () -> "the golden " + kernel + " IDCT, which has no INT32 arithmetic, differs between the widths");
            assertEquals(now.get(key(kernel, LONG)), now.get(key(kernel, INT)),
                    () -> "the " + kernel + " IDCT, which has no INT32 arithmetic, differs between the dispatchers");
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Hashes
    // ---------------------------------------------------------------------------------------------

    /**
     * {@code blocks}, {@code blocks.digest} and {@code kernel.<name>.long|int}, the last through the dispatcher
     * of that name, computed once per test JVM.
     */
    private static synchronized Map<String, String> hashes() {
        if (computed == null) {
            List<Block> blocks = blocks();
            Map<String, String> values = new LinkedHashMap<>();
            values.put("blocks", Integer.toString(blocks.size()));
            values.put("blocks.digest", JpegTestSupport.sha256Hex(serialize(blocks)));
            Map<String, Integer> methods = IjgShim.idctMethods();
            for (Map.Entry<String, Integer> method : methods.entrySet()) {
                String kernel = kernelName(method.getKey());
                values.put(key(kernel, LONG), hash(method.getValue(), blocks, true));
                values.put(key(kernel, INT), hash(method.getValue(), blocks, false));
            }
            computed = values;
        }
        return computed;
    }

    private static String hash(int method, List<Block> blocks, boolean longWidth) {
        MessageDigest digest = sha256();
        byte[][] out = new byte[ROWS][COLS];
        int[] ws = new int[8 * 16];
        long[] ws32 = new long[8];
        for (Block block : blocks) {
            for (byte[] row : out) {
                Arrays.fill(row, (byte) block.sentinel());
            }
            if (longWidth) {
                IjgShim.inverseDctLong(method, block.quant(), block.coef(), out, block.outRow(), block.outCol(), ws,
                        ws32);
            } else {
                IjgShim.inverseDctInt32(method, block.quant(), block.coef(), out, block.outRow(), block.outCol(), ws);
            }
            for (byte[] row : out) {
                digest.update(row);
            }
        }
        return JpegTestSupport.hex(digest.digest());
    }

    private static List<String> kernelNames() {
        return IjgShim.idctMethods().keySet().stream().map(JIdctKernelGoldenTest::kernelName).toList();
    }

    /** {@code IDCT_ISLOW} is {@code islow}, {@code IDCT_16X8} is {@code 16x8}. */
    private static String kernelName(String constant) {
        return constant.substring("IDCT_".length()).toLowerCase(Locale.ROOT);
    }

    private static String key(String kernel, String width) {
        return "kernel." + kernel + "." + width;
    }

    /**
     * The blocks as little-endian records of 64 {@code short} coefficients, 64 {@code int} multipliers, then the
     * output row, the output column and the sentinel as {@code int}s: what {@code blocks.digest} hashes, and the
     * input format of the C driver the golden file was tied with.
     */
    static byte[] serialize(List<Block> blocks) {
        ByteBuffer buffer = ByteBuffer.allocate(blocks.size() * (64 * 2 + 64 * 4 + 3 * 4))
                .order(ByteOrder.LITTLE_ENDIAN);
        for (Block block : blocks) {
            for (short c : block.coef()) {
                buffer.putShort(c);
            }
            for (int q : block.quant()) {
                buffer.putInt(q);
            }
            buffer.putInt(block.outRow()).putInt(block.outCol()).putInt(block.sentinel());
        }
        return buffer.array();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every JDK", e);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Blocks
    // ---------------------------------------------------------------------------------------------

    /** The blocks, the three categories taking turns. */
    static List<Block> blocks() {
        SplitMix64 random = new SplitMix64(SEED);
        List<Block> blocks = new ArrayList<>(3 * BLOCKS_PER_CATEGORY);
        for (int i = 0; i < 3 * BLOCKS_PER_CATEGORY; i++) {
            short[] coef = new short[64];
            int[] quant = new int[64];
            switch (i % 3) {
                case 0 -> realistic(random, coef, quant);
                case 1 -> sparse(random, i / 3, coef, quant);
                default -> adversarial(random, coef, quant);
            }
            blocks.add(new Block(coef, quant, random.below(3), random.below(8), random.below(256)));
        }
        return blocks;
    }

    private static void realistic(SplitMix64 random, short[] coef, int[] quant) {
        standardQuant(random, quant);
        coef[0] = (short) (random.below(2047) - 1023);
        for (int k = 1; k < 64; k++) {
            int diagonal = (k >> 3) + (k & 7);
            if (random.below(16) < DENSITY[diagonal]) {
                int bits = Math.max(1, 6 - diagonal / 2);
                coef[k] = (short) signed(random, 1 + random.below(1 << bits));
            }
        }
    }

    /**
     * The first {@code 64 * 2 * MAGNITUDES.length} sparse blocks hold one non-zero coefficient each, every
     * position with every magnitude and both signs; the rest are drawn from the zero patterns.
     */
    private static void sparse(SplitMix64 random, int index, short[] coef, int[] quant) {
        if (random.below(2) == 0) {
            standardQuant(random, quant);
        } else {
            for (int k = 0; k < 64; k++) {
                quant[k] = 1 + random.below(random.below(4) == 0 ? 65535 : 255);
            }
        }
        if (index < 64 * 2 * MAGNITUDES.length) {
            int magnitude = MAGNITUDES[(index / 64) % MAGNITUDES.length];
            int value = index / (64 * MAGNITUDES.length) == 0 ? magnitude : -magnitude;
            coef[index % 64] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
            return;
        }
        int large = random.below(4) == 0 ? 32768 : 2000;
        switch (random.below(6)) {
            case 0 -> coef[0] = (short) signed(random, random.below(large));
            case 1 -> {
                for (int k = 0; k < 8; k++) {
                    coef[k] = (short) signed(random, random.below(large));
                }
            }
            case 2 -> {
                for (int k = 0; k < 64; k += 8) {
                    coef[k] = (short) signed(random, random.below(large));
                }
            }
            case 3 -> {
                coef[0] = (short) signed(random, random.below(large));
                for (int column = 0; column < 8; column++) {
                    boolean zero = random.below(2) == 0;
                    for (int row = 1; row < 8; row++) {
                        coef[row * 8 + column] = zero ? 0 : (short) signed(random, random.below(large));
                    }
                }
            }
            case 4 -> {
                coef[0] = (short) signed(random, random.below(large));
                for (int row = 0; row < 8; row++) {
                    boolean zero = random.below(2) == 0;
                    for (int column = row == 0 ? 1 : 0; column < 8; column++) {
                        coef[row * 8 + column] = zero ? 0 : (short) signed(random, random.below(large));
                    }
                }
            }
            default -> {
                coef[0] = (short) signed(random, random.below(large));
                coef[1 + random.below(63)] = (short) signed(random, 1 + random.below(large - 1));
            }
        }
    }

    private static void adversarial(SplitMix64 random, short[] coef, int[] quant) {
        int quantMode = random.below(4);
        for (int k = 0; k < 64; k++) {
            quant[k] = switch (quantMode) {
                case 0 -> 65535;
                case 1 -> random.below(65536);
                case 2 -> SPECIAL_QUANTIZERS[random.below(SPECIAL_QUANTIZERS.length)];
                default -> 32768 + random.below(32768);
            };
        }
        switch (random.below(5)) {
            case 0 -> {
                for (int k = 0; k < 64; k++) {
                    coef[k] = (short) (random.below(65536) - 32768);
                }
            }
            case 1 -> {
                for (int k = 0; k < 64; k++) {
                    coef[k] = SPECIAL_COEFFICIENTS[random.below(SPECIAL_COEFFICIENTS.length)];
                }
            }
            case 2 -> {
                int pattern = random.below(4);
                int flip = random.below(2);
                for (int k = 0; k < 64; k++) {
                    int row = k >> 3;
                    int column = k & 7;
                    int negative = switch (pattern) {
                        case 0 -> 0;
                        case 1 -> (row + column) & 1;
                        case 2 -> row & 1;
                        default -> column & 1;
                    };
                    coef[k] = (negative ^ flip) == 1 ? Short.MIN_VALUE : Short.MAX_VALUE;
                }
            }
            case 3 -> {
                for (int k = 0; k < 64; k++) {
                    coef[k] = random.below(2) == 0 ? Short.MAX_VALUE : Short.MIN_VALUE;
                }
            }
            default -> {
                coef[0] = SPECIAL_COEFFICIENTS[random.below(SPECIAL_COEFFICIENTS.length)];
                for (int n = 1 + random.below(4); n > 0; n--) {
                    coef[random.below(64)] = SPECIAL_COEFFICIENTS[random.below(SPECIAL_COEFFICIENTS.length)];
                }
            }
        }
    }

    /** A standard table scaled to a random quality as libjpeg's {@code jpeg_quality_scaling} does, 1 to 255. */
    private static void standardQuant(SplitMix64 random, int[] quant) {
        int quality = 1 + random.below(100);
        int scale = quality < 50 ? 5000 / quality : 200 - quality * 2;
        int[] base = random.below(2) == 0 ? LUMINANCE : CHROMINANCE;
        for (int k = 0; k < 64; k++) {
            quant[k] = Math.max(1, Math.min(255, (base[k] * scale + 50) / 100));
        }
    }

    private static int signed(SplitMix64 random, int magnitude) {
        return random.below(2) == 0 ? -magnitude : magnitude;
    }

    // ---------------------------------------------------------------------------------------------
    // Capture
    // ---------------------------------------------------------------------------------------------

    /**
     * Extends the golden file as {@link JpegGoldens#extend} does: every value this platform computes has to be
     * the file's, the {@code long} values included only where C's {@code long} has 64 bits, and the file is
     * rewritten with nothing changed. Where it has 32 bits the {@code long} dispatcher has to give the
     * {@code int} values, as the test asserts.
     */
    private static void capture(Map<String, String> values) throws IOException {
        Path module = Path.of("").toAbsolutePath();
        if (!Files.isRegularFile(module.resolve("pom.xml")) || !Files.isDirectory(module.resolve(SOURCE_DIR))) {
            fail("expected the working directory to be modules/javafx.graphics but it is " + module
                    + ", so the golden file would be written somewhere unexpected");
        }
        Path goldenFile = module.resolve(SOURCE_DIR).resolve(GOLDEN_FILE);
        if (!Boolean.getBoolean(REGENERATE_PROPERTY)) {
            fail("a capture rewrites " + goldenFile + ". It reproduces every value the file holds, which was tied"
                    + " to the C, and changes none; add -D" + REGENERATE_PROPERTY + "=true and review the diff.");
        }
        Map<String, String> produced = new LinkedHashMap<>();
        Set<String> notProducedHere = new HashSet<>();
        for (Map.Entry<String, String> value : values.entrySet()) {
            if (IjgShim.int32Is32Bits() && value.getKey().endsWith("." + LONG)) {
                String kernel = value.getKey().substring(0, value.getKey().length() - LONG.length());
                assertEquals(values.get(kernel + INT), value.getValue(), () -> value.getKey()
                        + ": the long dispatcher of a platform whose C long has 32 bits gives the int values");
                notProducedHere.add(value.getKey());
            } else {
                produced.put(value.getKey(), value.getValue());
            }
        }
        JpegGoldens existing = JpegGoldens.of(JpegGoldens.parse(Files.readString(goldenFile, StandardCharsets.UTF_8)));
        Map<String, String> extended = existing.extend(Map.of("kernels", produced), Set.of(), notProducedHere);
        List<String> header = new ArrayList<>();
        header.add("The outputs of the 32 IDCT kernels of the Java port of jidctint.c for the seeded blocks of");
        header.add("JIdctKernelGoldenTest: per kernel and INT32 width, the SHA-256 of the " + ROWS + " x " + COLS
                + " sample buffer");
        header.add("after each block, block after block. Written by JIdctKernelGoldenTest with -D" + CAPTURE_PROPERTY
                + "=true.");
        header.add("");
        header.addAll(C_CONFIRMATION);
        String text = JpegGoldens.format(extended, header);
        Files.writeString(goldenFile, text, StandardCharsets.UTF_8);
        Path classesDir = Files.createDirectories(module.resolve(CLASSES_DIR));
        Files.writeString(classesDir.resolve(GOLDEN_FILE), text, StandardCharsets.UTF_8);
        System.out.println("kernel golden file: " + goldenFile);
        assertTrue(values.size() > 2, "nothing was captured");
    }

    /** SplitMix64 (Steele, Lea and Flood, 2014), so the blocks are fixed by this code alone. */
    private static final class SplitMix64 {

        private long state;

        SplitMix64(long seed) {
            this.state = seed;
        }

        long next() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        /** A value in {@code [0, bound)}; {@code bound} is positive. */
        int below(int bound) {
            return (int) Long.remainderUnsigned(next(), bound);
        }
    }
}
