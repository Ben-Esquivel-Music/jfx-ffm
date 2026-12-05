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

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Component;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Header;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Scan;

/**
 * The corpus members that cover what the first members and the merged-path members of
 * {@link JpegSmartScaleCorpus} leave out: every sampling the decoder handles, restart intervals, the ICC
 * reassembly and each of its error messages, the Adobe colour-space fixups, truncated and corrupt
 * streams, rejected inputs and the dimension limits, the block sizes that select the IDCT kernels no
 * other member reaches, and quantisation tables large enough that a 32-bit and a 64-bit {@code INT32}
 * decode them differently.
 * <p>
 * Everything the JDK writer and header surgery can produce is produced here from code. A block size below
 * 8 needs an encoder, because there the entropy data stops having 64 coefficients a block
 * ({@code jdinput.c:250-284}); one CMYK file with its second and third components sampled twice as densely
 * as the others was made by the same encoder. Those {@link #FIXTURES} were written by the IJG libjpeg 10
 * encoder of commit {@code 9d89bd22c0}
 * (the {@code jc*.c} files the tree no longer has, driven through {@code jpeg_set_defaults},
 * {@code jpeg_set_colorspace}, {@code jpeg_set_quality(75, TRUE)} and, for block size N,
 * {@code block_size = N}) and are committed; each entry gives its exact encoder arguments and SHA-256, and
 * the generator refuses a file whose SHA-256 differs. The arguments are those of the small driver program
 * that called the encoder: {@code --pattern} feeds the samples of {@link JpegTestSupport#rgbPattern},
 * {@link JpegTestSupport#grayPattern} or {@link JpegTestSupport#cmykRaster}, {@code --sampling} sets
 * {@code h_samp_factor} by {@code v_samp_factor} per component, {@code --progressive} calls
 * {@code jpeg_simple_progression}, {@code --adobe off} and {@code --jfif off} clear
 * {@code write_Adobe_marker} and {@code write_JFIF_header}.
 */
final class JpegCoverageCorpus {

    /** Which gap of the corpus a member closes. */
    enum Row {
        SAMPLING,
        RESTART,
        ICC,
        COLOUR,
        CORRUPTION,
        REJECTED,
        BLOCK_SIZE,
        EDGE
    }

    /**
     * One member: its file name, the gap it closes, the size its frame header declares, whether its
     * decode may warn, and whether it is decoded at 1/2, 1/4 and 1/8 as well as at its natural size.
     */
    record Member(String name, Row row, int width, int height, boolean mayWarn, boolean scaled) {
    }

    /** A member written by the IJG encoder: its encoder arguments and the SHA-256 of the committed file. */
    record Fixture(String name, String arguments, String sha256) {
    }

    /** The committed fixtures, in corpus order. */
    static final List<Fixture> FIXTURES = List.of(
            fixture("ijg-b1-ycc-2x2-seq-9x9.jpg", "--width 9 --height 9 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 1 --quality 75",
                    "3b80794f1aeb099e316fab29a92bd177e101f9b231eca8f778469a43b3ca32c7"),
            fixture("ijg-b1-ycc-2x2-prog-9x9.jpg", "--width 9 --height 9 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 1 --quality 75 --progressive",
                    "41d417b2a3a2789a8c492e1cb182522a03713c69b1d75e67f17e7c32cd9b2097"),
            fixture("ijg-b1-gray-seq-9x9.jpg", "--width 9 --height 9 --pattern gray --colorspace gray"
                    + " --block-size 1 --quality 75",
                    "1ff8f9529ff9befb67c2fbe5783271a8c7a1713ebed914f6c089daa180be78ef"),
            fixture("ijg-b2-ycc-2x2-seq-15x9.jpg", "--width 15 --height 9 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 2 --quality 75",
                    "51d5782961854b7a7197c0664b142bc3c9ee6a335d6845710e4c3c01084fa346"),
            fixture("ijg-b2-ycc-2x2-prog-15x9.jpg", "--width 15 --height 9 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 2 --quality 75 --progressive",
                    "5286380e718069ae484f50244ae6639e39f4ba144f85484be26b7b18dd9add5e"),
            fixture("ijg-b2-gray-seq-15x9.jpg", "--width 15 --height 9 --pattern gray --colorspace gray"
                    + " --block-size 2 --quality 75",
                    "27d0539625a96266726f5a98907cc9d178964dfe34fb46ad5c2e816a259ffe5d"),
            fixture("ijg-b3-ycc-2x2-seq-21x13.jpg", "--width 21 --height 13 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 3 --quality 75",
                    "5115f874b6661835b06842ae77c51454cc445aaaa9a0d9dccdd75b71593c9693"),
            fixture("ijg-b3-ycc-2x2-prog-21x13.jpg", "--width 21 --height 13 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 3 --quality 75 --progressive",
                    "67ec7faaee13268837226b509aa53c4ad80567ac187916cca30e2f52ce4477ec"),
            fixture("ijg-b3-gray-seq-21x13.jpg", "--width 21 --height 13 --pattern gray --colorspace gray"
                    + " --block-size 3 --quality 75",
                    "d591ed991f89cee3306a3a507445845d3d47a3939b6196ec329ad3d27ca9f56a"),
            fixture("ijg-b4-ycc-2x2-seq-27x17.jpg", "--width 27 --height 17 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 4 --quality 75",
                    "426f13d655fb3457c638b67a9fcae02b02fab77562b1a3837733baddfc45798d"),
            fixture("ijg-b4-ycc-2x2-prog-27x17.jpg", "--width 27 --height 17 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 4 --quality 75 --progressive",
                    "81d312ff3bfaf40369dfcc1a4c667a8563d3fdee4bee671ced3fd0e3cee688b1"),
            fixture("ijg-b4-gray-seq-27x17.jpg", "--width 27 --height 17 --pattern gray --colorspace gray"
                    + " --block-size 4 --quality 75",
                    "8c26c16369276fec2cc13daf6bbdbd9dae7eb9f584868413e4567543740decd3"),
            fixture("ijg-b5-ycc-2x2-seq-33x21.jpg", "--width 33 --height 21 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 5 --quality 75",
                    "1c26636cb64c8882cf54ab979c777d25b034e52d56a13ff771ded66a9bdbe4e5"),
            fixture("ijg-b5-ycc-2x2-prog-33x21.jpg", "--width 33 --height 21 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 5 --quality 75 --progressive",
                    "cdcf5cfdd6d61ad0106a22ae4e5dd52f081d092992408229a5b2b74483498fd3"),
            fixture("ijg-b5-gray-seq-33x21.jpg", "--width 33 --height 21 --pattern gray --colorspace gray"
                    + " --block-size 5 --quality 75",
                    "63d41ab4b41fc17ee56298935bf27de27f97d3b2ca3a325aa7c912dc139747d6"),
            fixture("ijg-b6-ycc-2x2-seq-39x25.jpg", "--width 39 --height 25 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 6 --quality 75",
                    "8c6f2335439d115c662067bb924210b841ad11b8277543f793f2a209850da346"),
            fixture("ijg-b6-ycc-2x2-prog-39x25.jpg", "--width 39 --height 25 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 6 --quality 75 --progressive",
                    "a183d8c0d975e052d847465fe53c9b4ad5811307c9a665e55f7720128d2b361e"),
            fixture("ijg-b6-gray-seq-39x25.jpg", "--width 39 --height 25 --pattern gray --colorspace gray"
                    + " --block-size 6 --quality 75",
                    "6125763c1fdd3537f3f17c71187beaf16d5672bf7caa535f8d93334c31155e2e"),
            fixture("ijg-b7-ycc-2x2-seq-45x29.jpg", "--width 45 --height 29 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 7 --quality 75",
                    "2603b0c78d6af7395a6593e70529cd51e8a21d95a4a31cc59c48dc5b3c3f90ca"),
            fixture("ijg-b7-ycc-2x2-prog-45x29.jpg", "--width 45 --height 29 --pattern rgb --colorspace ycbcr"
                    + " --sampling 2x2,1x1,1x1 --block-size 7 --quality 75 --progressive",
                    "fd04821c93477898e33764c7ca1f904465af36201d45adcbb43f4cb295cd66a0"),
            fixture("ijg-b7-gray-seq-45x29.jpg", "--width 45 --height 29 --pattern gray --colorspace gray"
                    + " --block-size 7 --quality 75",
                    "af7300cbc927041ea69bc1e13e643b56375a21c9fb0bcb0ac00fd591593acc8f"),
            fixture("ijg-cmyk-subsampled-noadobe-32x24.jpg", "--width 32 --height 24 --pattern cmyk"
                    + " --colorspace cmyk --sampling 1x1,2x2,2x2,1x1 --adobe off --jfif off --quality 75",
                    "5b8828b08bd7744d002841a552ad228e84495bb6a6f62fecebef493134e3f33e"));

