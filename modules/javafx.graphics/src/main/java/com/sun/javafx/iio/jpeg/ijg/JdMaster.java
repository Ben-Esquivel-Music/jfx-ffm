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

/*
 * This file is available under and governed by the GNU General Public
 * License version 2 only, as published by the Free Software Foundation.
 * However, the following notice accompanied the original version of this
 * file:
 *
 * jdmaster.c:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 2002-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import java.lang.foreign.Arena;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.DCTSIZE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.MAXJSAMPLE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_CENTER;

/**
 * Port of {@code jdmaster.c} of IJG libjpeg 10: master control of the decompressor. The colour quantizers, the
 * progress monitor and the dummy passes they need are compiled out. The range-limit table of
 * {@code prepare_range_limit_table} depends on no decode parameter, so it is the one static {@link #RANGE_LIMIT}.
 */
final class JdMaster {

    /**
     * {@code sample_range_limit} is {@code RANGE_LIMIT_BASE} into this table: {@code RANGE_CENTER} zeros for
     * negative inputs, then {@code limit[x] = x} for {@code 0..MAXJSAMPLE}, then {@code MAXJSAMPLE} up to
     * {@code MAXJSAMPLE + RANGE_CENTER}. The IDCT kernels index it from {@code RANGE_LIMIT_BASE - RANGE_SUBSET}
     * with a value masked by {@code RANGE_MASK}, which wraps overflowed sums into the zero and saturated runs.
     */
    static final byte[] RANGE_LIMIT = prepareRangeLimitTable();
    static final int RANGE_LIMIT_BASE = RANGE_CENTER;

    /** Number of passes completed. */
    int passNumber;
    boolean usingMergedUpsample;

    /** {@code use_merged_upsample}: whether the merged upsampler and colour converter apply. */
    private static boolean useMergedUpsample(JpegDecompress cinfo) {
        if (cinfo.ccir601Sampling) {
            return false;
        }
        if ((cinfo.jpegColorSpace != JConsts.JCS_YCbCr && cinfo.jpegColorSpace != JConsts.JCS_BG_YCC)
                || cinfo.numComponents != 3
                || cinfo.outColorSpace != JConsts.JCS_RGB
                || cinfo.outColorComponents != JConsts.RGB_PIXELSIZE
                || cinfo.colorTransform != 0) {
            return false;
        }
        JpegComponentInfo[] comp = cinfo.compInfo;
        if (comp[0].hSampFactor != 2
                || comp[1].hSampFactor != 1
                || comp[2].hSampFactor != 1
                || comp[0].vSampFactor > 2
                || comp[1].vSampFactor != 1
                || comp[2].vSampFactor != 1) {
            return false;
        }
        if (comp[0].dctHScaledSize != cinfo.minDctHScaledSize
                || comp[1].dctHScaledSize != cinfo.minDctHScaledSize
                || comp[2].dctHScaledSize != cinfo.minDctHScaledSize
                || comp[0].dctVScaledSize != cinfo.minDctVScaledSize
                || comp[1].dctVScaledSize != cinfo.minDctVScaledSize
                || comp[2].dctVScaledSize != cinfo.minDctVScaledSize) {
            return false;
        }
        return true;
    }

    /**
     * {@code jpeg_calc_output_dimensions}: output size, the DCT scaling of each component and the number of
     * output components.
     */
    static void jpegCalcOutputDimensions(JpegDecompress cinfo) {
        if (cinfo.globalState != JConsts.DSTATE_READY) {
            throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }

        JdInput.jpegCoreOutputDimensions(cinfo);

        // Chroma is scaled up by the IDCT where the sampling ratio is a power of 2, so the upsampler has less to do.
        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            int ssize = 1;
            while (cinfo.minDctHScaledSize * ssize <= DCTSIZE
                    && (cinfo.maxHSampFactor % (compptr.hSampFactor * ssize * 2)) == 0) {
                ssize = ssize * 2;
            }
            compptr.dctHScaledSize = cinfo.minDctHScaledSize * ssize;
            ssize = 1;
            while (cinfo.minDctVScaledSize * ssize <= DCTSIZE
                    && (cinfo.maxVSampFactor % (compptr.vSampFactor * ssize * 2)) == 0) {
                ssize = ssize * 2;
            }
            compptr.dctVScaledSize = cinfo.minDctVScaledSize * ssize;

            if (compptr.dctHScaledSize > compptr.dctVScaledSize * 2) {
                compptr.dctHScaledSize = compptr.dctVScaledSize * 2;
            } else if (compptr.dctVScaledSize > compptr.dctHScaledSize * 2) {
                compptr.dctVScaledSize = compptr.dctHScaledSize * 2;
            }

            compptr.downsampledWidth = (int) JUtils.jdivRoundUp(
                    (long) cinfo.imageWidth * (long) (compptr.hSampFactor * compptr.dctHScaledSize),
                    (long) (cinfo.maxHSampFactor * cinfo.blockSize));
            compptr.downsampledHeight = (int) JUtils.jdivRoundUp(
                    (long) cinfo.imageHeight * (long) (compptr.vSampFactor * compptr.dctVScaledSize),
                    (long) (cinfo.maxVSampFactor * cinfo.blockSize));
        }

