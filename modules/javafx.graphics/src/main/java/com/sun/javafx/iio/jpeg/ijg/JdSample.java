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
 * jdsample.c:
 * Copyright (C) 1991-1996, Thomas G. Lane.
 * Modified 2002-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdsample.c} of IJG libjpeg 10: upsampling by replication, one row group at a time, then
 * colour conversion a row at a time. A full-size component is not copied: its colour buffer is the input
 * array itself, at the row offset kept in {@link #colorBufRowOffset}.
 */
final class JdSample {

    static final int FULLSIZE_UPSAMPLE = 0;
    static final int INT_UPSAMPLE = 1;
    static final int H2V1_UPSAMPLE = 2;
    static final int H2V2_UPSAMPLE = 3;

    /** One upsampled row group per component, waiting for colour conversion. */
    final byte[][][] colorBuf = new byte[JConsts.MAX_COMPONENTS][][];
    /** Row of {@link #colorBuf} where the group starts: nonzero only for a full-size component's input rows. */
    final int[] colorBufRowOffset = new int[JConsts.MAX_COMPONENTS];
    /** The per-component {@code upsample1_ptr} methods, as selectors. */
    final int[] methods = new int[JConsts.MAX_COMPONENTS];
    /** Counts rows emitted from {@link #colorBuf}. */
    int nextRowOut;
    /** Counts rows remaining in the image. */
    int rowsToGo;
    /** Height of an input row group for each component. */
    final int[] rowgroupHeight = new int[JConsts.MAX_COMPONENTS];
    /** Pixel expansion factors of {@code int_upsample} ({@code UINT8}). */
    final int[] hExpand = new int[JConsts.MAX_COMPONENTS];
    final int[] vExpand = new int[JConsts.MAX_COMPONENTS];

    /** {@code start_pass_upsample}. */
    void startPassUpsample(JpegDecompress cinfo) {
        nextRowOut = cinfo.maxVSampFactor;
        rowsToGo = cinfo.outputHeight;
    }

    /**
     * {@code sep_upsample}: upsamples one row group of each component into the conversion buffer when it is
     * empty, then colour-converts and emits as many rows as fit.
     */
    void sepUpsample(JpegDecompress cinfo, byte[][][] inputBuf, int[] inRowGroupCtr, int inRowGroupsAvail,
            byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        if (nextRowOut >= cinfo.maxVSampFactor) {
            for (int ci = 0; ci < cinfo.numComponents; ci++) {
                JpegComponentInfo compptr = cinfo.compInfo[ci];
                if (!compptr.componentNeeded) {
                    continue;
                }
                int inputRow = inRowGroupCtr[0] * rowgroupHeight[ci];
                switch (methods[ci]) {
                    case FULLSIZE_UPSAMPLE -> fullsizeUpsample(ci, inputBuf[ci], inputRow);
                    case INT_UPSAMPLE -> intUpsample(cinfo, compptr, inputBuf[ci], inputRow, colorBuf[ci]);
                    case H2V1_UPSAMPLE -> h2v1Upsample(cinfo, inputBuf[ci], inputRow, colorBuf[ci]);
                    default -> h2v2Upsample(cinfo, inputBuf[ci], inputRow, colorBuf[ci]);
                }
            }
            nextRowOut = 0;
        }

        int numRows = cinfo.maxVSampFactor - nextRowOut;
        if (numRows > rowsToGo) {
            numRows = rowsToGo;
        }
        outRowsAvail -= outRowCtr[0];
        if (numRows > outRowsAvail) {
            numRows = outRowsAvail;
        }

        cinfo.cconvert.colorConvert(cinfo, colorBuf, colorBufRowOffset, nextRowOut, outputBuf, outRowCtr[0],
                numRows);

        outRowCtr[0] += numRows;
        rowsToGo -= numRows;
        nextRowOut += numRows;
        if (nextRowOut >= cinfo.maxVSampFactor) {
            inRowGroupCtr[0]++;
        }
    }

    /**
     * {@code fullsize_upsample}: the conversion buffer becomes the input rows themselves. This is safe only
     * because {@link #sepUpsample} declares the row group consumed after it has emitted it.
     */
    private void fullsizeUpsample(int ci, byte[][] inputData, int inputRow) {
        colorBuf[ci] = inputData;
        colorBufRowOffset[ci] = inputRow;
    }

    /** {@code int_upsample}: any integral sampling ratio, by replication (a box filter). */
    private void intUpsample(JpegDecompress cinfo, JpegComponentInfo compptr, byte[][] inputData, int inputRow,
            byte[][] outputData) {
        int hExp = hExpand[compptr.componentIndex];
        int vExp = vExpand[compptr.componentIndex];

        int outputEnd = cinfo.maxVSampFactor;
        for (int outrow = 0; outrow < outputEnd; outrow += vExp) {
            byte[] inptr = inputData[inputRow++];
            byte[] outptr = outputData[outrow];
            int in = 0;
            int out = 0;
            int outend = cinfo.outputWidth;
            while (out < outend) {
                byte invalue = inptr[in++];
                for (int h = hExp; h > 0; h--) {
                    outptr[out++] = invalue;
                }
            }
            if (vExp > 1) {
                JUtils.jcopySampleRows(outputData, outrow, outputData, outrow + 1, vExp - 1, cinfo.outputWidth);
            }
        }
    }

    /** {@code h2v1_upsample}: 2:1 horizontal and 1:1 vertical, by replication. */
    private static void h2v1Upsample(JpegDecompress cinfo, byte[][] inputData, int inputRow,
            byte[][] outputData) {
        for (int outrow = 0; outrow < cinfo.maxVSampFactor; outrow++) {
            byte[] inptr = inputData[inputRow + outrow];
            byte[] outptr = outputData[outrow];
            int in = 0;
            int out = 0;
            int outend = cinfo.outputWidth;
            while (out < outend) {
                byte invalue = inptr[in++];
                outptr[out++] = invalue;
                outptr[out++] = invalue;
            }
        }
    }

    /** {@code h2v2_upsample}: 2:1 horizontal and 2:1 vertical, by replication. */
    private static void h2v2Upsample(JpegDecompress cinfo, byte[][] inputData, int inputRow,
            byte[][] outputData) {
        int outputEnd = cinfo.maxVSampFactor;
        for (int outrow = 0; outrow < outputEnd; outrow += 2) {
            byte[] inptr = inputData[inputRow++];
            byte[] outptr = outputData[outrow];
            int in = 0;
            int out = 0;
            int outend = cinfo.outputWidth;
            while (out < outend) {
                byte invalue = inptr[in++];
                outptr[out++] = invalue;
                outptr[out++] = invalue;
            }
            JUtils.jcopySampleRows(outputData, outrow, outputData, outrow + 1, 1, cinfo.outputWidth);
        }
    }

    /** {@code jinit_upsampler}: selects the method of each component and allocates its buffer. */
    static void jinitUpsampler(JpegDecompress cinfo) {
        JdSample upsample = new JdSample();
        cinfo.upsample = upsample;

        if (cinfo.ccir601Sampling) {
            throw cinfo.err.errexit(JError.JERR_CCIR601_NOTIMPL);
        }

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            if (!compptr.componentNeeded) {
                continue;
            }
            int hInGroup = (compptr.hSampFactor * compptr.dctHScaledSize) / cinfo.minDctHScaledSize;
            int vInGroup = (compptr.vSampFactor * compptr.dctVScaledSize) / cinfo.minDctVScaledSize;
            int hOutGroup = cinfo.maxHSampFactor;
            int vOutGroup = cinfo.maxVSampFactor;
            upsample.rowgroupHeight[ci] = vInGroup;
            if (hInGroup == hOutGroup && vInGroup == vOutGroup) {
                upsample.methods[ci] = FULLSIZE_UPSAMPLE;
                continue;
            }
            if (hInGroup * 2 == hOutGroup && vInGroup == vOutGroup) {
                upsample.methods[ci] = H2V1_UPSAMPLE;
            } else if (hInGroup * 2 == hOutGroup && vInGroup * 2 == vOutGroup) {
                upsample.methods[ci] = H2V2_UPSAMPLE;
            } else if ((hOutGroup % hInGroup) == 0 && (vOutGroup % vInGroup) == 0) {
                upsample.methods[ci] = INT_UPSAMPLE;
                upsample.hExpand[ci] = (hOutGroup / hInGroup) & 0xFF;
                upsample.vExpand[ci] = (vOutGroup / vInGroup) & 0xFF;
            } else {
                throw cinfo.err.errexit(JError.JERR_FRACT_SAMPLE_NOTIMPL);
            }
            upsample.colorBuf[ci] = cinfo.mem.allocSarray(
                    (int) JUtils.jroundUp((long) cinfo.outputWidth, (long) cinfo.maxHSampFactor),
                    cinfo.maxVSampFactor);
        }
    }
}
