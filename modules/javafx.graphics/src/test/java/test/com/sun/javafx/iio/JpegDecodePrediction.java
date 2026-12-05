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
import java.util.List;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Component;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Frame;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Header;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Scan;

/**
 * What libjpeg decides in {@code jpeg_start_decompress} for a corpus member and a requested size,
 * computed from the member's SOF and SOS headers: the block size, the scale, the output size, the IDCT
 * size of every component and whether the merged upsampler runs. The loader shows none of
 * it, so the tests that need it predict it with libjpeg's own rules:
 * <ul>
 * <li>the block size, {@code jdinput.c:243-333}: 8 for SOF0 and for an SOF2 whose first SOS names a
 *     component, otherwise N for an {@code Se} of N*N-1;</li>
 * <li>the scale, {@code IioDecoder.startDecompression}: the larger of the two requested ratios, as a {@code float},
 *     against 1/2, 1/4 and 1/8;</li>
 * <li>the smallest IDCT size and the output size, {@code jdinput.c:57-190}; each component's IDCT size,
 *     doubled while that upsamples it, then limited to a ratio of 2, {@code jdmaster.c:123-148};</li>
 * <li>the merge test, {@code jdmaster.c:59-84}, with the colour space {@code jdapimin.c:118-160} guesses
 *     from the markers before the first SOS and {@code IioDecoder.fixColorSpaces} corrects.</li>
 * </ul>
 * {@link Prediction#trace()} is the line a scratch build of the library instrumented after
 * {@code jpeg_start_decompress} writes for the same decode, so the two can be compared line by line.
 */
final class JpegDecodePrediction {

    private static final int JCS_UNKNOWN = 0;
    private static final int JCS_GRAYSCALE = 1;
    private static final int JCS_RGB = 2;
    private static final int JCS_YCBCR = 3;
    private static final int JCS_BG_RGB = 6;
    private static final int JCS_BG_YCC = 7;

    /** {@code DCTSIZE}: fancy upsampling is on, so a component's IDCT is doubled while it stays at most 8. */
    private static final int DCT_SIZE = 8;

    private JpegDecodePrediction() {
    }

    /** One component: its id, sampling factors and IDCT size ({@code DCT_h_scaled_size} by {@code _v_}). */
    record ComponentPrediction(int id, int h, int v, int dctH, int dctV) {

        /** The IDCT of {@code jidctint.c} this component selects, named as there: width by height. */
        String kernel() {
            return dctH + "x" + dctV;
        }
    }

    record Prediction(int width, int height, int blockSize, int scaleDenominator, int outWidth,
            int outHeight, boolean merged, List<ComponentPrediction> components) {

        /** The line of the instrumented library for this decode. */
        String trace() {
            StringBuilder line = new StringBuilder();
            line.append("image ").append(width).append('x').append(height).append(" block_size=").append(blockSize)
                    .append(" scale=1/").append(scaleDenominator).append(" out=").append(outWidth).append('x')
                    .append(outHeight).append(" merged=").append(merged ? 1 : 0).append(" comps=");
            for (int i = 0; i < components.size(); i++) {
                ComponentPrediction component = components.get(i);
                line.append(i == 0 ? "" : ",").append(component.id()).append(':').append(component.h()).append('x')
                        .append(component.v()).append(':').append(component.kernel());
            }
            return line.toString();
        }
    }