    /**
     * Every member, in corpus order: the generator appends them after the members of {@link JpegSmartScaleCorpus},
     * those from {@link #APPENDED} on after its appended ones. How each is made, and why, is in {@link #build}.
     */
    static final List<Member> MEMBERS = List.of(
            member("ycc-444-1h1v-33x21.jpg", Row.SAMPLING, 33, 21),
            member("ycc-422-2h1v-37x19.jpg", Row.SAMPLING, 37, 19),
            member("ycc-440-1h2v-27x35.jpg", Row.SAMPLING, 27, 35),
            member("ycc-411-4h1v-45x17.jpg", Row.SAMPLING, 45, 17),
            member("ycc-3h1v-41x23.jpg", Row.SAMPLING, 41, 23),
            member("ycc-1h3v-23x41.jpg", Row.SAMPLING, 23, 41),
            member("restart-ycc-2h2v-dri2-50x34.jpg", Row.RESTART, 50, 34),
            member("restart-progressive-2h2v-dri3-48x40.jpg", Row.RESTART, 48, 40),
            member("restart-gray-dri5-37x29.jpg", Row.RESTART, 37, 29),
            member("icc-multichunk-32x24.jpg", Row.ICC, 32, 24),
            member("icc-zero-based-32x24.jpg", Row.ICC, 32, 24),
            member("icc-inconsistent-count-32x24.jpg", Row.ICC, 32, 24),
            member("icc-bad-sequence-32x24.jpg", Row.ICC, 32, 24),
            member("icc-wrong-count-32x24.jpg", Row.ICC, 32, 24),
            member("icc-missing-sequence-32x24.jpg", Row.ICC, 32, 24),
            member("icc-empty-32x24.jpg", Row.ICC, 32, 24),
            member("cmyk-adobe0-32x24.jpg", Row.COLOUR, 32, 24),
            member("ycck-adobe2-32x24.jpg", Row.COLOUR, 32, 24),
            member("ijg-cmyk-subsampled-noadobe-32x24.jpg", Row.COLOUR, 32, 24),
            warning("truncated-progressive-48x32.jpg", Row.CORRUPTION, 48, 32),
            warning("corrupt-huffman-64x48.jpg", Row.CORRUPTION, 64, 48),
            warning("corrupt-rst-ycc-2h2v-dri2-50x34.jpg", Row.CORRUPTION, 50, 34),
            warning("corrupt-extraneous-64x48.jpg", Row.CORRUPTION, 64, 48),
            member("reject-arith-sof9-64x48.jpg", Row.REJECTED, 64, 48),
            member("reject-lossless-sof3-64x48.jpg", Row.REJECTED, 64, 48),
            member("reject-precision12-sof1-64x48.jpg", Row.REJECTED, 64, 48),
            member("dim-limit-65500x8-gray.jpg", Row.REJECTED, 65500, 8),
            member("dim-limit-8x65500-gray.jpg", Row.REJECTED, 8, 65500),
            member("dim-over-65501x8-gray.jpg", Row.REJECTED, 65501, 8),
            member("dim-over-8x65501-gray.jpg", Row.REJECTED, 8, 65501),
            new Member("dim-huge-65500x65500-gray.jpg", Row.REJECTED, 65500, 65500, false, false),
            member("dim-empty-65500x0-gray.jpg", Row.REJECTED, 65500, 0),
            member("sof1-1h2v-b10-37x33.jpg", Row.BLOCK_SIZE, 37, 33),
            member("sof1-1h2v-b12-44x45.jpg", Row.BLOCK_SIZE, 44, 45),
            member("sof1-1h2v-b14-53x50.jpg", Row.BLOCK_SIZE, 53, 50),
            member("sof1-1h1v-b09-35x26.jpg", Row.BLOCK_SIZE, 35, 26),
            fixtureMember(0), fixtureMember(1), fixtureMember(2), fixtureMember(3), fixtureMember(4),
            fixtureMember(5), fixtureMember(6), fixtureMember(7), fixtureMember(8), fixtureMember(9),
            fixtureMember(10), fixtureMember(11), fixtureMember(12), fixtureMember(13), fixtureMember(14),
            fixtureMember(15), fixtureMember(16), fixtureMember(17), fixtureMember(18), fixtureMember(19),
            fixtureMember(20),
            member("quant16-sof1-noise-32x24.jpg", Row.EDGE, 32, 24),
            member("cmyk-ids-cmyk-adobe0-32x24.jpg", Row.COLOUR, 32, 24),
            member("rgb-ids-sof1-2h2v-b12-46x47.jpg", Row.COLOUR, 46, 47),
            member("rgb-ids-lse-sof1-2h2v-b12-46x47.jpg", Row.COLOUR, 46, 47),
            member("bgrgb-ids-lse-sof1-2h2v-b12-46x47.jpg", Row.COLOUR, 46, 47),
            member("lse-before-sof-rgb-ids-46x47.jpg", Row.REJECTED, 46, 47),
            member("lse-maxtrans254-rgb-ids-46x47.jpg", Row.REJECTED, 46, 47),
            member("lse-gray-32x32.jpg", Row.REJECTED, 32, 32),
            member("jfif-major3-extraneous-64x48.jpg", Row.COLOUR, 64, 48),
            member("adobe2-ids-abc-extraneous-64x48.jpg", Row.COLOUR, 64, 48),
            member("adobe1-ids-abcd-extraneous-32x24.jpg", Row.COLOUR, 32, 24),
            member("two-soi-gray-32x32.jpg", Row.REJECTED, 32, 32),
            member("components11-sos1-32x32.jpg", Row.REJECTED, 32, 32),
            warning("restart-next-ycc-2h2v-dri2-50x34.jpg", Row.RESTART, 50, 34),
            warning("restart-prior-ycc-2h2v-dri2-50x34.jpg", Row.RESTART, 50, 34),
            warning("restart-eoi-ycc-2h2v-dri2-50x34.jpg", Row.RESTART, 50, 34),
            warning("restart-code80-ycc-2h2v-dri2-50x34.jpg", Row.RESTART, 50, 34),
            member("quant16-short9-gray-32x32.jpg", Row.EDGE, 32, 32),
            member("dht-short-length-64x48.jpg", Row.REJECTED, 64, 48),
            warning("corrupt-extraneous-ff00-64x48.jpg", Row.CORRUPTION, 64, 48),
            member("sw-q65535-dc-64x48.jpg", Row.EDGE, 64, 48),
            member("sw-q30000-dc-64x48.jpg", Row.EDGE, 64, 48),
            warning("progressive-refine-repeated-48x32.jpg", Row.CORRUPTION, 48, 32),
            warning("progressive-refine-bad-code-48x32.jpg", Row.CORRUPTION, 48, 32),
            member("progressive-bad-first-scan-16384x16384-gray.jpg", Row.REJECTED, 16384, 16384));

