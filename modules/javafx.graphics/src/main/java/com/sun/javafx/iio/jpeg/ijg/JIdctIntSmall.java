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
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.CONST_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_541196100;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_765366865;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_847759065;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_7x7} to {@code jpeg_idct_1x1} of {@code jidctint.c} of IJG libjpeg 10. C
 * {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so the results match C on both widths of C's
 * {@code long}; {@code range_limit} is an offset into the static {@code JdMaster.RANGE_LIMIT}. The kernels that C
 * computes in {@code DCTELEM}, which is {@code int} in this build, use {@code int}. Unlike the C, every loop counts
 * with {@code ctr} alone and derives {@code inptr}, {@code quantptr} and {@code wsptr} from it instead of advancing
 * them, and every all-zero test ORs its terms into one comparison: the values are the C's, and C2 keeps one index per
 * loop and takes one branch per test.
 */
final class JIdctIntSmall {
    private static final long FIX_0_881747734 = (long) (0.881747734 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_314692123 = (long) (0.314692123 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_841218003 = (long) (1.841218003 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_274162392 = (long) (1.274162392 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_077722536 = (long) (0.077722536 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_470602249 = (long) (2.470602249 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_414213562 = (long) (1.414213562 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_935414347 = (long) (0.935414347 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_170262339 = (long) (0.170262339 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_378756276 = (long) (1.378756276 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_613604268 = (long) (0.613604268 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_870828693 = (long) (1.870828693 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_707106781 = (long) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_224744871 = (long) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_366025404 = (long) (0.366025404 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_790569415 = (long) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_353553391 = (long) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_831253876 = (long) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_513743148 = (long) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_176250899 = (long) (2.176250899 * (1 << CONST_BITS) + 0.5);

    private JIdctIntSmall() {
    }

    /** {@code jpeg_idct_7x7}, {@code jidctint.c} lines 468-609. */
    static void jpegIdct7x7(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp10, tmp11, tmp12, tmp13;
        long z1, z2, z3;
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
            tmp13 += ONE << (CONST_BITS - PASS1_BITS - 1);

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

            ws[wsptr + 7 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 6] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 1] = (int) JInt32.shr(tmp11 + tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 5] = (int) JInt32.shr(tmp11 - tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 2] = (int) JInt32.shr(tmp12 + tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 4] = (int) JInt32.shr(tmp12 - tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 7 * 3] = (int) JInt32.shr(tmp13, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 7; ctr++) {
            wsptr = ctr * 7;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp13 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp13 <<= CONST_BITS;

            z1 = (long) ws[wsptr + 2];
            z2 = (long) ws[wsptr + 4];
            z3 = (long) ws[wsptr + 6];

            tmp10 = (z2 - z3) * FIX_0_881747734;
            tmp12 = (z1 - z2) * FIX_0_314692123;
            tmp11 = tmp10 + tmp12 + tmp13 - z2 * FIX_1_841218003;
            tmp0 = z1 + z3;
            z2 -= tmp0;
            tmp0 = tmp0 * FIX_1_274162392 + tmp13;
            tmp10 += tmp0 - z3 * FIX_0_077722536;
            tmp12 += tmp0 - z1 * FIX_2_470602249;
            tmp13 += z2 * FIX_1_414213562;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];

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
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_6x6}, {@code jidctint.c} lines 620-737. */
    static void jpegIdct6x6(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp10, tmp11, tmp12;
        long z1, z2, z3;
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
            tmp0 += ONE << (CONST_BITS - PASS1_BITS - 1);
            tmp2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            tmp10 = tmp2 * FIX_0_707106781;
            tmp1 = tmp0 + tmp10;
            tmp11 = JInt32.shr(tmp0 - tmp10 - tmp10, CONST_BITS - PASS1_BITS);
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

            ws[wsptr + 6 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 5] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 1] = (int) (tmp11 + tmp1);
            ws[wsptr + 6 * 4] = (int) (tmp11 - tmp1);
            ws[wsptr + 6 * 2] = (int) JInt32.shr(tmp12 + tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 3] = (int) JInt32.shr(tmp12 - tmp2, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 6; ctr++) {
            wsptr = ctr * 6;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;
            tmp2 = (long) ws[wsptr + 4];
            tmp10 = tmp2 * FIX_0_707106781;
            tmp1 = tmp0 + tmp10;
            tmp11 = tmp0 - tmp10 - tmp10;
            tmp10 = (long) ws[wsptr + 2];
            tmp0 = tmp10 * FIX_1_224744871;
            tmp10 = tmp1 + tmp0;
            tmp12 = tmp1 - tmp0;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            tmp1 = (z1 + z3) * FIX_0_366025404;
            tmp0 = tmp1 + ((z1 + z2) << CONST_BITS);
            tmp2 = tmp1 + ((z3 - z2) << CONST_BITS);
            tmp1 = (z1 - z2 - z3) << CONST_BITS;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_5x5}, {@code jidctint.c} lines 748-855. */
    static void jpegIdct5x5(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp10, tmp11, tmp12;
        long z1, z2, z3;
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
            tmp12 += ONE << (CONST_BITS - PASS1_BITS - 1);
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

            ws[wsptr + 5 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 4] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 1] = (int) JInt32.shr(tmp11 + tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 3] = (int) JInt32.shr(tmp11 - tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 5 * 2] = (int) JInt32.shr(tmp12, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 5; ctr++) {
            wsptr = ctr * 5;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp12 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp12 <<= CONST_BITS;
            tmp0 = (long) ws[wsptr + 2];
            tmp1 = (long) ws[wsptr + 4];
            z1 = (tmp0 + tmp1) * FIX_0_790569415;
            z2 = (tmp0 - tmp1) * FIX_0_353553391;
            z3 = tmp12 + z2;
            tmp10 = z3 + z1;
            tmp11 = z3 - z1;
            tmp12 -= z2 << 2;

            z2 = (long) ws[wsptr + 1];
            z3 = (long) ws[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp0 = z1 + z2 * FIX_0_513743148;
            tmp1 = z1 - z3 * FIX_2_176250899;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_4x4}, {@code jidctint.c} lines 866-970. */
    static void jpegIdct4x4(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp2, tmp10, tmp12;
        long z1, z2, z3;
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
            z1 += ONE << (CONST_BITS - PASS1_BITS - 1);
            tmp0 = JInt32.shr(z1 + z2 * FIX_0_765366865, CONST_BITS - PASS1_BITS);
            tmp2 = JInt32.shr(z1 - z3 * FIX_1_847759065, CONST_BITS - PASS1_BITS);

            ws[wsptr + 4 * 0] = (int) (tmp10 + tmp0);
            ws[wsptr + 4 * 3] = (int) (tmp10 - tmp0);
            ws[wsptr + 4 * 1] = (int) (tmp12 + tmp2);
            ws[wsptr + 4 * 2] = (int) (tmp12 - tmp2);
        }

        for (ctr = 0; ctr < 4; ctr++) {
            wsptr = ctr * 4;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp2 = (long) ws[wsptr + 2];
            tmp0 <<= CONST_BITS;
            tmp2 <<= CONST_BITS;

            tmp10 = tmp0 + tmp2;
            tmp12 = tmp0 - tmp2;

            z2 = (long) ws[wsptr + 1];
            z3 = (long) ws[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp0 = z1 + z2 * FIX_0_765366865;
            tmp2 = z1 - z3 * FIX_1_847759065;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_3x3}, {@code jidctint.c} lines 981-1063. */
    static void jpegIdct3x3(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp2, tmp10, tmp12;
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
            tmp0 += ONE << (CONST_BITS - PASS1_BITS - 1);
            tmp2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp12 = tmp2 * FIX_0_707106781;
            tmp10 = tmp0 + tmp12;
            tmp2 = tmp0 - tmp12 - tmp12;

            tmp12 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            tmp0 = tmp12 * FIX_1_224744871;

            ws[wsptr + 3 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 2] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 3 * 1] = (int) JInt32.shr(tmp2, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 3; ctr++) {
            wsptr = ctr * 3;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;
            tmp2 = (long) ws[wsptr + 2];
            tmp12 = tmp2 * FIX_0_707106781;
            tmp10 = tmp0 + tmp12;
            tmp2 = tmp0 - tmp12 - tmp12;

            tmp12 = (long) ws[wsptr + 1];
            tmp0 = tmp12 * FIX_1_224744871;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_2x2}, {@code jidctint.c} lines 1073-1176. */
    static void jpegIdct2x2(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol) {
        int tmp0, tmp1, tmp2, tmp3, tmp4, tmp5;
        int quantptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;

        quantptr = 0;

        tmp4 = coef[coefOff + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
        tmp5 = coef[coefOff + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];

        // Add range center and fudge factor for final downscale and range-limit.
        tmp4 += (RANGE_CENTER << (PASS2_BITS - PASS1_BITS)) + (1 << (PASS2_BITS - PASS1_BITS - 1));

        tmp0 = tmp4 + tmp5;
        tmp2 = tmp4 - tmp5;

        tmp4 = coef[coefOff + DCTSIZE * 0 + 1] * quant[quantptr + DCTSIZE * 0 + 1];
        tmp5 = coef[coefOff + DCTSIZE * 1 + 1] * quant[quantptr + DCTSIZE * 1 + 1];

        tmp1 = tmp4 + tmp5;
        tmp3 = tmp4 - tmp5;

        outptr = out[outRow];

        outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit + (((tmp0 + tmp1) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
        outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                + (((tmp0 - tmp1) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];

        outptr = out[outRow + 1];

        outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit + (((tmp2 + tmp3) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
        outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                + (((tmp2 - tmp3) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
    }

    /** {@code jpeg_idct_1x1}, {@code jidctint.c} lines 1186-1219. */
    static void jpegIdct1x1(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol) {
        int dcval;
        int quantptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;

        quantptr = 0;

        dcval = coef[coefOff] * quant[quantptr];

        // Add range center and fudge factor for downscale and range-limit.
        dcval += (RANGE_CENTER << (PASS2_BITS - PASS1_BITS)) + (1 << (PASS2_BITS - PASS1_BITS - 1));

        out[outRow][outCol] = JdMaster.RANGE_LIMIT[rangeLimit + ((dcval >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
    }
}
