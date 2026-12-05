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

import com.sun.javafx.iio.common.ImageTools;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegDecodePrediction.Prediction;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Component;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Frame;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Header;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Member;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Scan;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Shape;
import test.com.sun.javafx.iio.JpegTestSupport.Variant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Predicts, from the SOF and SOS headers of every corpus member and the size each variant requests,
 * which decodes take libjpeg's merged upsampler ({@code jdmerge.c}), and asserts that the corpus holds
 * every shape that path needs.
 * <p>
 * The loader does not show the path a decode took, and both paths produce pixels, so a
 * member that silently stopped reaching {@code jdmerge.c} would still pass every golden. The rule
 * applied here is libjpeg's own, as {@link JpegDecodePrediction} states it.
 * The prediction was confirmed once by an instrumented build of the library; the golden file's
 * {@code capture.mergedPathConfirmation} names that run. Each prediction is printed in the format of
 * that instrumentation's trace, so a later run can be compared line by line.
 */
public class JpegMergedPathPredictionTest {

    private static JpegGoldens goldens;
    private static Map<String, byte[]> corpus;

    @BeforeAll
    static void loadCorpus() {
        goldens = JpegGoldens.load();
        corpus = JpegTestSupport.assembleCorpus(JpegGoldens.splitList(goldens.require("images")),
                JpegTestSupport::requireResource);
    }

