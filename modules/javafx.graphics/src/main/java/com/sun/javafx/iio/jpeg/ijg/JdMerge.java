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
 * jdmerge.c:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * Modified 2013-2022 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.CENTERJSAMPLE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.MAXJSAMPLE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_BLUE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_GREEN;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_PIXELSIZE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_RED;
import static com.sun.javafx.iio.jpeg.ijg.JdMaster.RANGE_LIMIT;
import static com.sun.javafx.iio.jpeg.ijg.JdMaster.RANGE_LIMIT_BASE;

/**
 * Port of {@code jdmerge.c} of IJG libjpeg 10: upsampling and YCbCr (or BG_YCC) to RGB conversion in one step,
 * for 2h1v and 2h2v sampling, where the chroma terms of each pair of output pixels are computed once. The
 * {@code INT32} tables hold values below 2^26 and are {@code int} arrays.
 */
final class JdMerge {

    static final int MERGED_1V_UPSAMPLE = 0;
    static final int MERGED_2V_UPSAMPLE = 1;

    static final int H2V1_MERGED_UPSAMPLE = 0;
    static final int H2V2_MERGED_UPSAMPLE = 1;

    private static final int SCALEBITS = 16;
    private static final int ONE_HALF = 1 << (SCALEBITS - 1);
    private static final int FIX_1_402 = fix(1.402);
    private static final int FIX_1_772 = fix(1.772);
    private static final int FIX_0_714136286 = fix(0.714136286);
    private static final int FIX_0_344136286 = fix(0.344136286);
    private static final int FIX_2_804 = fix(2.804);
    private static final int FIX_3_544 = fix(3.544);
    private static final int FIX_1_428272572 = fix(1.428272572);
    private static final int FIX_0_688272572 = fix(0.688272572);

    /** The {@code upsample} method, as a selector. */
    int upsampleMethod;
    /** The {@code upmethod} pointer: the routine that upsamples and converts one row group, as a selector. */
    int upmethod;

    int[] crRTab;
    int[] cbBTab;
    int[] crGTab;
    int[] cbGTab;

    /**
     * For 2:1 vertical sampling, the second output row when the caller takes one row at a time, and the place to
     * discard the dummy last row of an odd image height.
     */
    byte[] spareRow;
    /** {@code &spare_row}: the spare row as a one-row sample array. */
    private byte[][] spareRowArray;
    boolean spareFull;

    /** Samples per output row. */
    int outRowWidth;
    /** Rows remaining in the image. */
    int rowsToGo;

    /** {@code merged_2v_upsample}'s {@code work_ptrs}. */
    private final byte[][] workPtrs = new byte[2][];

    /** {@code FIX(x)}. */
    private static int fix(double x) {
        return (int) (x * (1L << SCALEBITS) + 0.5);
    }

    /** Calls the selected {@code upsample} method. */
    void upsample(JpegDecompress cinfo, byte[][][] inputBuf, int[] inRowGroupCtr, int inRowGroupsAvail,
            byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        if (upsampleMethod == MERGED_2V_UPSAMPLE) {
            merged2vUpsample(cinfo, inputBuf, inRowGroupCtr, inRowGroupsAvail, outputBuf, outRowCtr, outRowsAvail);
        } else {
            merged1vUpsample(cinfo, inputBuf, inRowGroupCtr, inRowGroupsAvail, outputBuf, outRowCtr, outRowsAvail);
        }
    }

    /** Calls the selected {@code upmethod}, writing from row {@code outputRow} of {@code outputBuf}. */
    private void upmethod(JpegDecompress cinfo, byte[][][] inputBuf, int inRowGroupCtr, byte[][] outputBuf,
            int outputRow) {
        if (upmethod == H2V2_MERGED_UPSAMPLE) {
            h2v2MergedUpsample(cinfo, inputBuf, inRowGroupCtr, outputBuf, outputRow);
        } else {
            h2v1MergedUpsample(cinfo, inputBuf, inRowGroupCtr, outputBuf, outputRow);
        }
    }

    /** {@code build_ycc_rgb_table}: the tables of the normal case, sYCC, as {@code jdcolor.c} builds them. */
    private void buildYccRgbTable() {
        crRTab = new int[MAXJSAMPLE + 1];
        cbBTab = new int[MAXJSAMPLE + 1];
        crGTab = new int[MAXJSAMPLE + 1];
        cbGTab = new int[MAXJSAMPLE + 1];

        for (int i = 0, x = -CENTERJSAMPLE; i <= MAXJSAMPLE; i++, x++) {
            crRTab[i] = (FIX_1_402 * x + ONE_HALF) >> SCALEBITS;
            cbBTab[i] = (FIX_1_772 * x + ONE_HALF) >> SCALEBITS;
            crGTab[i] = (-FIX_0_714136286) * x;
            // ONE_HALF is added here so that the inner loop need not.
            cbGTab[i] = (-FIX_0_344136286) * x + ONE_HALF;
        }
    }

