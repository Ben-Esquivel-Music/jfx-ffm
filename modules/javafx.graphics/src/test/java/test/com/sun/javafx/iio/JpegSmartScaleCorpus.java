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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The corpus members that reach libjpeg's merged upsampler ({@code jdmerge.c}), and the header surgery
 * that makes them.
 * <p>
 * libjpeg merges upsampling and colour conversion only for a three-component YCbCr or BG_YCC frame
 * sampled 2h1v or 2h2v, converted to RGB, whose luma and chroma IDCTs come out the same size
 * ({@code jdmaster.c:59-84}). At the usual block size of 8 the 2h2v and 2h1v chroma is upsampled by a
 * 16-point IDCT instead ({@code jdmaster.c:123-142}), so no file the JDK writer produces gets there. A
 * block size of 9 to 16 ({@code jdinput.c:243-333}, IJG's SmartScale) decoded at 1/1 does, and it needs
 * no encoder: at a block size of 8 or more the entropy data keeps its 64-coefficient layout, so only
 * the headers differ from an 8x8 file. Every member is therefore a JPEG the JDK writer produced, with
 * <ul>
 * <li>SOF0 turned into SOF1 and the {@code Se} of the SOS set to N*N-1, which gives block size N;</li>
 * <li>for BG_YCC, the second and third component ids turned into 0x22 and 0x23 in the SOF and in every
 *     SOS ({@code jdapimin.c:136-139});</li>
 * <li>for the progressive member, the SOF2 kept and a pseudo-SOS {@code FF DA 00 06 00 00 Se 00}, an SOS
 *     with no component, inserted before the first scan ({@code jdmarker.c:339-344});</li>
 * <li>the SOF size set so that the entropy data still describes the whole image: the MCU count stays
 *     the source's, and for the progressive member, whose AC scans are not interleaved and count the
 *     blocks of their one component, every component's block count stays too
 *     ({@link #requireSameEntropyLayout}). A size that breaks this decodes with an "extraneous bytes"
 *     warning, which {@code JpegWarningOrderTest} fails.</li>
 * </ul>
 * Two members are not decodable images but inputs an image URL can supply as well: the 8x8 SOF1 file cut
 * right after the {@code Ss} byte of its SOS, whose {@code Se} the decoder then reads as 0xFF from the
 * EOI that {@code IioDecoder.fillInputBuffer} supplies at the end of the stream (255 is 16*16-1, block size 16),
 * and two members cut inside their entropy data. Those three, and only those, may warn.
 * <p>
 * One member carries an Adobe APP14 of transform 0 between its entropy data and its EOI. Read before the
 * first SOS, that marker would make the decoder leave a YCbCr frame {@code JCS_UNKNOWN}
 * ({@code IioDecoder.fixColorSpaces}) and so never merge; read after it, it comes too late, because libjpeg fixes
 * the colour space in {@code jpeg_read_header} ({@code jdapimin.c:118-160}). It is there so that a
 * prediction which took every marker of the file into account would fail.
 */
final class JpegSmartScaleCorpus {

    /**
     * What a member is there to exercise. {@code JpegMergedPathPredictionTest} derives it again from the
     * bytes rather than trusting this.
     */
    enum Shape {
        SOF1_2H2V,
        SOF1_2H1V,
        BG_YCC_2H2V,
        BG_YCC_2H1V,
        SOF2_PSEUDO_SOS_2H2V,
        ONE_PIXEL_WIDE_2H2V,
        ONE_PIXEL_HIGH_2H2V,
        ONE_PIXEL_WIDE_2H1V,
        ONE_PIXEL_HIGH_2H1V,
        CUT_SOF1,
        TRUNCATED_2H2V,
        TRUNCATED_2H1V,
        TRAILING_ADOBE0_SOF1_2H2V;

        boolean mayWarn() {
            return this == CUT_SOF1 || this == TRUNCATED_2H2V || this == TRUNCATED_2H1V;
        }
    }

    /** One member: its file name, shape, block size and the size its SOF declares. */
    record Member(String name, Shape shape, int blockSize, int width, int height) {
    }

    /**
     * Every member, in the order the generator appends them to the corpus. The SOF1 members cover
     * every block size from 9 to 16 in both samplings, with each sampling getting each combination of
     * odd and even width and height twice; every size has a partial last MCU in at least one direction
     * except where a whole one is the point (40 wide, 44 high, 48 wide). The members from
     * {@link #APPENDED} on were added after the coverage members of {@link JpegCoverageCorpus}, and the
     * generator appends them after those, so that every earlier member keeps its place in the corpus.
     */
    static final List<Member> MEMBERS = List.of(
            member(Shape.SOF1_2H2V, 9, 35, 33),
            member(Shape.SOF1_2H2V, 10, 40, 38),
            member(Shape.SOF1_2H2V, 11, 41, 44),
            member(Shape.SOF1_2H2V, 12, 46, 47),
            member(Shape.SOF1_2H2V, 13, 27, 29),
            member(Shape.SOF1_2H2V, 14, 30, 56),
            member(Shape.SOF1_2H2V, 15, 59, 32),
            member(Shape.SOF1_2H2V, 16, 64, 63),
            member(Shape.SOF1_2H1V, 9, 35, 17),
            member(Shape.SOF1_2H1V, 10, 40, 20),
            member(Shape.SOF1_2H1V, 11, 23, 22),
            member(Shape.SOF1_2H1V, 12, 48, 13),
            member(Shape.SOF1_2H1V, 13, 51, 25),
            member(Shape.SOF1_2H1V, 14, 54, 28),
            member(Shape.SOF1_2H1V, 15, 31, 30),
            member(Shape.SOF1_2H1V, 16, 62, 31),
            member(Shape.BG_YCC_2H2V, 10, 37, 35),
            member(Shape.BG_YCC_2H1V, 13, 49, 23),
            member(Shape.SOF2_PSEUDO_SOS_2H2V, 11, 43, 37),
            member(Shape.SOF2_PSEUDO_SOS_2H2V, 16, 64, 50),
            member(Shape.ONE_PIXEL_WIDE_2H2V, 12, 1, 23),
            member(Shape.ONE_PIXEL_HIGH_2H2V, 12, 23, 1),
            member(Shape.ONE_PIXEL_WIDE_2H1V, 12, 1, 11),
            member(Shape.ONE_PIXEL_HIGH_2H1V, 12, 21, 1),
            member(Shape.CUT_SOF1, 16, 8, 8),
            member(Shape.TRUNCATED_2H2V, 10, 40, 38),
            member(Shape.TRUNCATED_2H1V, 14, 54, 28),
            member(Shape.TRAILING_ADOBE0_SOF1_2H2V, 12, 46, 47));

    /** The index in {@link #MEMBERS} of the first member the corpus holds after the coverage members. */
    static final int APPENDED = 27;

    /** The scale denominators every corpus member is decoded at besides 1/1, where its size allows. */
    static final List<Integer> DENOMINATORS = List.of(2, 4, 8);

    private static final int SOF0 = 0xC0;
    private static final int SOF1 = 0xC1;
    private static final int SOF2 = 0xC2;
    private static final int SOS = 0xDA;
    private static final int EOI = 0xD9;
    private static final int APP0 = 0xE0;
    private static final int APP14 = 0xEE;
    private static final int LSE = 0xF8;

    private JpegSmartScaleCorpus() {
    }

    private static Member member(Shape shape, int blockSize, int width, int height) {
        String prefix = switch (shape) {
            case SOF1_2H2V, ONE_PIXEL_WIDE_2H2V, ONE_PIXEL_HIGH_2H2V -> "sof1-2h2v";
            case SOF1_2H1V, ONE_PIXEL_WIDE_2H1V, ONE_PIXEL_HIGH_2H1V -> "sof1-2h1v";
            case BG_YCC_2H2V -> "bgycc-2h2v";
            case BG_YCC_2H1V -> "bgycc-2h1v";
            case SOF2_PSEUDO_SOS_2H2V -> "sof2-pseudo-sos-2h2v";
            case CUT_SOF1 -> "cut-after-ss-sof1";
            case TRUNCATED_2H2V -> "truncated-sof1-2h2v";
            case TRUNCATED_2H1V -> "truncated-sof1-2h1v";
            case TRAILING_ADOBE0_SOF1_2H2V -> "trailing-adobe0-sof1-2h2v";
        };
        return new Member(String.format("%s-b%02d-%dx%d.jpg", prefix, blockSize, width, height), shape,
                blockSize, width, height);
    }

    /** The member called {@code name}, or {@code null} for every other corpus member. */
    static Member member(String name) {
        for (Member member : MEMBERS) {
            if (member.name().equals(name)) {
                return member;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------
    // Generation
    // ---------------------------------------------------------------------------------------------

    /**
     * Builds every member from JPEGs the JDK writer produces, in {@link #MEMBERS} order.
     *
     * @throws IllegalStateException if a member's size would change the amount of entropy data its
     *         source holds, or the writer did not produce the sampling a source needs
     */
    static Map<String, byte[]> build() {
        // Sequential 2h2v and 2h1v sources of two by two MCUs, a progressive 2h2v source of two by two
        // MCUs (four by four luma blocks), one-MCU sources for the 1-pixel members and an 8x8 file to cut.
        byte[] sequential2h2v = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(32, 32), JpegTestSupport.QUALITY, false), 2, 2);
        byte[] sequential2h1v = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(32, 16), JpegTestSupport.QUALITY, 2, 1), 2, 1);
        byte[] progressive2h2v = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(32, 32), JpegTestSupport.QUALITY, true), 2, 2);
        byte[] oneMcu2h2v = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(16, 16), JpegTestSupport.QUALITY, false), 2, 2);
        byte[] oneMcu2h1v = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(16, 8), JpegTestSupport.QUALITY, 2, 1), 2, 1);
        byte[] eightByEight = requireSampling(JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(8, 8), JpegTestSupport.QUALITY, false), 2, 2);

        Map<String, byte[]> files = new LinkedHashMap<>();
        for (Member member : MEMBERS) {
            byte[] jpeg = switch (member.shape()) {
                case SOF1_2H2V -> smartScale(sequential2h2v, member, false);
                case SOF1_2H1V -> smartScale(sequential2h1v, member, false);
                case BG_YCC_2H2V -> smartScale(sequential2h2v, member, true);
                case BG_YCC_2H1V -> smartScale(sequential2h1v, member, true);
                case SOF2_PSEUDO_SOS_2H2V -> pseudoSos(progressive2h2v, member);
                case ONE_PIXEL_WIDE_2H2V, ONE_PIXEL_HIGH_2H2V -> smartScale(oneMcu2h2v, member, false);
                case ONE_PIXEL_WIDE_2H1V, ONE_PIXEL_HIGH_2H1V -> smartScale(oneMcu2h1v, member, false);
                case CUT_SOF1 -> cutAfterSs(eightByEight);
                case TRUNCATED_2H2V -> truncateEntropyData(smartScale(sequential2h2v, member, false));
                case TRUNCATED_2H1V -> truncateEntropyData(smartScale(sequential2h1v, member, false));
                case TRAILING_ADOBE0_SOF1_2H2V -> adobeBeforeEoi(smartScale(sequential2h2v, member, false));
            };
            files.put(member.name(), jpeg);
        }
        return files;
    }

    /** SOF0 to SOF1, the member's size, {@code Se} = N*N-1 and, for BG_YCC, component ids 1, 0x22, 0x23. */
    private static byte[] smartScale(byte[] source, Member member, boolean bigGamut) {
        return smartScale(source, member.name(), member.blockSize(), member.width(), member.height(), bigGamut);
    }

    /** {@link #smartScale(byte[], Member, boolean)} for a member of another corpus class. */
    static byte[] smartScale(byte[] source, String name, int blockSize, int width, int height, boolean bigGamut) {
        Header header = parse(source);
        if (header.frame().marker() != SOF0 || header.scans().size() != 1) {
            throw new IllegalStateException("expected a single-scan SOF0 source, got marker 0x"
                    + Integer.toHexString(header.frame().marker()) + " with " + header.scans().size()
                    + " scans");
        }
        requireSameEntropyLayout(header, name, blockSize, width, height, false);
        byte[] jpeg = source.clone();
        jpeg[header.frame().offset() + 1] = (byte) SOF1;
        setSize(jpeg, header.frame(), width, height);
        jpeg[header.scans().get(0).seOffset()] = (byte) (blockSize * blockSize - 1);
        if (bigGamut) {
            renameComponents(jpeg, header, new int[] {0x01, 0x22, 0x23});
        }
        return jpeg;
    }

    /** The member's size and a pseudo-SOS before the first scan; the frame stays SOF2. */
    private static byte[] pseudoSos(byte[] source, Member member) {
        Header header = parse(source);
        if (header.frame().marker() != SOF2) {
            throw new IllegalStateException("expected a progressive source, got marker 0x"
                    + Integer.toHexString(header.frame().marker()));
        }
        requireSameEntropyLayout(header, member, true);
        byte[] jpeg = source.clone();
        setSize(jpeg, header.frame(), member.width(), member.height());
        byte[] pseudo = {(byte) 0xFF, (byte) SOS, 0x00, 0x06, 0x00, 0x00,
                (byte) (member.blockSize() * member.blockSize() - 1), 0x00};
        int at = header.scans().get(0).offset();
        byte[] out = new byte[jpeg.length + pseudo.length];
        System.arraycopy(jpeg, 0, out, 0, at);
        System.arraycopy(pseudo, 0, out, at, pseudo.length);
        System.arraycopy(jpeg, at, out, at + pseudo.length, jpeg.length - at);
        return out;
    }

    /** SOF0 to SOF1, then the stream cut right after the {@code Ss} byte of its SOS. */
    private static byte[] cutAfterSs(byte[] source) {
        Header header = parse(source);
        byte[] jpeg = JpegTestSupport.truncate(source, header.scans().get(0).seOffset());
        jpeg[header.frame().offset() + 1] = (byte) SOF1;
        return jpeg;
    }

    /** Keeps the first half of the entropy data, so the decode runs out of data inside the image. */
    private static byte[] truncateEntropyData(byte[] jpeg) {
        Header header = parse(jpeg);
        Scan scan = header.scans().get(0);
        return JpegTestSupport.truncate(jpeg, scan.headerEnd() + (scan.entropyEnd() - scan.headerEnd()) / 2);
    }

    /** An Adobe APP14 of transform 0 between the entropy data of the one scan and the EOI. */
    private static byte[] adobeBeforeEoi(byte[] jpeg) {
        Header header = parse(jpeg);
        int at = header.scans().get(0).entropyEnd();
        if (header.scans().size() != 1 || !header.endsWithEoi() || at != jpeg.length - 2) {
            throw new IllegalStateException("expected one scan followed directly by the EOI");
        }
        byte[] adobe = JpegTestSupport.adobeSegment(0);
        byte[] out = new byte[jpeg.length + adobe.length];
        System.arraycopy(jpeg, 0, out, 0, at);
        System.arraycopy(adobe, 0, out, at, adobe.length);
        System.arraycopy(jpeg, at, out, at + adobe.length, jpeg.length - at);
        return out;
    }

    private static byte[] requireSampling(byte[] jpeg, int lumaH, int lumaV) {
        List<Component> components = parse(jpeg).frame().components();
        if (components.size() != 3 || components.get(0).h() != lumaH || components.get(0).v() != lumaV
                || components.get(1).h() != 1 || components.get(1).v() != 1
                || components.get(2).h() != 1 || components.get(2).v() != 1) {
            throw new IllegalStateException("the JDK writer did not produce " + lumaH + "h" + lumaV
                    + "v sampling: " + components);
        }
        return jpeg;
    }

    /**
     * The entropy data of the source still describes the member: the same MCU count and, where a scan
     * is not interleaved ({@code progressive}), the same block count for every component
     * ({@code jdinput.c:350-355}, {@code :394-401}).
     */
    static void requireSameEntropyLayout(Header source, Member member, boolean progressive) {
        requireSameEntropyLayout(source, member.name(), member.blockSize(), member.width(), member.height(),
                progressive);
    }

    static void requireSameEntropyLayout(Header source, String name, int blockSize, int width, int height,
            boolean progressive) {
        Frame frame = source.frame();
        int maxH = frame.maxH();
        int maxV = frame.maxV();
        List<String> problems = new ArrayList<>();
        check(problems, "MCU columns", ceilDiv(frame.width(), maxH * 8), ceilDiv(width, maxH * blockSize));
        check(problems, "MCU rows", ceilDiv(frame.height(), maxV * 8), ceilDiv(height, maxV * blockSize));
        if (progressive) {
            for (Component component : frame.components()) {
                check(problems, "component " + component.id() + " block columns",
                        ceilDiv(frame.width() * component.h(), maxH * 8),
                        ceilDiv(width * component.h(), maxH * blockSize));
                check(problems, "component " + component.id() + " block rows",
                        ceilDiv(frame.height() * component.v(), maxV * 8),
                        ceilDiv(height * component.v(), maxV * blockSize));
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException(name + " does not fit the entropy data of its "
                    + frame.width() + "x" + frame.height() + " source: " + problems);
        }
    }

    private static void check(List<String> problems, String what, int source, int member) {
        if (source != member) {
            problems.add(what + " " + member + " instead of " + source);
        }
    }

    static int ceilDiv(int dividend, int divisor) {
        return (dividend + divisor - 1) / divisor;
    }

    static void setSize(byte[] jpeg, Frame frame, int width, int height) {
        int at = frame.offset() + 5;
        jpeg[at] = (byte) (height >> 8);
        jpeg[at + 1] = (byte) height;
        jpeg[at + 2] = (byte) (width >> 8);
        jpeg[at + 3] = (byte) width;
    }

    /** The component ids of the frame of {@code jpeg} set to {@code ids}, in the SOF and in every SOS. */
    static void renameComponents(byte[] jpeg, Header header, int[] ids) {
        List<Component> components = header.frame().components();
        Map<Integer, Integer> renamed = new LinkedHashMap<>();
        for (int i = 0; i < components.size(); i++) {
            renamed.put(components.get(i).id(), ids[i]);
            jpeg[components.get(i).offset()] = (byte) ids[i];
        }
        for (Scan scan : header.scans()) {
            for (int i = 0; i < scan.componentIds().size(); i++) {
                jpeg[scan.offset() + 5 + 2 * i] = (byte) renamed.get(scan.componentIds().get(i)).intValue();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Header reading
    // ---------------------------------------------------------------------------------------------

    record Component(int id, int h, int v, int offset) {
    }

    /** A SOFn segment; {@code offset} is that of its {@code FF}. */
    record Frame(int marker, int offset, int width, int height, List<Component> components) {

        int maxH() {
            return components.stream().mapToInt(Component::h).max().orElse(1);
        }

        int maxV() {
            return components.stream().mapToInt(Component::v).max().orElse(1);
        }
    }

    /**
     * An SOS segment; {@code offset} is that of its {@code FF}, {@code headerEnd} the first byte of its
     * entropy data and {@code entropyEnd} the first byte after it.
     */
    record Scan(int offset, List<Integer> componentIds, int ss, int se, int ah, int al, int headerEnd,
            int entropyEnd) {

        int seOffset() {
            return offset + 6 + 2 * componentIds.size();
        }
    }

    /**
     * What the decoder learns from the markers: the frame, every scan, the JFIF and Adobe markers that
     * decide the colour space and whether an LSE marker set a colour transform, all three as far as they
     * come before the first SOS, where {@code jpeg_read_header} fixes the colour space; the transform of an
     * Adobe marker after the first SOS, or -1; and whether the stream ends with its own EOI.
     */
    record Header(Frame frame, List<Scan> scans, boolean jfif, int adobeTransform, boolean lse,
            int lateAdobeTransform, boolean endsWithEoi) {
    }

    /**
     * Reads the marker chain the way the decoder sees it. Past the end of the stream it reads the
     * {@code FF D9} pairs that {@code IioDecoder.fillInputBuffer} supplies there,
     * so a header cut short is read with the values the decoder really gets.
     */
    static Header parse(byte[] jpeg) {
        if (at(jpeg, 0) != 0xFF || at(jpeg, 1) != 0xD8 || jpeg.length < 4) {
            throw new IllegalArgumentException("not a JPEG stream: no SOI");
        }
        Frame frame = null;
        List<Scan> scans = new ArrayList<>();
        boolean jfif = false;
        int adobeTransform = -1;
        boolean lse = false;
        int lateAdobeTransform = -1;
        boolean endsWithEoi = false;
        int i = 2;
        while (i < jpeg.length) {
            if (at(jpeg, i) != 0xFF) {
                // A segment whose length field is wrong: next_marker skips to the next FF, as here.
                i++;
                continue;
            }
            int marker = at(jpeg, i + 1);
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker == EOI) {
                endsWithEoi = i + 2 == jpeg.length;
                break;
            }
            if (marker == 0x01 || marker == 0xD8 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker < SOF0 && !scans.isEmpty()) {
                // No segment: the decoder resynchronises past such a code in entropy-coded data.
                break;
            }
            int length = (at(jpeg, i + 2) << 8) | at(jpeg, i + 3);
            if (isSof(marker)) {
                frame = frame(jpeg, marker, i);
            } else if (marker == SOS) {
                Scan scan = scan(jpeg, i, length);
                scans.add(scan);
                i = scan.entropyEnd();
                continue;
            } else if (marker == APP14 && length >= 14 && startsWith(jpeg, i + 4, "Adobe")) {
                if (scans.isEmpty()) {
                    adobeTransform = at(jpeg, i + 15);
                } else {
                    lateAdobeTransform = at(jpeg, i + 15);
                }
            } else if (marker == APP0 && startsWith(jpeg, i + 4, "JFIF\0") && scans.isEmpty()) {
                jfif = true;
            } else if (marker == LSE && scans.isEmpty()) {
                lse = true;
            }
            i += 2 + length;
        }
        if (frame == null || scans.isEmpty()) {
            throw new IllegalArgumentException("no SOF or no SOS in this stream");
        }
        return new Header(frame, List.copyOf(scans), jfif, adobeTransform, lse, lateAdobeTransform, endsWithEoi);
    }

    private static boolean isSof(int marker) {
        return marker >= SOF0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static Frame frame(byte[] jpeg, int marker, int offset) {
        int height = (at(jpeg, offset + 5) << 8) | at(jpeg, offset + 6);
        int width = (at(jpeg, offset + 7) << 8) | at(jpeg, offset + 8);
        int count = at(jpeg, offset + 9);
        List<Component> components = new ArrayList<>();
        for (int c = 0; c < count; c++) {
            int at = offset + 10 + 3 * c;
            int sampling = at(jpeg, at + 1);
            components.add(new Component(at(jpeg, at), sampling >> 4, sampling & 15, at));
        }
        return new Frame(marker, offset, width, height, List.copyOf(components));
    }

    private static Scan scan(byte[] jpeg, int offset, int length) {
        int count = at(jpeg, offset + 4);
        List<Integer> ids = new ArrayList<>();
        for (int c = 0; c < count; c++) {
            ids.add(at(jpeg, offset + 5 + 2 * c));
        }
        int params = offset + 5 + 2 * count;
        int headerEnd = offset + 2 + length;
        int end = headerEnd;
        while (end < jpeg.length) {
            if ((jpeg[end] & 0xFF) == 0xFF && end + 1 < jpeg.length) {
                int next = jpeg[end + 1] & 0xFF;
                if (next == 0x00 || (next >= 0xD0 && next <= 0xD7)) {
                    end += 2;
                    continue;
                }
                if (next != 0xFF) {
                    break;
                }
            }
            end++;
        }
        int ahAl = at(jpeg, params + 2);
        return new Scan(offset, List.copyOf(ids), at(jpeg, params), at(jpeg, params + 1), ahAl >> 4, ahAl & 15,
                headerEnd, end);
    }

    /** The byte at {@code index}, or past the end the {@code FF D9} pairs the source manager supplies. */
    private static int at(byte[] jpeg, int index) {
        if (index < jpeg.length) {
            return jpeg[index] & 0xFF;
        }
        return (index - jpeg.length) % 2 == 0 ? 0xFF : EOI;
    }

    private static boolean startsWith(byte[] jpeg, int offset, String text) {
        for (int i = 0; i < text.length(); i++) {
            if (at(jpeg, offset + i) != text.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