    /**
     * Every shape the merged path needs is in the corpus, recognised from the bytes alone: SOF1 YCbCr
     * 2h2v and 2h1v at each block size from 9 to 16 with odd and even widths and heights, BG_YCC in
     * both samplings, SOF2 with a pseudo-SOS, the 1-pixel-wide and 1-pixel-high members, the cut SOF1
     * member, the two truncated ones and the one with an Adobe marker after its scan. What a member's
     * bytes say must also be what {@link JpegSmartScaleCorpus} meant to build.
     * <p>
     * Not a merged-path shape, but checked here with the other shapes, because nothing else would notice
     * its loss: a member that the decoder keeps as {@code JCS_CMYK}, so that {@code cmyk_rgb_convert} of
     * {@code jdcolor.c} runs. That takes the component ids C, M, Y and K ({@code jdapimin.c:178-179}) and
     * no second and third component sampled more densely than the first ({@code IioDecoder.fixColorSpaces}).
     */
    @Test
    void theCorpusHoldsEveryShapeTheMergedPathNeeds() {
        Set<Shape> shapes = EnumSet.noneOf(Shape.class);
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : corpus.entrySet()) {
            Header header = JpegSmartScaleCorpus.parse(entry.getValue());
            Shape shape = classify(header, entry.getValue().length);
            Member member = JpegSmartScaleCorpus.member(entry.getKey());
            Shape meant = member == null ? null : member.shape();
            if (shape != meant) {
                problems.add(entry.getKey() + " has the headers of " + shape + " but was built as " + meant);
            }
            if (member != null && JpegDecodePrediction.blockSize(header) != member.blockSize()) {
                problems.add(entry.getKey() + " has block size " + JpegDecodePrediction.blockSize(header) + ", not "
                        + member.blockSize());
            }
            if (shape != null) {
                shapes.add(shape);
            }
        }
        for (Member member : JpegSmartScaleCorpus.MEMBERS) {
            if (!corpus.containsKey(member.name())) {
                problems.add(member.name() + " is not in the corpus");
            }
        }
        for (Shape sof1 : List.of(Shape.SOF1_2H2V, Shape.SOF1_2H1V)) {
            Set<Integer> blockSizes = new TreeSet<>();
            Set<String> parities = new TreeSet<>();
            for (Map.Entry<String, byte[]> entry : corpus.entrySet()) {
                Header header = JpegSmartScaleCorpus.parse(entry.getValue());
                if (classify(header, entry.getValue().length) == sof1) {
                    blockSizes.add(JpegDecodePrediction.blockSize(header));
                    parities.add(header.frame().width() % 2 == 0 ? "even width" : "odd width");
                    parities.add(header.frame().height() % 2 == 0 ? "even height" : "odd height");
                }
            }
            if (!blockSizes.equals(new TreeSet<>(List.of(9, 10, 11, 12, 13, 14, 15, 16)))) {
                problems.add(sof1 + " covers block sizes " + blockSizes + " instead of 9 to 16");
            }
            if (parities.size() != 4) {
                problems.add(sof1 + " covers only " + parities);
            }
        }
        Set<Shape> missing = EnumSet.allOf(Shape.class);
        missing.removeAll(shapes);
        if (!missing.isEmpty()) {
            problems.add("no member has the shape " + missing);
        }
        if (corpus.values().stream().map(JpegSmartScaleCorpus::parse).noneMatch(
                JpegMergedPathPredictionTest::isCmykByIds)) {
            problems.add("no member is CMYK by its component ids with its second and third components"
                    + " sampled no more densely than its first");
        }
        if (!problems.isEmpty()) {
            fail("the corpus does not hold the merged-path members it needs:\n  "
                    + String.join("\n  ", problems));
        }
    }

    /**
     * Every merged-path member is predicted to take {@code jdmerge.c} at 1/1 and not at 1/2, 1/4 or 1/8,
     * every variant gets the scale it was built to request, and no other corpus member merges at all.
     * Members that do not decode (their golden outcome is an exception) never reach the path.
     */
    @Test
    void everyDecodeTakesThePredictedPath() {
        List<String> problems = new ArrayList<>();
        int merged = 0;
        int predicted = 0;
        for (Map.Entry<String, byte[]> entry : corpus.entrySet()) {
            String name = entry.getKey();
            Header header = JpegSmartScaleCorpus.parse(entry.getValue());
            Member member = JpegSmartScaleCorpus.member(name);
            for (Variant variant : JpegTestSupport.variantsFor(name)) {
                if (!"ok".equals(goldens.get("decode." + name + "." + variant.name() + ".outcome"))) {
                    continue;
                }
                int[] request = ImageTools.computeDimensions(header.frame().width(), header.frame().height(),
                        (int) variant.width(), (int) variant.height(), variant.preserveAspectRatio());
                Prediction prediction = JpegDecodePrediction.predict(header, request[0], request[1]);
                System.out.println("predicted: " + name + " " + variant.name() + ": " + prediction.trace());
                predicted++;
                if (prediction.merged()) {
                    merged++;
                }
                boolean expectMerged = member != null && variant.equals(JpegTestSupport.FULL);
                if (prediction.merged() != expectMerged) {
                    problems.add(name + " at " + variant.name() + " is predicted "
                            + (prediction.merged() ? "" : "not ") + "to merge: " + prediction.trace());
                }
                int denominator = variant.name().startsWith("scale1of")
                        ? Integer.parseInt(variant.name().substring("scale1of".length())) : 1;
                if (member != null && prediction.scaleDenominator() != denominator) {
                    problems.add(name + " at " + variant.name() + " is decoded at 1/"
                            + prediction.scaleDenominator());
                }
            }
        }
        System.out.println("predicted " + predicted + " decodes, " + merged + " merged");
        assertTrue(merged > 0, "no decode of the corpus is predicted to merge");
        if (!problems.isEmpty()) {
            fail("decodes that do not take the path their member exists for:\n  "
                    + String.join("\n  ", problems));
        }
        assertEquals(JpegSmartScaleCorpus.MEMBERS.size(), merged,
                "every merged-path member must merge exactly once, at 1/1, and nothing else may");
    }

    private static boolean isCmykByIds(Header header) {
        List<Component> components = header.frame().components();
        if (components.size() != 4) {
            return false;
        }
        Component c = components.get(0);
        Component m = components.get(1);
        Component y = components.get(2);
        return c.id() == 'C' && m.id() == 'M' && y.id() == 'Y' && components.get(3).id() == 'K'
                && !(m.h() > c.h() && y.h() > c.h()) && !(m.v() > c.v() && y.v() > c.v());
    }

    /**
     * The merged-path shape a member's bytes describe, or {@code null} for a block size of 8 or less.
     * Cut: the stream ends inside its first SOS. Truncated: it ends after that, without its EOI. Trailing
     * Adobe: an Adobe marker of transform 0 after the first SOS.
     */
    static Shape classify(Header header, int length) {
        int blockSize = JpegDecodePrediction.blockSize(header);
        Frame frame = header.frame();
        if (blockSize <= 8 || frame.components().size() != 3) {
            return null;
        }
        Scan first = header.scans().get(0);
        if (first.headerEnd() > length) {
            return frame.marker() == 0xC1 ? Shape.CUT_SOF1 : null;
        }
        boolean twoByTwo = frame.components().get(0).h() == 2 && frame.components().get(0).v() == 2;
        boolean twoByOne = frame.components().get(0).h() == 2 && frame.components().get(0).v() == 1;
        if (!twoByTwo && !twoByOne) {
            return null;
        }
        boolean ycc = JpegDecodePrediction.isYcc(header);
        if (!header.endsWithEoi()) {
            return frame.marker() == 0xC1 && ycc
                    ? (twoByTwo ? Shape.TRUNCATED_2H2V : Shape.TRUNCATED_2H1V) : null;
        }
        if (frame.width() == 1) {
            return twoByTwo ? Shape.ONE_PIXEL_WIDE_2H2V : Shape.ONE_PIXEL_WIDE_2H1V;
        }
        if (frame.height() == 1) {
            return twoByTwo ? Shape.ONE_PIXEL_HIGH_2H2V : Shape.ONE_PIXEL_HIGH_2H1V;
        }
        if (frame.marker() == 0xC2 && first.componentIds().isEmpty() && twoByTwo && ycc) {
            return Shape.SOF2_PSEUDO_SOS_2H2V;
        }
        if (frame.marker() != 0xC1) {
            return null;
        }
        if (JpegDecodePrediction.isBigGamutYcc(header)) {
            return twoByTwo ? Shape.BG_YCC_2H2V : Shape.BG_YCC_2H1V;
        }
        if (header.lateAdobeTransform() == 0) {
            return ycc && twoByTwo ? Shape.TRAILING_ADOBE0_SOF1_2H2V : null;
        }
        return ycc ? (twoByTwo ? Shape.SOF1_2H2V : Shape.SOF1_2H1V) : null;
    }
}