    static Prediction predict(Header header, int destWidth, int destHeight) {
        Frame frame = header.frame();
        int blockSize = blockSize(header);
        float xScale = (float) destWidth / (float) frame.width();
        float yScale = (float) destHeight / (float) frame.height();
        float maxScale = xScale > yScale ? xScale : yScale;
        int denominator = maxScale > 0.5f ? 1 : maxScale > 0.25f ? 2 : maxScale > 0.125f ? 4 : 8;

        int scaled = 1;
        while (scaled < 16 && blockSize > denominator * scaled) {
            scaled++;
        }
        int outWidth = (int) ceilDiv((long) frame.width() * scaled, blockSize);
        int outHeight = (int) ceilDiv((long) frame.height() * scaled, blockSize);

        List<ComponentPrediction> components = new ArrayList<>();
        boolean sameIdctSize = true;
        for (Component component : frame.components()) {
            int h = scaled * expansion(scaled, frame.maxH(), component.h());
            int v = scaled * expansion(scaled, frame.maxV(), component.v());
            if (h > v * 2) {
                h = v * 2;
            } else if (v > h * 2) {
                v = h * 2;
            }
            components.add(new ComponentPrediction(component.id(), component.h(), component.v(), h, v));
            sameIdctSize &= h == scaled && v == scaled;
        }
        List<Component> sampling = frame.components();
        int colorSpace = jpegColorSpace(header);
        boolean merged = !header.lse()
                && (colorSpace == JCS_YCBCR || colorSpace == JCS_BG_YCC)
                && sampling.size() == 3
                && sampling.get(0).h() == 2 && sampling.get(1).h() == 1 && sampling.get(2).h() == 1
                && sampling.get(0).v() <= 2 && sampling.get(1).v() == 1 && sampling.get(2).v() == 1
                && sameIdctSize;
        return new Prediction(frame.width(), frame.height(), blockSize, denominator, outWidth, outHeight,
                merged, List.copyOf(components));
    }

    /**
     * How many times {@code jdmaster.c:123-142} doubles a component's IDCT size to upsample it there:
     * while the size stays at most 8 ({@code DCTSIZE}, fancy upsampling being on) and the component is
     * sampled at most half as densely again.
     */
    private static int expansion(int scaled, int maxFactor, int factor) {
        int expansion = 1;
        while (scaled * expansion <= DCT_SIZE && maxFactor % (factor * expansion * 2) == 0) {
            expansion *= 2;
        }
        return expansion;
    }

    static int blockSize(Header header) {
        int marker = header.frame().marker();
        Scan first = header.scans().get(0);
        if (marker == 0xC0 || (marker == 0xC2 && !first.componentIds().isEmpty())) {
            return 8;
        }
        for (int n = 1; n <= 16; n++) {
            if (first.se() == n * n - 1) {
                return n;
            }
        }
        throw new AssertionError("Se " + first.se() + " gives no block size, so the decode fails");
    }

    /**
     * {@code jpeg_color_space} as the decoder leaves it for a member of one or three components:
     * libjpeg's guess from the component ids and the markers before the first SOS, which is all
     * {@code jpeg_read_header} has read when it guesses ({@code jdapimin.c:118-160}), then the Adobe
     * override of {@code IioDecoder.fixColorSpaces}.
     */
    static int jpegColorSpace(Header header) {
        List<Component> components = header.frame().components();
        if (components.size() == 1) {
            return JCS_GRAYSCALE;
        }
        if (components.size() != 3) {
            return JCS_UNKNOWN;
        }
        String ids = components.get(0).id() + "," + components.get(1).id() + "," + components.get(2).id();
        int guess = switch (ids) {
            case "1,2,3" -> JCS_YCBCR;
            case "1,34,35" -> JCS_BG_YCC;
            case "82,71,66" -> JCS_RGB;
            case "114,103,98" -> JCS_BG_RGB;
            default -> header.jfif() || header.adobeTransform() != 0 ? JCS_YCBCR : JCS_RGB;
        };
        if (guess == JCS_YCBCR && header.adobeTransform() >= 0 && header.adobeTransform() != 1) {
            return JCS_UNKNOWN;
        }
        return guess;
    }

    static boolean isYcc(Header header) {
        return jpegColorSpace(header) == JCS_YCBCR;
    }

    static boolean isBigGamutYcc(Header header) {
        return jpegColorSpace(header) == JCS_BG_YCC;
    }

    private static long ceilDiv(long dividend, long divisor) {
        return (dividend + divisor - 1) / divisor;
    }
}