    /**
     * The index in {@link #MEMBERS} of the first member the corpus holds after the merged-path members that
     * {@link JpegSmartScaleCorpus} appends; the generator appends these last, so that every earlier member
     * keeps its place in the corpus.
     */
    static final int APPENDED = 59;

    /**
     * The members captured before this class existed, with the size their frame headers declare, so that
     * they too are decoded at every scale their size allows. {@code corrupt.jpg} declares 200x200 and
     * fails at every scale while its header is read.
     */
    private static final Map<String, int[]> EARLIER_SIZES = Map.of(
            JpegTestSupport.BASELINE, new int[] {64, 48},
            JpegTestSupport.GRAY, new int[] {32, 32},
            JpegTestSupport.PROGRESSIVE, new int[] {48, 32},
            JpegTestSupport.ODD, new int[] {17, 13},
            JpegTestSupport.ICC, new int[] {32, 24},
            JpegTestSupport.ICC_INVALID, new int[] {32, 24},
            JpegTestSupport.ADOBE_UNKNOWN, new int[] {64, 48},
            JpegTestSupport.CMYK, new int[] {32, 24},
            JpegTestSupport.CORRUPT, new int[] {200, 200},
            JpegTestSupport.TRUNCATED, new int[] {64, 48});

    /**
     * Members whose decoded pixels differ between a C build with a 32-bit {@code INT32} (Windows) and one
     * with a 64-bit {@code INT32} (Linux, macOS): the pixel SHA-256 of each of their decodes is kept once
     * per width. Found by capturing on Windows and decoding in WSL: the 16-bit quantisation member differs
     * at 1/1, 1/2 and 1/4; at 1/8, where the 1x1 IDCT only descales the DC term, the two agree. The two
     * block-smoothing members differ because {@code decompress_smooth_data} ({@code jdcoefct.c}) estimates
     * their AC coefficients from products beyond 2^31.
     */
    static final Set<String> PLATFORM_DIVERGENCES = Set.of("quant16-sof1-noise-32x24.jpg",
            "sw-q65535-dc-64x48.jpg", "sw-q30000-dc-64x48.jpg");

    private static final int SOF0 = 0xC0;
    private static final int DHT = 0xC4;
    private static final int DQT = 0xDB;
    private static final int EOI = 0xD9;
    private static final int LSE = 0xF8;

    /** The side of {@code progressive-bad-first-scan-16384x16384-gray.jpg}: one 2048 x 2048-block array. */
    private static final int HUGE_SIDE = 16384;

    /** The bytes {@code corrupt-extraneous-64x48.jpg} puts before the EOI, which no Huffman decode reads. */
    private static final byte[] EXTRANEOUS = {0x12, 0x34, 0x56};

    /** The major version in a JFIF APP0 segment that directly follows the SOI. */
    private static final int JFIF_MAJOR_VERSION = 11;

    private JpegCoverageCorpus() {
    }

    private static Fixture fixture(String name, String arguments, String sha256) {
        return new Fixture(name, arguments, sha256);
    }

    private static Member member(String name, Row row, int width, int height) {
        return new Member(name, row, width, height, false, true);
    }

    private static Member warning(String name, Row row, int width, int height) {
        return new Member(name, row, width, height, true, true);
    }

    /** The size a fixture's name ends with; block size below 8, or the CMYK fixture. */
    private static Member fixtureMember(int index) {
        String name = FIXTURES.get(index).name();
        String size = name.substring(name.lastIndexOf('-') + 1, name.length() - ".jpg".length());
        int x = size.indexOf('x');
        return member(name, Row.BLOCK_SIZE, Integer.parseInt(size.substring(0, x)),
                Integer.parseInt(size.substring(x + 1)));
    }

    /** The member called {@code name}, or {@code null} for a member of another corpus class. */
    static Member member(String name) {
        for (Member member : MEMBERS) {
            if (member.name().equals(name)) {
                return member;
            }
        }
        return null;
    }

    static boolean mayWarn(String name) {
        Member member = member(name);
        return member != null && member.mayWarn();
    }

    /**
     * The size the frame header of corpus member {@code name} declares, or {@code null} when the member
     * is only decoded at its natural size.
     */
    static int[] scaledSize(String name) {
        Member member = member(name);
        if (member != null) {
            return member.scaled() ? new int[] {member.width(), member.height()} : null;
        }
        JpegSmartScaleCorpus.Member smartScale = JpegSmartScaleCorpus.member(name);
        if (smartScale != null) {
            return new int[] {smartScale.width(), smartScale.height()};
        }
        return EARLIER_SIZES.get(name);
    }

    // ---------------------------------------------------------------------------------------------
    // Generation
    // ---------------------------------------------------------------------------------------------

    /**
     * Builds every member in {@link #MEMBERS} order. {@code earlier} holds the members built before, some
     * of which are sources here; the fixtures are read from {@code sourceDir}, where they are committed.
     *
     * @throws IllegalStateException if a source does not have the structure its member needs, or a
     *         fixture is missing or is not the file its SHA-256 names
     */
    static Map<String, byte[]> build(Map<String, byte[]> earlier, Path sourceDir) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        byte[] baseline = require(earlier, JpegTestSupport.BASELINE);
        byte[] progressive = require(earlier, JpegTestSupport.PROGRESSIVE);
        float quality = JpegTestSupport.QUALITY;

        // Sampling at block size 8. 4:2:2 and 4:4:0 select the 16x8 and 8x16 IDCTs for chroma, and their
        // halves at the smaller scales; 4:1:1 and the factor-3 members upsample in jdsample.c, by 4 and by 3.
        put(files, "ycc-444-1h1v-33x21.jpg", sampled(33, 21, 1, 1));
        put(files, "ycc-422-2h1v-37x19.jpg", sampled(37, 19, 2, 1));
        put(files, "ycc-440-1h2v-27x35.jpg", sampled(27, 35, 1, 2));
        put(files, "ycc-411-4h1v-45x17.jpg", sampled(45, 17, 4, 1));
        put(files, "ycc-3h1v-41x23.jpg", sampled(41, 23, 3, 1));
        put(files, "ycc-1h3v-23x41.jpg", sampled(23, 41, 1, 3));