        switch (cinfo.outColorSpace) {
            case JConsts.JCS_GRAYSCALE -> cinfo.outColorComponents = 1;
            case JConsts.JCS_RGB, JConsts.JCS_BG_RGB -> cinfo.outColorComponents = JConsts.RGB_PIXELSIZE;
            default -> {
                int i = 0;
                for (int ci = 0; ci < cinfo.numComponents; ci++) {
                    if (cinfo.compInfo[ci].componentNeeded) {
                        i++;
                    }
                }
                cinfo.outColorComponents = i;
            }
        }
        cinfo.outputComponents = cinfo.outColorComponents;

        if (useMergedUpsample(cinfo)) {
            cinfo.recOutbufHeight = cinfo.maxVSampFactor;
        } else {
            cinfo.recOutbufHeight = 1;
        }
    }

    /** {@code prepare_range_limit_table}, run once for the static table. */
    private static byte[] prepareRangeLimitTable() {
        byte[] table = new byte[RANGE_CENTER * 2 + MAXJSAMPLE + 1];
        int i;
        for (i = 0; i <= MAXJSAMPLE; i++) {
            table[RANGE_CENTER + i] = (byte) i;
        }
        for (; i <= MAXJSAMPLE + RANGE_CENTER; i++) {
            table[RANGE_CENTER + i] = (byte) MAXJSAMPLE;
        }
        return table;
    }

    /** {@code master_selection}: chooses and initialises the modules of the decompressor. */
    private static void masterSelection(JpegDecompress cinfo, Arena arena) {
        JdMaster master = cinfo.master;

        if (cinfo.dataPrecision != JConsts.JPEG_DATA_PRECISION) {
            throw cinfo.err.errexit1(JError.JERR_BAD_PRECISION, cinfo.dataPrecision);
        }

        jpegCalcOutputDimensions(cinfo);

        if (cinfo.outputHeight <= 0 || cinfo.outputWidth <= 0 || cinfo.outColorComponents <= 0) {
            throw cinfo.err.errexit(JError.JERR_EMPTY_IMAGE);
        }

        long samplesperrow = (long) cinfo.outputWidth * (long) cinfo.outColorComponents;
        int jdSamplesperrow = (int) samplesperrow;
        if (Integer.toUnsignedLong(jdSamplesperrow) != samplesperrow) {
            throw cinfo.err.errexit(JError.JERR_WIDTH_OVERFLOW);
        }

        master.passNumber = 0;
        master.usingMergedUpsample = useMergedUpsample(cinfo);

        if (master.usingMergedUpsample) {
            JdMerge.jinitMergedUpsampler(cinfo);
        } else {
            JdColor.jinitColorDeconverter(cinfo);
            JdSample.jinitUpsampler(cinfo);
        }
        JdPostct.jinitDPostController(cinfo);
        JdDctMgr.jinitInverseDct(cinfo);
        if (cinfo.arithCode) {
            throw cinfo.err.errexit(JError.JERR_ARITH_NOTIMPL);
        } else {
            JdHuff.jinitHuffDecoder(cinfo);
        }

        boolean useCBuffer = cinfo.inputctl.hasMultipleScans;
        JdCoefct.jinitDCoefController(cinfo, useCBuffer);

        JdMainct.jinitDMainController(cinfo, false);

        cinfo.mem.realizeVirtArrays(arena);

        cinfo.inputctl.startInputPass(cinfo);
    }

    /** {@code prepare_for_output_pass}: sets up for an output pass. */
    void prepareForOutputPass(JpegDecompress cinfo) {
        cinfo.idct.startPass(cinfo);
        cinfo.coef.startOutputPass(cinfo);
        if (!usingMergedUpsample) {
            cinfo.cconvert.startPassDcolor(cinfo);
        }
        if (usingMergedUpsample) {
            cinfo.mergedUpsample.startPassMergedUpsample(cinfo);
        } else {
            cinfo.upsample.startPassUpsample(cinfo);
        }
        cinfo.post.startPassDpost(cinfo, JConsts.JBUF_PASS_THRU);
        cinfo.main.startPassMain(cinfo, JConsts.JBUF_PASS_THRU);
    }

    /** {@code finish_output_pass}. */
    void finishOutputPass(JpegDecompress cinfo) {
        passNumber++;
    }

    /** {@code jinit_master_decompress}; the arena receives the coefficient arrays of a multi-scan file. */
    static void jinitMasterDecompress(JpegDecompress cinfo, Arena arena) {
        JdMaster master = new JdMaster();
        cinfo.master = master;

        masterSelection(cinfo, arena);
    }
}