    /** {@code build_bg_ycc_rgb_table}: the tables of the wide gamut case, bg-sYCC. */
    private void buildBgYccRgbTable() {
        crRTab = new int[MAXJSAMPLE + 1];
        cbBTab = new int[MAXJSAMPLE + 1];
        crGTab = new int[MAXJSAMPLE + 1];
        cbGTab = new int[MAXJSAMPLE + 1];

        for (int i = 0, x = -CENTERJSAMPLE; i <= MAXJSAMPLE; i++, x++) {
            crRTab[i] = (FIX_2_804 * x + ONE_HALF) >> SCALEBITS;
            cbBTab[i] = (FIX_3_544 * x + ONE_HALF) >> SCALEBITS;
            crGTab[i] = (-FIX_1_428272572) * x;
            cbGTab[i] = (-FIX_0_688272572) * x + ONE_HALF;
        }
    }

    /** {@code start_pass_merged_upsample}. */
    void startPassMergedUpsample(JpegDecompress cinfo) {
        spareFull = false;
        rowsToGo = cinfo.outputHeight;
    }

    /**
     * {@code merged_2v_upsample}: 2:1 vertical sampling makes two output rows per row group; the second goes to
     * the spare row when the caller has room for one only, and is returned by the next call.
     */
    private void merged2vUpsample(JpegDecompress cinfo, byte[][][] inputBuf, int[] inRowGroupCtr,
            int inRowGroupsAvail, byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        int numRows;

        if (spareFull) {
            JUtils.jcopySampleRows(spareRowArray, 0, outputBuf, outRowCtr[0], 1, outRowWidth);
            numRows = 1;
            spareFull = false;
        } else {
            numRows = 2;
            if (numRows > rowsToGo) {
                numRows = rowsToGo;
            }
            outRowsAvail -= outRowCtr[0];
            if (numRows > outRowsAvail) {
                numRows = outRowsAvail;
            }
            workPtrs[0] = outputBuf[outRowCtr[0]];
            if (numRows > 1) {
                workPtrs[1] = outputBuf[outRowCtr[0] + 1];
            } else {
                workPtrs[1] = spareRow;
                spareFull = true;
            }
            upmethod(cinfo, inputBuf, inRowGroupCtr[0], workPtrs, 0);
        }

        outRowCtr[0] += numRows;
        rowsToGo -= numRows;
        // The row group is consumed once the spare row is empty.
        if (!spareFull) {
            inRowGroupCtr[0]++;
        }
    }

    /** {@code merged_1v_upsample}: 1:1 vertical sampling, one output row per row group. */
    private void merged1vUpsample(JpegDecompress cinfo, byte[][][] inputBuf, int[] inRowGroupCtr,
            int inRowGroupsAvail, byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        upmethod(cinfo, inputBuf, inRowGroupCtr[0], outputBuf, outRowCtr[0]);
        outRowCtr[0]++;
        inRowGroupCtr[0]++;
    }

