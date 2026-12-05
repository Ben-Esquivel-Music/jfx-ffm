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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegDecodePrediction.ComponentPrediction;
import test.com.sun.javafx.iio.JpegDecodePrediction.Prediction;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Header;
import test.com.sun.javafx.iio.JpegTestSupport.Variant;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Predicts the IDCT that every component of every corpus decode selects, and asserts that the corpus
 * selects each of the 32 IDCTs of {@code jidctint.c} at least once.
 * <p>
 * {@code jddctmgr.c} picks the IDCT of a component by its {@code DCT_h_scaled_size} and
 * {@code DCT_v_scaled_size}. Only the 8x8 one runs for a JPEG the JDK writer produces at 1/1, so a kernel
 * no member reaches could be ported wrongly and every golden would still pass. The sizes cannot be seen
 * through the loader, so they are predicted from the headers with libjpeg's rules
 * ({@link JpegDecodePrediction}). The prediction was confirmed once by an instrumented build of the
 * library; the golden file's {@code capture.kernelConfirmation} names that run. Every prediction is
 * printed in the format of that instrumentation's trace, so a later run can be compared line by line.
 */
public class JpegKernelPredictionTest {

    /**
     * The IDCTs of {@code jidctint.c}, width by height as {@code jddctmgr.c:90-200} selects them: the 8x8
     * one ({@code jpeg_idct_islow}), the other squares, then those twice as wide and twice as high.
     */
    static final List<String> KERNELS = List.of(
            "8x8", "7x7", "6x6", "5x5", "4x4", "3x3", "2x2", "1x1",
            "9x9", "10x10", "11x11", "12x12", "13x13", "14x14", "15x15", "16x16",
            "16x8", "14x7", "12x6", "10x5", "8x4", "6x3", "4x2", "2x1",
            "8x16", "7x14", "6x12", "5x10", "4x8", "3x6", "2x4", "1x2");

    private static JpegGoldens goldens;
    private static Map<String, byte[]> corpus;

    @BeforeAll
    static void loadCorpus() {
        goldens = JpegGoldens.load();
        corpus = JpegTestSupport.assembleCorpus(JpegGoldens.splitList(goldens.require("images")),
                JpegTestSupport::requireResource);
    }

    /**
     * Every decode of the corpus that produces pixels selects one of the 32 IDCTs for each of its
     * components, and together they select all 32. The first decode to select each one is printed as
     * its witness.
     */
    @Test
    void everyKernelOfJidctintIsSelectedByADecodeOfTheCorpus() {
        Map<String, String> witnesses = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        int predicted = 0;
        for (Map.Entry<String, byte[]> entry : corpus.entrySet()) {
            String name = entry.getKey();
            for (Variant variant : JpegTestSupport.variantsFor(name)) {
                String outcome = goldens.get("decode." + name + "." + variant.name() + ".outcome");
                Prediction prediction = predict(entry.getValue(), variant);
                if (prediction == null) {
                    continue;
                }
                System.out.println("predicted " + ("ok".equals(outcome) ? "ok" : "failing") + ": " + name + " "
                        + variant.name() + ": " + prediction.trace());
                if (!"ok".equals(outcome)) {
                    continue;
                }
                predicted++;
                for (ComponentPrediction component : prediction.components()) {
                    String kernel = component.kernel();
                    if (!KERNELS.contains(kernel)) {
                        problems.add(name + " at " + variant.name() + " gives component " + component.id()
                                + " a " + kernel + " IDCT, which jidctint.c does not have: " + prediction.trace());
                    }
                    witnesses.putIfAbsent(kernel, name + " at " + variant.name() + ", component " + component.id());
                }
            }
        }
        System.out.println("predicted " + predicted + " decodes that produce pixels");
        for (String kernel : KERNELS) {
            System.out.println("kernel " + kernel + ": " + witnesses.getOrDefault(kernel, "NOT SELECTED"));
        }
        List<String> missing = new ArrayList<>(KERNELS);
        missing.removeAll(witnesses.keySet());
        if (!missing.isEmpty()) {
            problems.add("no decode of the corpus selects the IDCTs " + missing);
        }
        if (!problems.isEmpty()) {
            fail("the corpus does not select every IDCT of jidctint.c:\n  " + String.join("\n  ", problems));
        }
    }

    /**
     * The prediction for one decode, or {@code null} when the member's headers give the decoder nothing
     * to start from (no frame, no scan, or an {@code Se} that is no block size).
     */
    private static Prediction predict(byte[] jpeg, Variant variant) {
        Header header;
        try {
            header = JpegSmartScaleCorpus.parse(jpeg);
            JpegDecodePrediction.blockSize(header);
        } catch (IllegalArgumentException | AssertionError unreadable) {
            return null;
        }
        int[] request = ImageTools.computeDimensions(header.frame().width(), header.frame().height(),
                (int) variant.width(), (int) variant.height(), variant.preserveAspectRatio());
        return JpegDecodePrediction.predict(header, request[0], request[1]);
    }
}
