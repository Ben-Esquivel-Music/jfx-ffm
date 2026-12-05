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
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_CENTER;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_MASK;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_SUBSET;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.CONST_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_298631336;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_390180644;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_541196100;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_765366865;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_899976223;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_1_175875602;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_1_501321110;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_1_847759065;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_1_961570560;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_2_053119869;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_2_562915447;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_3_072711026;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_5x10} to {@code jpeg_idct_2x4} of {@code jidctint.c} of IJG libjpeg 10 where C's
 * {@code long}, and so {@code INT32}, has 32 bits (Windows): the statements of {@code JIdctIntTallSmall} with
 * {@code int} temporaries, which wrap and shift exactly as the C's 32-bit {@code INT32} does.
 * {@code JIdctInt.inverseDct} runs these kernels when {@code JInt32.IS_32} is true.
 */
final class JIdctInt32TallSmall {
    private static final int FIX_1_144122806 = (int) (1.144122806 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_437016024 = (int) (0.437016024 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_831253876 = (int) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_513743148 = (int) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_176250899 = (int) (2.176250899 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_309016994 = (int) (0.309016994 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_951056516 = (int) (0.951056516 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_396802247 = (int) (1.396802247 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_221231742 = (int) (0.221231742 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_587785252 = (int) (0.587785252 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_260073511 = (int) (1.260073511 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_642039522 = (int) (0.642039522 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_790569415 = (int) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_353553391 = (int) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_707106781 = (int) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_224744871 = (int) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_366025404 = (int) (0.366025404 * (1 << CONST_BITS) + 0.5);

    private JIdctInt32TallSmall() {
    }

    /** {@code jpeg_idct_5x10}, {@code jidctint.c} lines 4882-5033. */
    static void jpegIdct5x10(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp10, tmp11, tmp12, tmp13, tmp14;
        int tmp20, tmp21, tmp22, tmp23, tmp24;
        int z1, z2, z3, z4, z5;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 5; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            z3 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z3 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z3 += 1 << (CONST_BITS - PASS1_BITS - 1);
            z4 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z1 = z4 * FIX_1_144122806;
            z2 = z4 * FIX_0_437016024;
            tmp10 = z3 + z1;
            tmp11 = z3 - z2;

            tmp22 = (z3 - ((z1 - z2) << 1)) >> (CONST_BITS - PASS1_BITS);

            z2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp12 = z1 + z2 * FIX_0_513743148;
            tmp13 = z1 - z3 * FIX_2_176250899;

            tmp20 = tmp10 + tmp12;
            tmp24 = tmp10 - tmp12;
            tmp21 = tmp11 + tmp13;
            tmp23 = tmp11 - tmp13;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp11 = z2 + z4;
            tmp13 = z2 - z4;

            tmp12 = tmp13 * FIX_0_309016994;
            z5 = z3 << CONST_BITS;

            z2 = tmp11 * FIX_0_951056516;
            z4 = z5 + tmp12;

            tmp10 = z1 * FIX_1_396802247 + z2 + z4;
            tmp14 = z1 * FIX_0_221231742 - z2 + z4;

            z2 = tmp11 * FIX_0_587785252;
            z4 = z5 - tmp12 - (tmp13 << (CONST_BITS - 1));

            tmp12 = (z1 - tmp13 - z3) << PASS1_BITS;

            tmp11 = z1 * FIX_1_260073511 - z2 - z4;
            tmp13 = z1 * FIX_0_642039522 - z2 + z4;

            ws[wsptr + 5 * 0] = (tmp20 + tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 9] = (tmp20 - tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 1] = (tmp21 + tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 8] = (tmp21 - tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 2] = tmp22 + tmp12;
            ws[wsptr + 5 * 7] = tmp22 - tmp12;
            ws[wsptr + 5 * 3] = (tmp23 + tmp13) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 6] = (tmp23 - tmp13) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 4] = (tmp24 + tmp14) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 5] = (tmp24 - tmp14) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 10; ctr++) {
            wsptr = ctr * 5;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp12 = ws[wsptr] + PASS2_OFFSET;
            tmp12 <<= CONST_BITS;
            tmp13 = ws[wsptr + 2];
            tmp14 = ws[wsptr + 4];
            z1 = (tmp13 + tmp14) * FIX_0_790569415;
            z2 = (tmp13 - tmp14) * FIX_0_353553391;
            z3 = tmp12 + z2;
            tmp10 = z3 + z1;
            tmp11 = z3 - z1;
            tmp12 -= z2 << 2;

            z2 = ws[wsptr + 1];
            z3 = ws[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp13 = z1 + z2 * FIX_0_513743148;
            tmp14 = z1 - z3 * FIX_2_176250899;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 + tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 - tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + (tmp12 >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_4x8}, {@code jidctint.c} lines 5043-5227. */
    static void jpegIdct4x8(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp3;
        int tmp10, tmp11, tmp12, tmp13;
        int z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 4; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            // Columns whose AC terms are all zero are common: each output is then the DC value.
            if ((coef[inptr + DCTSIZE * 1] | coef[inptr + DCTSIZE * 2] | coef[inptr + DCTSIZE * 3]
                    | coef[inptr + DCTSIZE * 4] | coef[inptr + DCTSIZE * 5] | coef[inptr + DCTSIZE * 6]
                    | coef[inptr + DCTSIZE * 7]) == 0) {
                int dcval = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0] << PASS1_BITS;

                ws[wsptr + 4 * 0] = dcval;
                ws[wsptr + 4 * 1] = dcval;
                ws[wsptr + 4 * 2] = dcval;
                ws[wsptr + 4 * 3] = dcval;
                ws[wsptr + 4 * 4] = dcval;
                ws[wsptr + 4 * 5] = dcval;
                ws[wsptr + 4 * 6] = dcval;
                ws[wsptr + 4 * 7] = dcval;
                continue;
            }

            z2 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z3 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z2 <<= CONST_BITS;
            z3 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z2 += 1 << (CONST_BITS - PASS1_BITS - 1);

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

            ws[wsptr + 4 * 0] = (tmp10 + tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 7] = (tmp10 - tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 1] = (tmp11 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 6] = (tmp11 - tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 2] = (tmp12 + tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 5] = (tmp12 - tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 3] = (tmp13 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 4 * 4] = (tmp13 - tmp0) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 8; ctr++) {
            wsptr = ctr * 4;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = ws[wsptr] + PASS2_OFFSET;
            tmp2 = ws[wsptr + 2];
            tmp0 <<= CONST_BITS;
            tmp2 <<= CONST_BITS;

            tmp10 = tmp0 + tmp2;
            tmp12 = tmp0 - tmp2;

            z2 = ws[wsptr + 1];
            z3 = ws[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp0 = z1 + z2 * FIX_0_765366865;
            tmp2 = z1 - z3 * FIX_1_847759065;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 + tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 - tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_3x6}, {@code jidctint.c} lines 5237-5340. */
    static void jpegIdct3x6(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp10, tmp11, tmp12;
        int z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 3; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp0 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp0 += 1 << (CONST_BITS - PASS1_BITS - 1);
            tmp2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            tmp10 = tmp2 * FIX_0_707106781;
            tmp1 = tmp0 + tmp10;
            tmp11 = (tmp0 - tmp10 - tmp10) >> (CONST_BITS - PASS1_BITS);
            tmp10 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp0 = tmp10 * FIX_1_224744871;
            tmp10 = tmp1 + tmp0;
            tmp12 = tmp1 - tmp0;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            tmp1 = (z1 + z3) * FIX_0_366025404;
            tmp0 = tmp1 + ((z1 + z2) << CONST_BITS);
            tmp2 = tmp1 + ((z3 - z2) << CONST_BITS);
            tmp1 = (z1 - z2 - z3) << PASS1_BITS;

            ws[wsptr + 3 * 0] = (tmp10 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 5] = (tmp10 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 1] = tmp11 + tmp1;
            ws[wsptr + 3 * 4] = tmp11 - tmp1;
            ws[wsptr + 3 * 2] = (tmp12 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 3] = (tmp12 - tmp2) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 6; ctr++) {
            wsptr = ctr * 3;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;
            tmp2 = ws[wsptr + 2];
            tmp12 = tmp2 * FIX_0_707106781;
            tmp10 = tmp0 + tmp12;
            tmp2 = tmp0 - tmp12 - tmp12;

            tmp12 = ws[wsptr + 1];
            tmp0 = tmp12 * FIX_1_224744871;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + (tmp2 >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_2x4}, {@code jidctint.c} lines 5350-5431. */
    static void jpegIdct2x4(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws32) {
        int tmp0, tmp2, tmp10, tmp12;
        int z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 2; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];

            tmp10 = (tmp0 + tmp2) << CONST_BITS;
            tmp12 = (tmp0 - tmp2) << CONST_BITS;

            z2 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z3 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp0 = z1 + z2 * FIX_0_765366865;
            tmp2 = z1 - z3 * FIX_1_847759065;

            ws32[wsptr + 2 * 0] = tmp10 + tmp0;
            ws32[wsptr + 2 * 3] = tmp10 - tmp0;
            ws32[wsptr + 2 * 1] = tmp12 + tmp2;
            ws32[wsptr + 2 * 2] = tmp12 - tmp2;
        }

        for (ctr = 0; ctr < 4; ctr++) {
            wsptr = ctr * 2;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp10 = ws32[wsptr]
                    + ((RANGE_CENTER << (CONST_BITS + PASS2_BITS - PASS1_BITS))
                    + (1 << (CONST_BITS + PASS2_BITS - PASS1_BITS - 1)));

            tmp0 = ws32[wsptr + 1];

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
        }
    }
}