    /**
     * {@code h2v1_merged_upsample}: 2:1 horizontal and 1:1 vertical. The output buffer may be the caller's own, so
     * an odd last column is converted on its own rather than written as a pair.
     */
    private void h2v1MergedUpsample(JpegDecompress cinfo, byte[][][] inputBuf, int inRowGroupCtr,
            byte[][] outputBuf, int outputRow) {
        int[] crrtab = crRTab;
        int[] cbbtab = cbBTab;
        int[] crgtab = crGTab;
        int[] cbgtab = cbGTab;

        byte[] inptr0 = inputBuf[0][inRowGroupCtr];
        byte[] inptr1 = inputBuf[1][inRowGroupCtr];
        byte[] inptr2 = inputBuf[2][inRowGroupCtr];
        byte[] outptr = outputBuf[outputRow];
        int in0 = 0;
        int in1 = 0;
        int in2 = 0;
        int out = 0;
        for (int col = cinfo.outputWidth >> 1; col > 0; col--) {
            int cb = inptr1[in1++] & 0xFF;
            int cr = inptr2[in2++] & 0xFF;
            int cgreen = (cbgtab[cb] + crgtab[cr]) >> SCALEBITS;
            int cblue = cbbtab[cb];
            int cred = crrtab[cr];
            int y = inptr0[in0++] & 0xFF;
            outptr[out + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr[out + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr[out + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out += RGB_PIXELSIZE;
            y = inptr0[in0++] & 0xFF;
            outptr[out + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr[out + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr[out + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out += RGB_PIXELSIZE;
        }
        if ((cinfo.outputWidth & 1) != 0) {
            int y = inptr0[in0] & 0xFF;
            int cb = inptr1[in1] & 0xFF;
            int cr = inptr2[in2] & 0xFF;
            outptr[out + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + crrtab[cr]];
            outptr[out + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + ((cbgtab[cb] + crgtab[cr]) >> SCALEBITS)];
            outptr[out + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cbbtab[cb]];
        }
    }

    /** {@code h2v2_merged_upsample}: 2:1 horizontal and 2:1 vertical, into two output rows. */
    private void h2v2MergedUpsample(JpegDecompress cinfo, byte[][][] inputBuf, int inRowGroupCtr,
            byte[][] outputBuf, int outputRow) {
        int[] crrtab = crRTab;
        int[] cbbtab = cbBTab;
        int[] crgtab = crGTab;
        int[] cbgtab = cbGTab;

        byte[] inptr00 = inputBuf[0][inRowGroupCtr * 2];
        byte[] inptr01 = inputBuf[0][inRowGroupCtr * 2 + 1];
        byte[] inptr1 = inputBuf[1][inRowGroupCtr];
        byte[] inptr2 = inputBuf[2][inRowGroupCtr];
        byte[] outptr0 = outputBuf[outputRow];
        byte[] outptr1 = outputBuf[outputRow + 1];
        int in00 = 0;
        int in01 = 0;
        int in1 = 0;
        int in2 = 0;
        int out0 = 0;
        int out1 = 0;
        for (int col = cinfo.outputWidth >> 1; col > 0; col--) {
            int cb = inptr1[in1++] & 0xFF;
            int cr = inptr2[in2++] & 0xFF;
            int cgreen = (cbgtab[cb] + crgtab[cr]) >> SCALEBITS;
            int cblue = cbbtab[cb];
            int cred = crrtab[cr];
            int y = inptr00[in00++] & 0xFF;
            outptr0[out0 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr0[out0 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr0[out0 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out0 += RGB_PIXELSIZE;
            y = inptr00[in00++] & 0xFF;
            outptr0[out0 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr0[out0 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr0[out0 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out0 += RGB_PIXELSIZE;
            y = inptr01[in01++] & 0xFF;
            outptr1[out1 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr1[out1 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr1[out1 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out1 += RGB_PIXELSIZE;
            y = inptr01[in01++] & 0xFF;
            outptr1[out1 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr1[out1 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr1[out1 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            out1 += RGB_PIXELSIZE;
        }
        if ((cinfo.outputWidth & 1) != 0) {
            int cb = inptr1[in1] & 0xFF;
            int cr = inptr2[in2] & 0xFF;
            int cgreen = (cbgtab[cb] + crgtab[cr]) >> SCALEBITS;
            int cblue = cbbtab[cb];
            int cred = crrtab[cr];
            int y = inptr00[in00] & 0xFF;
            outptr0[out0 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr0[out0 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr0[out0 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
            y = inptr01[in01] & 0xFF;
            outptr1[out1 + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cred];
            outptr1[out1 + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cgreen];
            outptr1[out1 + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + y + cblue];
        }
    }

    /**
     * {@code jinit_merged_upsampler}, called under the conditions {@code use_merged_upsample} checks; it makes no
     * checks of its own.
     */
    static void jinitMergedUpsampler(JpegDecompress cinfo) {
        JdMerge upsample = new JdMerge();
        cinfo.mergedUpsample = upsample;

        upsample.outRowWidth = cinfo.outputWidth * cinfo.outColorComponents;

        if (cinfo.maxVSampFactor == 2) {
            upsample.upsampleMethod = MERGED_2V_UPSAMPLE;
            upsample.upmethod = H2V2_MERGED_UPSAMPLE;
            upsample.spareRow = cinfo.mem.allocLargeBytes(Integer.toUnsignedLong(upsample.outRowWidth),
                    upsample.outRowWidth);
            upsample.spareRowArray = new byte[][] {upsample.spareRow};
        } else {
            upsample.upsampleMethod = MERGED_1V_UPSAMPLE;
            upsample.upmethod = H2V1_MERGED_UPSAMPLE;
            upsample.spareRow = null;
        }

        if (cinfo.jpegColorSpace == JConsts.JCS_BG_YCC) {
            upsample.buildBgYccRgbTable();
        } else {
            upsample.buildYccRgbTable();
        }
    }
}