        // Restart intervals: RSTn markers in sequential, progressive and single-component entropy data.
        byte[] restarts = requireRestarts(JpegTestSupport.writeJpegWithRestarts(
                JpegTestSupport.rgbPattern(50, 34), quality, false, 2));
        put(files, "restart-ycc-2h2v-dri2-50x34.jpg", restarts);
        put(files, "restart-progressive-2h2v-dri3-48x40.jpg", requireRestarts(
                JpegTestSupport.writeJpegWithRestarts(JpegTestSupport.rgbPattern(48, 40), quality, true, 3)));
        put(files, "restart-gray-dri5-37x29.jpg", requireRestarts(
                JpegTestSupport.writeJpegWithRestarts(JpegTestSupport.grayPattern(37, 29), quality, false, 5)));

        // ICC: a profile in three chunks written out of order and one numbered from 0, both reassembled;
        // then one member for each message of IioDecoder.readIccProfile that an input can reach. "duplicate
        // sequence numbers" is icc-invalid-32x24.jpg. "invalid data length" cannot be reached: a marker is
        // ICC only with at least 14 bytes (IioDecoder.markerIsIcc), and a marker holds at most 65533.
        byte[] iccBase = JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(32, 24), quality, false);
        byte[] profile = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
        byte[][] thirds = split(profile, 3);
        byte[][] halves = split(profile, 2);
        byte[] chunk = new byte[64];
        for (int i = 0; i < chunk.length; i++) {
            chunk[i] = (byte) i;
        }
        put(files, "icc-multichunk-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(2, 3, thirds[1]),
                JpegTestSupport.iccSegment(3, 3, thirds[2]), JpegTestSupport.iccSegment(1, 3, thirds[0])));
        put(files, "icc-zero-based-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(0, 2, halves[0]),
                JpegTestSupport.iccSegment(1, 2, halves[1])));
        put(files, "icc-inconsistent-count-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(1, 2, chunk),
                JpegTestSupport.iccSegment(2, 3, chunk)));
        put(files, "icc-bad-sequence-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(3, 2, chunk),
                JpegTestSupport.iccSegment(1, 2, chunk)));
        put(files, "icc-wrong-count-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(1, 3, chunk),
                JpegTestSupport.iccSegment(2, 3, chunk)));
        put(files, "icc-missing-sequence-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(0, 2, chunk),
                JpegTestSupport.iccSegment(2, 2, chunk)));
        put(files, "icc-empty-32x24.jpg", icc(iccBase, JpegTestSupport.iccSegment(1, 1, new byte[0])));

        // Colour: four components with the writer's ids 1 to 4, which libjpeg calls YCCK whatever the markers
        // say (jdapimin.c:176-177), with an Adobe marker of transform 0, which IioDecoder.create then leaves
        // JCS_UNKNOWN (IioDecoder.fixColorSpaces), and of transform 2 (YCCK); and the fixture whose second and third
        // components are sampled more densely than the first, which IioDecoder.create takes for YCCK although its
        // ids say CMYK (IioDecoder.fixColorSpaces). The one member the decoder keeps as CMYK, so that it reaches
        // cmyk_rgb_convert (jdcolor.c:564), is appended last: see below.
        byte[] cmyk = JpegTestSupport.writeJpeg(JpegTestSupport.cmykRaster(32, 24), quality);
        put(files, "cmyk-adobe0-32x24.jpg",
                JpegTestSupport.insertAfterFirstSegment(cmyk, JpegTestSupport.adobeSegment(0)));
        put(files, "ycck-adobe2-32x24.jpg",
                JpegTestSupport.insertAfterFirstSegment(cmyk, JpegTestSupport.adobeSegment(2)));
        putFixture(files, sourceDir, "ijg-cmyk-subsampled-noadobe-32x24.jpg");

        // Truncation and corruption, each with its own warnings: a progressive stream cut inside its middle
        // scan, so that block smoothing works on partial coefficients; a run of all-one bits, which no
        // Huffman code of the writer's tables is; an RSTn marker with the wrong number; bytes the decoder
        // has to skip before the EOI.
        put(files, "truncated-progressive-48x32.jpg", truncateMiddleScan(progressive));
        put(files, "corrupt-huffman-64x48.jpg", overwrite(baseline, JpegTestSupport.startOfScan(baseline) + 100,
                new byte[] {(byte) 0xFF, 0, (byte) 0xFF, 0, (byte) 0xFF, 0, (byte) 0xFF, 0}));
        put(files, "corrupt-rst-ycc-2h2v-dri2-50x34.jpg", renumberSecondRestart(restarts));
        put(files, "corrupt-extraneous-64x48.jpg", insert(baseline, baseline.length - 2, EXTRANEOUS));

        // Rejected inputs: arithmetic coding, lossless and 12-bit samples, none of which this build decodes.
        put(files, "reject-arith-sof9-64x48.jpg", withFrameMarker(baseline, 0xC9));
        put(files, "reject-lossless-sof3-64x48.jpg", withFrameMarker(baseline, 0xC3));
        byte[] twelveBit = withFrameMarker(baseline, 0xC1);
        twelveBit[JpegSmartScaleCorpus.parse(twelveBit).frame().offset() + 4] = 12;
        put(files, "reject-precision12-sof1-64x48.jpg", twelveBit);

        // The dimension limits: JPEG_MAX_DIMENSION (65500) in either direction decodes, one more is rejected
        // while the header is read, 65500 by 65500 passes libjpeg but not the size check of
        // JPEGImageLoader.load (so it is decoded at its natural size only, and no output buffer is
        // allocated), and a height of 0 is rejected. Flat 1024-pixel bands keep the files at a few kilobytes.
        byte[] wide = JpegTestSupport.writeJpeg(bandedGray(65500, 8), quality, false);
        byte[] high = JpegTestSupport.writeJpeg(bandedGray(8, 65500), quality, false);
        put(files, "dim-limit-65500x8-gray.jpg", wide);
        put(files, "dim-limit-8x65500-gray.jpg", high);
        put(files, "dim-over-65501x8-gray.jpg", resized(wide, 65501, 8));
        put(files, "dim-over-8x65501-gray.jpg", resized(high, 8, 65501));
        put(files, "dim-huge-65500x65500-gray.jpg", resized(wide, 65500, 65500));
        put(files, "dim-empty-65500x0-gray.jpg", resized(wide, 65500, 0));

        // Block sizes: 1h2v at 10, 12 and 14 are the only members whose chroma selects the 5x10, 6x12, 7x14
        // and 3x6 IDCTs (at 1/2 and 1/4); a 1h1v member at block size 9; and the IJG fixtures for every
        // block size below 8. The surgery is that of JpegSmartScaleCorpus: MCUs of N by 2N, and of N by N.
        byte[] source1h2v = requireSampling(JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(32, 32),
                quality, 1, 2), 1, 2);
        byte[] source1h1v = requireSampling(JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(32, 24),
                quality, 1, 1), 1, 1);
        put(files, "sof1-1h2v-b10-37x33.jpg",
                JpegSmartScaleCorpus.smartScale(source1h2v, "sof1-1h2v-b10-37x33.jpg", 10, 37, 33, false));
        put(files, "sof1-1h2v-b12-44x45.jpg",
                JpegSmartScaleCorpus.smartScale(source1h2v, "sof1-1h2v-b12-44x45.jpg", 12, 44, 45, false));
        put(files, "sof1-1h2v-b14-53x50.jpg",
                JpegSmartScaleCorpus.smartScale(source1h2v, "sof1-1h2v-b14-53x50.jpg", 14, 53, 50, false));
        put(files, "sof1-1h1v-b09-35x26.jpg",
                JpegSmartScaleCorpus.smartScale(source1h1v, "sof1-1h1v-b09-35x26.jpg", 9, 35, 26, false));
        for (Fixture fixture : FIXTURES.subList(0, FIXTURES.size() - 1)) {
            putFixture(files, sourceDir, fixture.name());
        }

        // 16-bit quantisation tables of 65535 over coefficients written at quality 1.0: every dequantised
        // coefficient is large, so the ISLOW intermediates leave the range of a 32-bit INT32.
        byte[] noise = JpegTestSupport.writeJpeg(JpegTestSupport.noisePattern(32, 24, 45), 1.0f, false);
        put(files, "quant16-sof1-noise-32x24.jpg", sixteenBitTables(withFrameMarker(noise, 0xC1)));

        // CMYK as the decoder sees it: cmyk-adobe0-32x24.jpg with the component ids C, M, Y and K in the
        // SOF and the SOS (jdapimin.c:178-179). None of its components is subsampled, so IioDecoder.create keeps
        // JCS_CMYK and asks for RGB.
        byte[] cmykIds = JpegTestSupport.insertAfterFirstSegment(cmyk, JpegTestSupport.adobeSegment(0));
        JpegSmartScaleCorpus.renameComponents(cmykIds, JpegSmartScaleCorpus.parse(cmykIds),
                new int[] {'C', 'M', 'Y', 'K'});
        put(files, "cmyk-ids-cmyk-adobe0-32x24.jpg", cmykIds);

        buildAppended(files, earlier, baseline, progressive, cmyk, restarts);

        List<String> order = MEMBERS.stream().map(Member::name).toList();
        if (!order.equals(List.copyOf(files.keySet()))) {
            throw new IllegalStateException("built " + files.keySet() + " instead of " + order);
        }
        return files;
    }

    /**
     * The members from {@link #APPENDED} on, in their order: paths of the marker reader, the colour converters
     * and the entropy decoders that no member reached before, each made from a member already built.
     */
    private static void buildAppended(Map<String, byte[]> files, Map<String, byte[]> earlier, byte[] baseline,
            byte[] progressive, byte[] cmyk, byte[] restarts) {
        // RGB by its component ids R, G and B (jdapimin.c:140-141), which IioDecoder.create keeps: rgb_convert, and
        // at 1/1 h2v2_upsample. A valid LSE marker after the SOF (jdmarker.c get_lse) makes the colour
        // transform subtract green: rgb1_rgb_convert with the ids R, G and B; with the big-gamut r, g and b
        // jinit_color_deconverter has no RGB output for it. Then the LSE marker rejected: before the SOF and in
        // a frame of one component by get_lse, with a MAXTRANS of 254 by jinit_color_deconverter.
        byte[] smartScale = require(earlier, "sof1-2h2v-b12-46x47.jpg");
        byte[] rgbIds = renamed(smartScale, 'R', 'G', 'B');
        byte[] bigGamutRgbIds = renamed(smartScale, 'r', 'g', 'b');
        byte[] gray = require(earlier, JpegTestSupport.GRAY);
        put(files, "rgb-ids-sof1-2h2v-b12-46x47.jpg", rgbIds);
        put(files, "rgb-ids-lse-sof1-2h2v-b12-46x47.jpg", afterFrame(rgbIds, lse(rgbIds, 255)));
        put(files, "bgrgb-ids-lse-sof1-2h2v-b12-46x47.jpg", afterFrame(bigGamutRgbIds, lse(bigGamutRgbIds, 255)));
        put(files, "lse-before-sof-rgb-ids-46x47.jpg",
                insert(rgbIds, JpegSmartScaleCorpus.parse(rgbIds).frame().offset(), lse(rgbIds, 255)));
        put(files, "lse-maxtrans254-rgb-ids-46x47.jpg", afterFrame(rgbIds, lse(rgbIds, 254)));
        put(files, "lse-gray-32x32.jpg", afterFrame(gray, lse(rgbIds, 255)));

        // Warnings raised while the header is read reach no listener, as the loader reads the header before
        // one is attached; but libjpeg passes on only the first warning of a decode, so a header warning hides
        // every later one. Each of these members therefore also has the bytes of corrupt-extraneous-64x48.jpg
        // before its EOI, whose warning is delivered exactly when the header raised none: JFIF major version
        // 3 (jdmarker.c examine_app0), and the two sites of JWRN_ADOBE_XFORM in jdapimin.c, three components
        // with the ids a, b and c, no JFIF marker and Adobe transform 2, and four with the ids a to d and
        // Adobe transform 1.
        int jfifEnd = jfifSegmentEnd(baseline);
        byte[] jfifMajor3 = withExtraneousBytes(baseline);
        jfifMajor3[JFIF_MAJOR_VERSION] = 3;
        put(files, "jfif-major3-extraneous-64x48.jpg", jfifMajor3);
        byte[] noJfif = concat(Arrays.copyOfRange(baseline, 0, 2),
                Arrays.copyOfRange(baseline, jfifEnd, baseline.length));
        byte[] abc = JpegTestSupport.insertAfterFirstSegment(renamed(noJfif, 'a', 'b', 'c'),
                JpegTestSupport.adobeSegment(2));
        put(files, "adobe2-ids-abc-extraneous-64x48.jpg", withExtraneousBytes(abc));
        byte[] abcd = JpegTestSupport.insertAfterFirstSegment(renamed(cmyk, 'a', 'b', 'c', 'd'),
                JpegTestSupport.adobeSegment(1));
        put(files, "adobe1-ids-abcd-extraneous-32x24.jpg", withExtraneousBytes(abcd));

        // A second SOI (jdmarker.c get_soi), and a frame of eleven components, one more than MAX_COMPONENTS,
        // with a scan of one (jdinput.c initial_setup).
        put(files, "two-soi-gray-32x32.jpg", concat(Arrays.copyOfRange(gray, 0, 2), gray));
        put(files, "components11-sos1-32x32.jpg", elevenComponents(gray));

        // Restart resynchronisation (jdmarker.c jpeg_resync_to_restart) where the second RSTn of
        // restart-ycc-2h2v-dri2-50x34.jpg, RST1, should be: RST2, one of the next two (action 3; one restart
        // later the real RST2 is a prior one, action 2, and the RST3 it scans to is the one expected, action
        // 1); RST0, a prior one (action 2, then 3 at the RST2 it scans to); the EOI, a marker that is no RSTn
        // (action 3 at that and every later restart); and 0x80, a code below SOF0 (action 2, then 3).
        put(files, "restart-next-ycc-2h2v-dri2-50x34.jpg", replaceSecondRestart(restarts, 0xD2));
        put(files, "restart-prior-ycc-2h2v-dri2-50x34.jpg", replaceSecondRestart(restarts, 0xD0));
        put(files, "restart-eoi-ycc-2h2v-dri2-50x34.jpg", replaceSecondRestart(restarts, EOI));
        put(files, "restart-code80-ycc-2h2v-dri2-50x34.jpg", replaceSecondRestart(restarts, 0x80));

        // jdmarker.c: a 16-bit DQT table of 9 entries (get_dqt takes length / 2 entries, in the 3x3 natural
        // order, and sets the other 55 to 1); a DHT segment one byte too short for its last table (get_dht
        // compares that table's count with what is left); FF 00 among the bytes next_marker skips before the
        // EOI, which it counts as two.
        put(files, "quant16-short9-gray-32x32.jpg", shortSixteenBitTable(gray, 9));
        put(files, "dht-short-length-64x48.jpg", firstHuffmanSegmentOneByteShort(baseline));
        put(files, "corrupt-extraneous-ff00-64x48.jpg", insert(baseline, baseline.length - 2,
                new byte[] {0x12, 0x34, (byte) 0xFF, 0x00, 0x56}));

        // Block smoothing (jdcoefct.c decompress_smooth_data) whose AC estimates take INT32 products beyond
        // 2^31, so that a 32-bit and a 64-bit INT32 decode them differently: see PLATFORM_DIVERGENCES.
        put(files, "sw-q65535-dc-64x48.jpg", smoothingWidth(65535));
        put(files, "sw-q30000-dc-64x48.jpg", smoothingWidth(30000));

        // AC refinement (jdhuff.c decode_mcu_AC_refine) on progressive-48x32.jpg, whose last scan refines the
        // luma AC band: that scan repeated, so that its correction bits meet bits the first pass set; and the
        // value 0x11 of its Huffman table made 0x12, a newly nonzero coefficient of size 2, which libjpeg warns
        // of and decodes as one of size 1.
        put(files, "progressive-refine-repeated-48x32.jpg", lastScanRepeated(progressive));
        put(files, "progressive-refine-bad-code-48x32.jpg", lastRefinementTableWithSizeTwo(progressive));

        put(files, "progressive-bad-first-scan-16384x16384-gray.jpg", hugeFrameWithBadFirstScan());
    }

    /**
     * The JDK writer's progressive 64x64 grey image with the frame header made 16384x16384 and the first
     * scan header, a DC scan, made Ss=0 Se=63 Ah=0 Al=1. libjpeg reads the header, realizes the 512 MiB
     * coefficient array and rejects that scan when its first input pass starts, before any row is used.
     */
    static byte[] hugeFrameWithBadFirstScan() {
        byte[] jpeg = JpegTestSupport.writeJpeg(JpegTestSupport.grayPattern(64, 64), JpegTestSupport.QUALITY,
                true);
        Header header = JpegSmartScaleCorpus.parse(jpeg);
        if (header.frame().marker() != 0xC2 || header.frame().components().size() != 1) {
            throw new IllegalStateException("expected a progressive frame of one component");
        }
        JpegSmartScaleCorpus.setSize(jpeg, header.frame(), HUGE_SIDE, HUGE_SIDE);
        int ss = header.scans().get(0).seOffset() - 1;
        jpeg[ss] = 0;
        jpeg[ss + 1] = 63;
        jpeg[ss + 2] = 0x01;
        return jpeg;
    }

    private static byte[] require(Map<String, byte[]> earlier, String name) {
        byte[] jpeg = earlier.get(name);
        if (jpeg == null) {
            throw new IllegalStateException(name + " must be built before the coverage members");
        }
        return jpeg;
    }

    private static void put(Map<String, byte[]> files, String name, byte[] jpeg) {
        if (files.put(name, jpeg) != null) {
            throw new IllegalStateException("built " + name + " twice");
        }
    }

    private static void putFixture(Map<String, byte[]> files, Path sourceDir, String name) throws IOException {
        Fixture fixture = FIXTURES.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
        Path file = sourceDir.resolve(name);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("the IJG fixture " + file + " is missing; write it with the IJG"
                    + " encoder of commit 9d89bd22c0 and the arguments " + fixture.arguments());
        }
        byte[] jpeg = Files.readAllBytes(file);
        if (!JpegTestSupport.sha256Hex(jpeg).equals(fixture.sha256())) {
            throw new IllegalStateException("the IJG fixture " + file + " is not the file its SHA-256 "
                    + fixture.sha256() + " names");
        }
        put(files, name, jpeg);
    }

    private static byte[] sampled(int width, int height, int lumaH, int lumaV) {
        return requireSampling(JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(width, height),
                JpegTestSupport.QUALITY, lumaH, lumaV), lumaH, lumaV);
    }

    private static byte[] requireSampling(byte[] jpeg, int lumaH, int lumaV) {
        List<Component> components = JpegSmartScaleCorpus.parse(jpeg).frame().components();
        if (components.size() != 3 || components.get(0).h() != lumaH || components.get(0).v() != lumaV
                || components.get(1).h() != 1 || components.get(1).v() != 1
                || components.get(2).h() != 1 || components.get(2).v() != 1) {
            throw new IllegalStateException("the JDK writer did not produce " + lumaH + "h" + lumaV
                    + "v sampling: " + components);
        }
        return jpeg;
    }

    private static byte[] requireRestarts(byte[] jpeg) {
        int restarts = 0;
        for (Scan scan : JpegSmartScaleCorpus.parse(jpeg).scans()) {
            for (int i = scan.headerEnd(); i + 1 < scan.entropyEnd(); i++) {
                if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xF8) == 0xD0) {
                    restarts++;
                }
            }
        }
        if (restarts == 0) {
            throw new IllegalStateException("the JDK writer wrote no RSTn marker");
        }
        return jpeg;
    }

    /** {@code profile} in {@code parts} pieces of nearly equal length. */
    private static byte[][] split(byte[] profile, int parts) {
        byte[][] pieces = new byte[parts][];
        for (int i = 0; i < parts; i++) {
            pieces[i] = Arrays.copyOfRange(profile, profile.length * i / parts, profile.length * (i + 1) / parts);
        }
        return pieces;
    }

    private static byte[] icc(byte[] base, byte[]... segments) {
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        for (byte[] segment : segments) {
            joined.writeBytes(segment);
        }
        return JpegTestSupport.insertAfterFirstSegment(base, joined.toByteArray());
    }

    private static byte[] truncateMiddleScan(byte[] progressive) {
        List<Scan> scans = JpegSmartScaleCorpus.parse(progressive).scans();
        Scan scan = scans.get(scans.size() / 2);
        return JpegTestSupport.truncate(progressive, scan.headerEnd() + (scan.entropyEnd() - scan.headerEnd()) / 2);
    }

    private static byte[] overwrite(byte[] jpeg, int at, byte[] bytes) {
        byte[] out = jpeg.clone();
        System.arraycopy(bytes, 0, out, at, bytes.length);
        return out;
    }

    private static byte[] insert(byte[] jpeg, int at, byte[] bytes) {
        byte[] out = new byte[jpeg.length + bytes.length];
        System.arraycopy(jpeg, 0, out, 0, at);
        System.arraycopy(bytes, 0, out, at, bytes.length);
        System.arraycopy(jpeg, at, out, at + bytes.length, jpeg.length - at);
        return out;
    }

    /** The second RSTn of the first scan gets the number four further on. */
    private static byte[] renumberSecondRestart(byte[] jpeg) {
        int at = secondRestart(jpeg);
        byte[] out = jpeg.clone();
        out[at] = (byte) (0xD0 | ((jpeg[at] + 4) & 7));
        return out;
    }

    /** The second RSTn of the first scan, which is RST1, replaced by the marker code {@code marker}. */
    private static byte[] replaceSecondRestart(byte[] jpeg, int marker) {
        int at = secondRestart(jpeg);
        if ((jpeg[at] & 0xFF) != 0xD1) {
            throw new IllegalStateException("the second RSTn of the restart member is not RST1");
        }
        byte[] out = jpeg.clone();
        out[at] = (byte) marker;
        return out;
    }

    /** The offset of the marker code of the second RSTn in the first scan's entropy-coded data. */
    private static int secondRestart(byte[] jpeg) {
        Scan scan = JpegSmartScaleCorpus.parse(jpeg).scans().get(0);
        int seen = 0;
        for (int i = scan.headerEnd(); i + 1 < scan.entropyEnd(); i++) {
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xF8) == 0xD0 && ++seen == 2) {
                return i + 1;
            }
        }
        throw new IllegalStateException("the restart member has fewer than two RSTn markers");
    }

    /** {@code jpeg} with its frame's component ids, in the SOF and in every SOS, set to {@code ids}. */
    private static byte[] renamed(byte[] jpeg, int... ids) {
        byte[] out = jpeg.clone();
        JpegSmartScaleCorpus.renameComponents(out, JpegSmartScaleCorpus.parse(out), ids);
        return out;
    }

    /** {@code segment} inserted directly after the frame header of {@code jpeg}. */
    private static byte[] afterFrame(byte[] jpeg, byte[] segment) {
        int sof = JpegSmartScaleCorpus.parse(jpeg).frame().offset();
        return insert(jpeg, sof + 2 + length(jpeg, sof), segment);
    }

    /**
     * The LSE segment {@code get_lse} accepts for the three-component frame of {@code jpeg}, the inverse
     * colour transform that subtracts green, with {@code maxTrans} as MAXTRANS (255 is the one it accepts):
     * ID 13, MAXTRANS, Nt 3, the ids of the second, first and third components, then F1 0x80 with A(1,1) and
     * A(1,2) 0, F2 0 with A(2,1) 1 and A(2,2) 0, F3 0 with A(3,1) 1 and A(3,2) 0.
     */
    private static byte[] lse(byte[] jpeg, int maxTrans) {
        List<Component> components = JpegSmartScaleCorpus.parse(jpeg).frame().components();
        byte[] payload = {0x0D, (byte) (maxTrans >> 8), (byte) maxTrans, 3,
                (byte) components.get(1).id(), (byte) components.get(0).id(), (byte) components.get(2).id(),
                (byte) 0x80, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0};
        return JpegTestSupport.markerSegment(LSE, payload);
    }

    /** {@code jpeg} with {@link #EXTRANEOUS} between its entropy-coded data and its EOI. */
    private static byte[] withExtraneousBytes(byte[] jpeg) {
        if ((jpeg[jpeg.length - 2] & 0xFF) != 0xFF || (jpeg[jpeg.length - 1] & 0xFF) != EOI) {
            throw new IllegalStateException("expected a stream that ends with its EOI");
        }
        return insert(jpeg, jpeg.length - 2, EXTRANEOUS);
    }

    /** The end of the JFIF APP0 segment that must directly follow the SOI of {@code jpeg}. */
    private static int jfifSegmentEnd(byte[] jpeg) {
        byte[] jfif = {(byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0};
        if (!Arrays.equals(Arrays.copyOfRange(jpeg, 2, 2 + jfif.length), jfif)) {
            throw new IllegalStateException("expected a JFIF APP0 segment of 16 bytes after the SOI");
        }
        return 4 + 16;
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] joined = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }

    /**
     * The frame header of the one-component {@code jpeg} rewritten with eleven components, ids 1 to 11, each
     * sampled 1x1 with the first component's quantisation table; its scan keeps its one component.
     */
    private static byte[] elevenComponents(byte[] jpeg) {
        Header header = JpegSmartScaleCorpus.parse(jpeg);
        int sof = header.frame().offset();
        if (header.frame().components().size() != 1) {
            throw new IllegalStateException("expected a frame of one component");
        }
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(jpeg, sof + 4, 5);
        payload.write(11);
        for (int id = 1; id <= 11; id++) {
            payload.write(id);
            payload.write(0x11);
            payload.write(jpeg[sof + 12]);
        }
        return replaceSegment(jpeg, sof, JpegTestSupport.markerSegment(header.frame().marker(),
                payload.toByteArray()));
    }

    /**
     * The first DQT segment of {@code jpeg}, which must hold one 8-bit table, replaced by one with a 16-bit
     * table of the first {@code count} entries of that table.
     */
    private static byte[] shortSixteenBitTable(byte[] jpeg, int count) {
        int dqt = segment(jpeg, DQT);
        if (length(jpeg, dqt) != 2 + 1 + 64 || (jpeg[dqt + 4] & 0xF0) != 0) {
            throw new IllegalStateException("expected a DQT segment of one 8-bit table");
        }
        ByteArrayOutputStream table = new ByteArrayOutputStream();
        table.write(0x10 | (jpeg[dqt + 4] & 0x0F));
        for (int i = 0; i < count; i++) {
            table.write(0);
            table.write(jpeg[dqt + 5 + i]);
        }
        return replaceSegment(jpeg, dqt, JpegTestSupport.markerSegment(DQT, table.toByteArray()));
    }

    /** The length field of the first DHT segment of {@code jpeg} made one smaller. */
    private static byte[] firstHuffmanSegmentOneByteShort(byte[] jpeg) {
        int dht = segment(jpeg, DHT);
        int length = length(jpeg, dht) - 1;
        byte[] out = jpeg.clone();
        out[dht + 2] = (byte) (length >> 8);
        out[dht + 3] = (byte) length;
        return out;
    }

    /**
     * A progressive grey 64x48 of the JDK writer at quality 1.0, so that every quantiser is 1, of 8x8 blocks
     * alternating between 0 and 255 with every third column of blocks 128, so that neighbouring DC values
     * differ by up to about 2040. Its first DQT table is rewritten with 16-bit precision, zigzag entries 0 to
     * 5 {@code q} and the rest 1, and it is cut after its first scan, the DC one, with an EOI appended. Block
     * smoothing then estimates the first five AC coefficients from {@code 36 * Q00 * (DC4 - DC6)} and its
     * kin, which pass 2^31 for a {@code q} above about 29000.
     */
    private static byte[] smoothingWidth(int q) {
        BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_BYTE_GRAY);
        WritableRaster raster = image.getRaster();
        for (int y = 0; y < 48; y++) {
            for (int x = 0; x < 64; x++) {
                int value = ((x / 8 + y / 8) & 1) == 0 ? 0 : 255;
                raster.setSample(x, y, 0, (x / 8) % 3 == 2 ? 128 : value);
            }
        }
        byte[] jpeg = JpegTestSupport.writeJpeg(image, 1.0f, true);
        int dqt = segment(jpeg, DQT);
        int length = length(jpeg, dqt);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, dqt);
        out.write(0xFF);
        out.write(DQT);
        out.write((length + 64) >> 8);
        out.write(length + 64);
        out.write(0x10 | (jpeg[dqt + 4] & 0x0F));
        for (int i = 0; i < 64; i++) {
            int entry = i < 6 ? q : 1;
            out.write(entry >> 8);
            out.write(entry);
        }
        out.write(jpeg, dqt + 4 + 65, jpeg.length - (dqt + 4 + 65));
        byte[] sixteenBit = out.toByteArray();
        int end = JpegSmartScaleCorpus.parse(sixteenBit).scans().get(0).entropyEnd();
        byte[] cut = Arrays.copyOf(sixteenBit, end + 2);
        cut[end] = (byte) 0xFF;
        cut[end + 1] = (byte) EOI;
        return cut;
    }

    /** The last scan of {@code jpeg}, an AC refinement scan, repeated directly after itself. */
    private static byte[] lastScanRepeated(byte[] jpeg) {
        Scan last = lastAcRefinementScan(jpeg);
        return insert(jpeg, last.entropyEnd(), Arrays.copyOfRange(jpeg, last.offset(), last.entropyEnd()));
    }

    /**
     * The first value of size 1 in the Huffman table the last scan of {@code jpeg}, an AC refinement scan of
     * one component, decodes with, given the size 2 instead.
     */
    private static byte[] lastRefinementTableWithSizeTwo(byte[] jpeg) {
        List<Scan> scans = JpegSmartScaleCorpus.parse(jpeg).scans();
        Scan last = lastAcRefinementScan(jpeg);
        int table = 0x10 | (jpeg[last.offset() + 6] & 0x0F);
        int values = 0;
        int valueCount = 0;
        int at = 2;
        while (at < last.offset()) {
            int marker = jpeg[at + 1] & 0xFF;
            if (marker == 0xDA) {
                int scanAt = at;
                at = scans.stream().filter(s -> s.offset() == scanAt).findFirst().orElseThrow().entropyEnd();
                continue;
            }
            for (int t = at + 4; marker == DHT && t < at + 2 + length(jpeg, at); ) {
                int count = 0;
                for (int i = 1; i <= 16; i++) {
                    count += jpeg[t + i] & 0xFF;
                }
                if ((jpeg[t] & 0xFF) == table) {
                    values = t + 17;
                    valueCount = count;
                }
                t += 17 + count;
            }
            at += 2 + length(jpeg, at);
        }
        for (int i = values; i < values + valueCount; i++) {
            if ((jpeg[i] & 0x0F) == 1) {
                byte[] out = jpeg.clone();
                out[i] = (byte) ((jpeg[i] & 0xF0) | 2);
                return out;
            }
        }
        throw new IllegalStateException("no value of size 1 in the Huffman table of the last scan");
    }

    private static Scan lastAcRefinementScan(byte[] jpeg) {
        List<Scan> scans = JpegSmartScaleCorpus.parse(jpeg).scans();
        Scan last = scans.get(scans.size() - 1);
        if (last.ss() == 0 || last.ah() == 0 || last.componentIds().size() != 1
                || last.entropyEnd() != jpeg.length - 2) {
            throw new IllegalStateException("expected an AC refinement scan of one component last");
        }
        return last;
    }

    /** The offset of the first segment with {@code marker} before the first SOS of {@code jpeg}. */
    private static int segment(byte[] jpeg, int marker) {
        for (int at = 2; at + 3 < jpeg.length && (jpeg[at + 1] & 0xFF) != 0xDA; at += 2 + length(jpeg, at)) {
            if ((jpeg[at + 1] & 0xFF) == marker) {
                return at;
            }
        }
        throw new IllegalStateException("no marker 0x" + Integer.toHexString(marker) + " before the first scan");
    }

    /** The length field of the segment at {@code at}. */
    private static int length(byte[] jpeg, int at) {
        return ((jpeg[at + 2] & 0xFF) << 8) | (jpeg[at + 3] & 0xFF);
    }

    private static byte[] replaceSegment(byte[] jpeg, int at, byte[] segment) {
        int end = at + 2 + length(jpeg, at);
        return concat(concat(Arrays.copyOf(jpeg, at), segment), Arrays.copyOfRange(jpeg, end, jpeg.length));
    }

    private static byte[] withFrameMarker(byte[] jpeg, int marker) {
        Header header = JpegSmartScaleCorpus.parse(jpeg);
        if (header.frame().marker() != SOF0) {
            throw new IllegalStateException("expected an SOF0 source");
        }
        byte[] out = jpeg.clone();
        out[header.frame().offset() + 1] = (byte) marker;
        return out;
    }

    private static byte[] resized(byte[] jpeg, int width, int height) {
        byte[] out = jpeg.clone();
        JpegSmartScaleCorpus.setSize(out, JpegSmartScaleCorpus.parse(jpeg).frame(), width, height);
        return out;
    }

    /** Grey bands 1024 pixels wide and high, so that every block is flat. */
    private static BufferedImage bandedGray(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        WritableRaster raster = image.getRaster();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                raster.setSample(x, y, 0, 40 + 24 * (((x >> 10) + (y >> 10)) & 7));
            }
        }
        return image;
    }

    /**
     * Every DQT table rewritten with 16-bit precision ({@code Pq} = 1) and all 64 entries 65535. The
     * marker chain is rebuilt, since each table grows by 64 bytes.
     */
    private static byte[] sixteenBitTables(byte[] jpeg) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        int at = 2;
        while (true) {
            int marker = jpeg[at + 1] & 0xFF;
            int length = ((jpeg[at + 2] & 0xFF) << 8) | (jpeg[at + 3] & 0xFF);
            if (marker == DQT) {
                ByteArrayOutputStream tables = new ByteArrayOutputStream();
                for (int t = at + 4; t < at + 2 + length; t += 1 + 64 * (1 + ((jpeg[t] & 0xFF) >> 4))) {
                    tables.write(0x10 | (jpeg[t] & 0x0F));
                    for (int i = 0; i < 64; i++) {
                        tables.write(0xFF);
                        tables.write(0xFF);
                    }
                }
                out.writeBytes(JpegTestSupport.markerSegment(DQT, tables.toByteArray()));
                at += 2 + length;
            } else if (marker == 0xDA || marker == EOI) {
                out.write(jpeg, at, jpeg.length - at);
                return out.toByteArray();
            } else {
                out.write(jpeg, at, 2 + length);
                at += 2 + length;
            }
        }
    }
}
