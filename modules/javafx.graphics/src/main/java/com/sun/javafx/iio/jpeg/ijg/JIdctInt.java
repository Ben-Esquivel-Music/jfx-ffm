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
 * Copyright (C) 1991-1998, Thomas G. Lane.
 * Modification developed 2002-2026 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.DCTSIZE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.ONE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_CENTER;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_MASK;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_SUBSET;

/**
 * Port of {@code jidctint.c} of IJG libjpeg 10: its shared constants, {@code jpeg_idct_islow}, and {@code inverseDct},
 * which replaces the {@code inverse_DCT[]} method pointers. The scaled kernels are in the other {@code JIdctInt*}
 * classes, one per range of the C file. C {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so
 * the results match C on both widths of C's {@code long}; {@code range_limit} is an offset into the static
 * {@code JdMaster.RANGE_LIMIT}. Unlike the C, every loop counts with {@code ctr} alone and derives {@code inptr},
 * {@code quantptr} and {@code wsptr} from it instead of advancing them, and every all-zero test ORs its terms into one
 * comparison: the values are the C's, and C2 keeps one index per loop and takes one branch per test. Where C's
 * {@code long} has 32 bits, {@code inverseDct} runs the twins of the {@code long} kernels in the {@code JIdctInt32*}
 * classes instead.
 */
final class JIdctInt {
    static final int CONST_BITS = 13;
    static final int PASS1_BITS = 2;
    static final int PASS2_BITS = 5;

    static final long FIX_0_298631336 = 2446;
    static final long FIX_0_390180644 = 3196;
    static final long FIX_0_541196100 = 4433;
    static final long FIX_0_765366865 = 6270;
    static final long FIX_0_899976223 = 7373;
    static final long FIX_1_175875602 = 9633;
    static final long FIX_1_501321110 = 12299;
    static final long FIX_1_847759065 = 15137;
    static final long FIX_1_961570560 = 16069;
    static final long FIX_2_053119869 = 16819;
    static final long FIX_2_562915447 = 20995;
    static final long FIX_3_072711026 = 25172;

    static final long PASS2_OFFSET = (((long) RANGE_CENTER) << PASS2_BITS) + (ONE << (PASS2_BITS - 1));

    static final int IDCT_ISLOW = 0;
    static final int IDCT_7X7 = 1;
    static final int IDCT_6X6 = 2;
    static final int IDCT_5X5 = 3;
    static final int IDCT_4X4 = 4;
    static final int IDCT_3X3 = 5;
    static final int IDCT_2X2 = 6;
    static final int IDCT_1X1 = 7;
    static final int IDCT_9X9 = 8;
    static final int IDCT_10X10 = 9;
    static final int IDCT_11X11 = 10;
    static final int IDCT_12X12 = 11;
    static final int IDCT_13X13 = 12;
    static final int IDCT_14X14 = 13;
    static final int IDCT_15X15 = 14;
    static final int IDCT_16X16 = 15;
    static final int IDCT_16X8 = 16;
    static final int IDCT_14X7 = 17;
    static final int IDCT_12X6 = 18;
    static final int IDCT_10X5 = 19;
    static final int IDCT_8X4 = 20;
    static final int IDCT_6X3 = 21;
    static final int IDCT_4X2 = 22;
    static final int IDCT_2X1 = 23;
    static final int IDCT_8X16 = 24;
    static final int IDCT_7X14 = 25;
    static final int IDCT_6X12 = 26;
    static final int IDCT_5X10 = 27;
    static final int IDCT_4X8 = 28;
    static final int IDCT_3X6 = 29;
    static final int IDCT_2X4 = 30;
    static final int IDCT_1X2 = 31;

    private JIdctInt() {
    }

