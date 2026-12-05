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
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_MASK;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_SUBSET;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.CONST_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_541196100;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_765366865;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_1_847759065;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_7x7} to {@code jpeg_idct_3x3} of {@code jidctint.c} of IJG libjpeg 10 where C's
 * {@code long}, and so {@code INT32}, has 32 bits (Windows): the statements of {@code JIdctIntSmall} with {@code int}
 * temporaries, which wrap and shift exactly as the C's 32-bit {@code INT32} does. {@code JIdctInt.inverseDct} runs
 * these kernels when {@code JInt32.IS_32} is true.
 */
final class JIdctInt32Small {
    private static final int FIX_0_881747734 = (int) (0.881747734 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_314692123 = (int) (0.314692123 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_841218003 = (int) (1.841218003 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_274162392 = (int) (1.274162392 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_077722536 = (int) (0.077722536 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_470602249 = (int) (2.470602249 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_414213562 = (int) (1.414213562 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_935414347 = (int) (0.935414347 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_170262339 = (int) (0.170262339 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_378756276 = (int) (1.378756276 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_613604268 = (int) (0.613604268 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_870828693 = (int) (1.870828693 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_707106781 = (int) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_224744871 = (int) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_366025404 = (int) (0.366025404 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_790569415 = (int) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_353553391 = (int) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_831253876 = (int) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_513743148 = (int) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_176250899 = (int) (2.176250899 * (1 << CONST_BITS) + 0.5);

    private JIdctInt32Small() {
    }

    /** {@code jpeg_idct_7x7}, {@code jidctint.c} lines 468-609. */
    static void jpegIdct7x7(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp10, tmp11, tmp12, tmp13;
        int z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 7; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            tmp13 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp13 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp13 += 1 << (CONST_BITS - PASS1_BITS - 1);

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            tmp10 = (z2 - z3) * FIX_0_881747734;
            tmp12 = (z1 - z2) * FIX_0_314692123;
            tmp11 = tmp10 + tmp12 + tmp13 - z2 * FIX_1_841218003;
            tmp0 = z1 + z3;
            z2 -= tmp0;
            tmp0 = tmp0 * FIX_1_274162392 + tmp13;
            tmp10 += tmp0 - z3 * FIX_0_077722536;
            tmp12 += tmp0 - z1 * FIX_2_470602249;
            tmp13 += z2 * FIX_1_414213562;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];

            tmp1 = (z1 + z2) * FIX_0_935414347;
            tmp2 = (z1 - z2) * FIX_0_170262339;
            tmp0 = tmp1 - tmp2;
            tmp1 += tmp2;
            tmp2 = (z2 + z3) * -FIX_1_378756276;
            tmp1 += tmp2;
            z2 = (z1 + z3) * FIX_0_613604268;
            tmp0 += z2;
            tmp2 += z2 + z3 * FIX_1_870828693;

            ws[wsptr + 7 * 0] = (tmp10 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 6] = (tmp10 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 1] = (tmp11 + tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 5] = (tmp11 - tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 2] = (tmp12 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 4] = (tmp12 - tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 3] = tmp13 >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 7; ctr++) {
            wsptr = ctr * 7;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp13 = ws[wsptr] + PASS2_OFFSET;
            tmp13 <<= CONST_BITS;

            z1 = ws[wsptr + 2];
            z2 = ws[wsptr + 4];
            z3 = ws[wsptr + 6];

            tmp10 = (z2 - z3) * FIX_0_881747734;
            tmp12 = (z1 - z2) * FIX_0_314692123;
            tmp11 = tmp10 + tmp12 + tmp13 - z2 * FIX_1_841218003;
            tmp0 = z1 + z3;
            z2 -= tmp0;
            tmp0 = tmp0 * FIX_1_274162392 + tmp13;
            tmp10 += tmp0 - z3 * FIX_0_077722536;
            tmp12 += tmp0 - z1 * FIX_2_470602249;
            tmp13 += z2 * FIX_1_414213562;

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z3 = ws[wsptr + 5];

            tmp1 = (z1 + z2) * FIX_0_935414347;
            tmp2 = (z1 - z2) * FIX_0_170262339;
            tmp0 = tmp1 - tmp2;
            tmp1 += tmp2;
            tmp2 = (z2 + z3) * -FIX_1_378756276;
            tmp1 += tmp2;
            z2 = (z1 + z3) * FIX_0_613604268;
            tmp0 += z2;
            tmp2 += z2 + z3 * FIX_1_870828693;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 + tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 - tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 + tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 - tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + (tmp13 >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_6x6}, {@code jidctint.c} lines 620-737. */
    static void jpegIdct6x6(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp10, tmp11, tmp12;
        int z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 6; ctr++) {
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

            ws[wsptr + 6 * 0] = (tmp10 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 5] = (tmp10 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 1] = tmp11 + tmp1;
            ws[wsptr + 6 * 4] = tmp11 - tmp1;
            ws[wsptr + 6 * 2] = (tmp12 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 3] = (tmp12 - tmp2) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 6; ctr++) {
            wsptr = ctr * 6;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;
            tmp2 = ws[wsptr + 4];
            tmp10 = tmp2 * FIX_0_707106781;
            tmp1 = tmp0 + tmp10;
            tmp11 = tmp0 - tmp10 - tmp10;
            tmp10 = ws[wsptr + 2];
            tmp0 = tmp10 * FIX_1_224744871;
            tmp10 = tmp1 + tmp0;
            tmp12 = tmp1 - tmp0;

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z3 = ws[wsptr + 5];
            tmp1 = (z1 + z3) * FIX_0_366025404;
            tmp0 = tmp1 + ((z1 + z2) << CONST_BITS);
            tmp2 = tmp1 + ((z3 - z2) << CONST_BITS);
            tmp1 = (z1 - z2 - z3) << CONST_BITS;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 + tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 - tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 + tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 - tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_5x5}, {@code jidctint.c} lines 748-855. */
    static void jpegIdct5x5(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp10, tmp11, tmp12;
        int z1, z2, z3;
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
            tmp12 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp12 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp12 += 1 << (CONST_BITS - PASS1_BITS - 1);
            tmp0 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp1 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z1 = (tmp0 + tmp1) * FIX_0_790569415;
            z2 = (tmp0 - tmp1) * FIX_0_353553391;
            z3 = tmp12 + z2;
            tmp10 = z3 + z1;
            tmp11 = z3 - z1;
            tmp12 -= z2 << 2;

            z2 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z3 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp0 = z1 + z2 * FIX_0_513743148;
            tmp1 = z1 - z3 * FIX_2_176250899;

            ws[wsptr + 5 * 0] = (tmp10 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 4] = (tmp10 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 1] = (tmp11 + tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 3] = (tmp11 - tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 2] = tmp12 >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 5; ctr++) {
            wsptr = ctr * 5;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp12 = ws[wsptr] + PASS2_OFFSET;
            tmp12 <<= CONST_BITS;
            tmp0 = ws[wsptr + 2];
            tmp1 = ws[wsptr + 4];
            z1 = (tmp0 + tmp1) * FIX_0_790569415;
            z2 = (tmp0 - tmp1) * FIX_0_353553391;
            z3 = tmp12 + z2;
            tmp10 = z3 + z1;
            tmp11 = z3 - z1;
            tmp12 -= z2 << 2;

            z2 = ws[wsptr + 1];
            z3 = ws[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp0 = z1 + z2 * FIX_0_513743148;
            tmp1 = z1 - z3 * FIX_2_176250899;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 + tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 - tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + (tmp12 >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_4x4}, {@code jidctint.c} lines 866-970. */
    static void jpegIdct4x4(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp2, tmp10, tmp12;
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
            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];

            tmp10 = (tmp0 + tmp2) << PASS1_BITS;
            tmp12 = (tmp0 - tmp2) << PASS1_BITS;

            z2 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z3 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];

            z1 = (z2 + z3) * FIX_0_541196100;
            // Add fudge factor here for final descale.
            z1 += 1 << (CONST_BITS - PASS1_BITS - 1);
            tmp0 = (z1 + z2 * FIX_0_765366865) >> (CONST_BITS - PASS1_BITS);
            tmp2 = (z1 - z3 * FIX_1_847759065) >> (CONST_BITS - PASS1_BITS);

            ws[wsptr + 4 * 0] = tmp10 + tmp0;
            ws[wsptr + 4 * 3] = tmp10 - tmp0;
            ws[wsptr + 4 * 1] = tmp12 + tmp2;
            ws[wsptr + 4 * 2] = tmp12 - tmp2;
        }

        for (ctr = 0; ctr < 4; ctr++) {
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

    /** {@code jpeg_idct_3x3}, {@code jidctint.c} lines 981-1063. */
    static void jpegIdct3x3(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp2, tmp10, tmp12;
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
            tmp2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp12 = tmp2 * FIX_0_707106781;
            tmp10 = tmp0 + tmp12;
            tmp2 = tmp0 - tmp12 - tmp12;

            tmp12 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            tmp0 = tmp12 * FIX_1_224744871;

            ws[wsptr + 3 * 0] = (tmp10 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 2] = (tmp10 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 1] = tmp2 >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 3; ctr++) {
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
}