    /**
     * {@code (*idct->inverse_DCT[ci])}: runs the kernel {@code method} names, from the {@code JIdctInt32*} classes
     * where C's {@code long} has 32 bits, else the {@code long} kernels. {@code ws32} is the {@code INT32 workspace}
     * of the 4x2 and 2x4 kernels; the 32-bit twins use {@code ws} for it.
     */
    static void inverseDct(int method, int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol,
            int[] ws, long[] ws32) {
        if (JInt32.IS_32) {
            inverseDctInt32(method, quant, coef, coefOff, out, outRow, outCol, ws);
        } else {
            inverseDctLong(method, quant, coef, coefOff, out, outRow, outCol, ws, ws32);
        }
    }

    private static void inverseDctLong(int method, int[] quant, short[] coef, int coefOff, byte[][] out, int outRow,
            int outCol, int[] ws, long[] ws32) {
        switch (method) {
            case IDCT_ISLOW -> jpegIdctIslow(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_7X7 -> JIdctIntSmall.jpegIdct7x7(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X6 -> JIdctIntSmall.jpegIdct6x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_5X5 -> JIdctIntSmall.jpegIdct5x5(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X4 -> JIdctIntSmall.jpegIdct4x4(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_3X3 -> JIdctIntSmall.jpegIdct3x3(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_2X2 -> JIdctIntSmall.jpegIdct2x2(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_1X1 -> JIdctIntSmall.jpegIdct1x1(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_9X9 -> JIdctIntLargeA.jpegIdct9x9(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_10X10 -> JIdctIntLargeA.jpegIdct10x10(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_11X11 -> JIdctIntLargeA.jpegIdct11x11(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_12X12 -> JIdctIntLargeA.jpegIdct12x12(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_13X13 -> JIdctIntLargeB.jpegIdct13x13(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_14X14 -> JIdctIntLargeB.jpegIdct14x14(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_15X15 -> JIdctIntLargeC.jpegIdct15x15(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_16X16 -> JIdctIntLargeC.jpegIdct16x16(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_16X8 -> JIdctIntWide.jpegIdct16x8(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_14X7 -> JIdctIntWide.jpegIdct14x7(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_12X6 -> JIdctIntWide.jpegIdct12x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_10X5 -> JIdctIntWideSmall.jpegIdct10x5(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_8X4 -> JIdctIntWideSmall.jpegIdct8x4(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X3 -> JIdctIntWideSmall.jpegIdct6x3(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X2 -> JIdctIntWideSmall.jpegIdct4x2(quant, coef, coefOff, out, outRow, outCol, ws32);
            case IDCT_2X1 -> JIdctIntWideSmall.jpegIdct2x1(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_8X16 -> JIdctIntTall.jpegIdct8x16(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_7X14 -> JIdctIntTall.jpegIdct7x14(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X12 -> JIdctIntTall.jpegIdct6x12(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_5X10 -> JIdctIntTallSmall.jpegIdct5x10(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X8 -> JIdctIntTallSmall.jpegIdct4x8(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_3X6 -> JIdctIntTallSmall.jpegIdct3x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_2X4 -> JIdctIntTallSmall.jpegIdct2x4(quant, coef, coefOff, out, outRow, outCol, ws32);
            case IDCT_1X2 -> JIdctIntTallSmall.jpegIdct1x2(quant, coef, coefOff, out, outRow, outCol);
            default -> throw new IllegalArgumentException("IDCT method " + method);
        }
    }

    private static void inverseDctInt32(int method, int[] quant, short[] coef, int coefOff, byte[][] out, int outRow,
            int outCol, int[] ws) {
        switch (method) {
            case IDCT_ISLOW -> JIdctInt32.jpegIdctIslow(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_7X7 -> JIdctInt32Small.jpegIdct7x7(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X6 -> JIdctInt32Small.jpegIdct6x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_5X5 -> JIdctInt32Small.jpegIdct5x5(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X4 -> JIdctInt32Small.jpegIdct4x4(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_3X3 -> JIdctInt32Small.jpegIdct3x3(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_2X2 -> JIdctIntSmall.jpegIdct2x2(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_1X1 -> JIdctIntSmall.jpegIdct1x1(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_9X9 -> JIdctInt32LargeA.jpegIdct9x9(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_10X10 -> JIdctInt32LargeA.jpegIdct10x10(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_11X11 -> JIdctInt32LargeA.jpegIdct11x11(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_12X12 -> JIdctInt32LargeA.jpegIdct12x12(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_13X13 -> JIdctInt32LargeB.jpegIdct13x13(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_14X14 -> JIdctInt32LargeB.jpegIdct14x14(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_15X15 -> JIdctInt32LargeC.jpegIdct15x15(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_16X16 -> JIdctInt32LargeC.jpegIdct16x16(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_16X8 -> JIdctInt32Wide.jpegIdct16x8(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_14X7 -> JIdctInt32Wide.jpegIdct14x7(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_12X6 -> JIdctInt32Wide.jpegIdct12x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_10X5 -> JIdctInt32WideSmall.jpegIdct10x5(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_8X4 -> JIdctInt32WideSmall.jpegIdct8x4(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X3 -> JIdctInt32WideSmall.jpegIdct6x3(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X2 -> JIdctInt32WideSmall.jpegIdct4x2(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_2X1 -> JIdctIntWideSmall.jpegIdct2x1(quant, coef, coefOff, out, outRow, outCol);
            case IDCT_8X16 -> JIdctInt32Tall.jpegIdct8x16(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_7X14 -> JIdctInt32Tall.jpegIdct7x14(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_6X12 -> JIdctInt32Tall.jpegIdct6x12(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_5X10 -> JIdctInt32TallSmall.jpegIdct5x10(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_4X8 -> JIdctInt32TallSmall.jpegIdct4x8(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_3X6 -> JIdctInt32TallSmall.jpegIdct3x6(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_2X4 -> JIdctInt32TallSmall.jpegIdct2x4(quant, coef, coefOff, out, outRow, outCol, ws);
            case IDCT_1X2 -> JIdctIntTallSmall.jpegIdct1x2(quant, coef, coefOff, out, outRow, outCol);
            default -> throw new IllegalArgumentException("IDCT method " + method);
        }
    }

    /** {@code jpeg_idct_islow}, {@code jidctint.c} lines 191-455. */
    static void jpegIdctIslow(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp3;
        long tmp10, tmp11, tmp12, tmp13;
        long z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < DCTSIZE; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            // Columns whose AC terms are all zero are common: each output is then the DC value.
            if ((coef[inptr + DCTSIZE * 1] | coef[inptr + DCTSIZE * 2] | coef[inptr + DCTSIZE * 3]
                    | coef[inptr + DCTSIZE * 4] | coef[inptr + DCTSIZE * 5] | coef[inptr + DCTSIZE * 6]
                    | coef[inptr + DCTSIZE * 7]) == 0) {
                int dcval = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0] << PASS1_BITS;

                ws[wsptr + DCTSIZE * 0] = dcval;
                ws[wsptr + DCTSIZE * 1] = dcval;
                ws[wsptr + DCTSIZE * 2] = dcval;
                ws[wsptr + DCTSIZE * 3] = dcval;
                ws[wsptr + DCTSIZE * 4] = dcval;
                ws[wsptr + DCTSIZE * 5] = dcval;
                ws[wsptr + DCTSIZE * 6] = dcval;
                ws[wsptr + DCTSIZE * 7] = dcval;
                continue;
            }

            z2 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z3 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z2 <<= CONST_BITS;
            z3 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z2 += ONE << (CONST_BITS - PASS1_BITS - 1);

            tmp0 = z2 + z3;
            tmp1 = z2 - z3;

            z2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp2 = z1 + z2 * FIX_0_765366865;
            tmp3 = z1 - z3 * FIX_1_847759065;

            tmp10 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;
            tmp11 = tmp1 + tmp3;
            tmp12 = tmp1 - tmp3;

            tmp0 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];
            tmp1 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            tmp2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            tmp3 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];

            z2 = tmp0 + tmp2;
            z3 = tmp1 + tmp3;

            z1 = (z2 + z3) * FIX_1_175875602;
            z2 = z2 * -FIX_1_961570560;
            z3 = z3 * -FIX_0_390180644;
            z2 += z1;
            z3 += z1;

            z1 = (tmp0 + tmp3) * -FIX_0_899976223;
            tmp0 = tmp0 * FIX_0_298631336;
            tmp3 = tmp3 * FIX_1_501321110;
            tmp0 += z1 + z2;
            tmp3 += z1 + z3;

            z1 = (tmp1 + tmp2) * -FIX_2_562915447;
            tmp1 = tmp1 * FIX_2_053119869;
            tmp2 = tmp2 * FIX_3_072711026;
            tmp1 += z1 + z3;
            tmp2 += z1 + z2;

            ws[wsptr + DCTSIZE * 0] = (int) JInt32.shr(tmp10 + tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 7] = (int) JInt32.shr(tmp10 - tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 1] = (int) JInt32.shr(tmp11 + tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 6] = (int) JInt32.shr(tmp11 - tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 2] = (int) JInt32.shr(tmp12 + tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 5] = (int) JInt32.shr(tmp12 - tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 3] = (int) JInt32.shr(tmp13 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 4] = (int) JInt32.shr(tmp13 - tmp0, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < DCTSIZE; ctr++) {
            wsptr = ctr * DCTSIZE;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z2 = (long) ws[wsptr] + PASS2_OFFSET;

            // Rows whose AC terms are all zero are rarer here (5% to 10%), but still worth the test.
            if ((ws[wsptr + 1] | ws[wsptr + 2] | ws[wsptr + 3] | ws[wsptr + 4] | ws[wsptr + 5] | ws[wsptr + 6]
                    | ws[wsptr + 7]) == 0) {
                byte dcval = JdMaster.RANGE_LIMIT[rangeLimit + ((int) JInt32.shr(z2, PASS2_BITS) & RANGE_MASK)];

                outptr[outCol] = dcval;
                outptr[outCol + 1] = dcval;
                outptr[outCol + 2] = dcval;
                outptr[outCol + 3] = dcval;
                outptr[outCol + 4] = dcval;
                outptr[outCol + 5] = dcval;
                outptr[outCol + 6] = dcval;
                outptr[outCol + 7] = dcval;
                continue;
            }

            z3 = (long) ws[wsptr + 4];
            z2 <<= CONST_BITS;
            z3 <<= CONST_BITS;

            tmp0 = z2 + z3;
            tmp1 = z2 - z3;

            z2 = (long) ws[wsptr + 2];
            z3 = (long) ws[wsptr + 6];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp2 = z1 + z2 * FIX_0_765366865;
            tmp3 = z1 - z3 * FIX_1_847759065;

            tmp10 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;
            tmp11 = tmp1 + tmp3;
            tmp12 = tmp1 - tmp3;

            tmp0 = (long) ws[wsptr + 7];
            tmp1 = (long) ws[wsptr + 5];
            tmp2 = (long) ws[wsptr + 3];
            tmp3 = (long) ws[wsptr + 1];

            z2 = tmp0 + tmp2;
            z3 = tmp1 + tmp3;

            z1 = (z2 + z3) * FIX_1_175875602;
            z2 = z2 * -FIX_1_961570560;
            z3 = z3 * -FIX_0_390180644;
            z2 += z1;
            z3 += z1;

            z1 = (tmp0 + tmp3) * -FIX_0_899976223;
            tmp0 = tmp0 * FIX_0_298631336;
            tmp3 = tmp3 * FIX_1_501321110;
            tmp0 += z1 + z2;
            tmp3 += z1 + z3;

            z1 = (tmp1 + tmp2) * -FIX_2_562915447;
            tmp1 = tmp1 * FIX_2_053119869;
            tmp2 = tmp2 * FIX_3_072711026;
            tmp1 += z1 + z3;
            tmp2 += z1 + z2;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp13 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp13 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
