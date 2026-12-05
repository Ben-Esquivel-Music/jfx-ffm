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
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_298631336;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_390180644;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_541196100;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_765366865;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_899976223;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_175875602;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_501321110;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_847759065;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_961570560;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_2_053119869;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_2_562915447;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_3_072711026;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_10x5} to {@code jpeg_idct_2x1} of {@code jidctint.c} of IJG libjpeg 10. C
 * {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so the results match C on both widths of C's
 * {@code long}; {@code range_limit} is an offset into the static {@code JdMaster.RANGE_LIMIT}. The kernels that C
 * computes in {@code DCTELEM}, which is {@code int} in this build, use {@code int}. Unlike the C, every loop counts
 * with {@code ctr} alone and derives {@code inptr}, {@code quantptr} and {@code wsptr} from it instead of advancing
 * them, and every all-zero test ORs its terms into one comparison: the values are the C's, and C2 keeps one index per
 * loop and takes one branch per test.
 */
final class JIdctIntWideSmall {
    private static final long FIX_0_790569415 = (long) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_353553391 = (long) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_831253876 = (long) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_513743148 = (long) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_176250899 = (long) (2.176250899 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_144122806 = (long) (1.144122806 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_437016024 = (long) (0.437016024 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_309016994 = (long) (0.309016994 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_951056516 = (long) (0.951056516 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_396802247 = (long) (1.396802247 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_221231742 = (long) (0.221231742 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_587785252 = (long) (0.587785252 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_260073511 = (long) (1.260073511 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_642039522 = (long) (0.642039522 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_707106781 = (long) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_224744871 = (long) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_366025404 = (long) (0.366025404 * (1 << CONST_BITS) + 0.5);

    private JIdctIntWideSmall() {
    }

    /** {@code jpeg_idct_10x5}, {@code jidctint.c} lines 3662-3818. */
    static void jpegIdct10x5(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14;
        long tmp20, tmp21, tmp22, tmp23, tmp24;
        long z1, z2, z3, z4;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 8; ctr++) {
            inptr = coefOff + ctr;
            quantptr = ctr;
            wsptr = ctr;
            tmp12 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp12 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp12 += ONE << (CONST_BITS - PASS1_BITS - 1);
            tmp13 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp14 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z1 = (tmp13 + tmp14) * FIX_0_790569415;
            z2 = (tmp13 - tmp14) * FIX_0_353553391;
            z3 = tmp12 + z2;
            tmp10 = z3 + z1;
            tmp11 = z3 - z1;
            tmp12 -= z2 << 2;

            z2 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z3 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp13 = z1 + z2 * FIX_0_513743148;
            tmp14 = z1 - z3 * FIX_2_176250899;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp10 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp10 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp11 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp11 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp12, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 5; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z3 = (long) ws[wsptr] + PASS2_OFFSET;
            z3 <<= CONST_BITS;
            z4 = (long) ws[wsptr + 4];
            z1 = z4 * FIX_1_144122806;
            z2 = z4 * FIX_0_437016024;
            tmp10 = z3 + z1;
            tmp11 = z3 - z2;

            tmp22 = z3 - ((z1 - z2) << 1);

            z2 = (long) ws[wsptr + 2];
            z3 = (long) ws[wsptr + 6];

            z1 = (z2 + z3) * FIX_0_831253876;
            tmp12 = z1 + z2 * FIX_0_513743148;
            tmp13 = z1 - z3 * FIX_2_176250899;

            tmp20 = tmp10 + tmp12;
            tmp24 = tmp10 - tmp12;
            tmp21 = tmp11 + tmp13;
            tmp23 = tmp11 - tmp13;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z3 <<= CONST_BITS;
            z4 = (long) ws[wsptr + 7];

            tmp11 = z2 + z4;
            tmp13 = z2 - z4;

            tmp12 = tmp13 * FIX_0_309016994;

            z2 = tmp11 * FIX_0_951056516;
            z4 = z3 + tmp12;

            tmp10 = z1 * FIX_1_396802247 + z2 + z4;
            tmp14 = z1 * FIX_0_221231742 - z2 + z4;

            z2 = tmp11 * FIX_0_587785252;
            z4 = z3 - tmp12 - (tmp13 << (CONST_BITS - 1));

            tmp12 = ((z1 - tmp13) << CONST_BITS) - z3;

            tmp11 = z1 * FIX_1_260073511 - z2 - z4;
            tmp13 = z1 * FIX_0_642039522 - z2 + z4;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_8x4}, {@code jidctint.c} lines 3828-3987. */
    static void jpegIdct8x4(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp3;
        long tmp10, tmp11, tmp12, tmp13;
        long z1, z2, z3;
        int inptr;
        int quantptr;
        int wsptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;
        int ctr;

        for (ctr = 0; ctr < 8; ctr++) {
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

            ws[wsptr + 8 * 0] = (int) (tmp10 + tmp0);
            ws[wsptr + 8 * 3] = (int) (tmp10 - tmp0);
            ws[wsptr + 8 * 1] = (int) (tmp12 + tmp2);
            ws[wsptr + 8 * 2] = (int) (tmp12 - tmp2);
        }

        for (ctr = 0; ctr < 4; ctr++) {
            wsptr = ctr * DCTSIZE;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z2 = (long) ws[wsptr] + PASS2_OFFSET;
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

    /** {@code jpeg_idct_6x3}, {@code jidctint.c} lines 3997-4102. */
    static void jpegIdct6x3(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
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
            tmp2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp12 = tmp2 * FIX_0_707106781;
            tmp10 = tmp0 + tmp12;
            tmp2 = tmp0 - tmp12 - tmp12;

            tmp12 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            tmp0 = tmp12 * FIX_1_224744871;

            ws[wsptr + 6 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 2] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 6 * 1] = (int) JInt32.shr(tmp2, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 3; ctr++) {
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

    /** {@code jpeg_idct_4x2}, {@code jidctint.c} lines 4112-4219. */
    static void jpegIdct4x2(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, long[] ws32) {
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
            tmp10 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];

            tmp0 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];

            ws32[wsptr + 4 * 0] = JInt32.wrap(tmp10 + tmp0);
            ws32[wsptr + 4 * 1] = JInt32.wrap(tmp10 - tmp0);
        }

        for (ctr = 0; ctr < 2; ctr++) {
            wsptr = ctr * 4;
            outptr = out[outRow + ctr];

            tmp0 = ws32[wsptr];
            tmp2 = ws32[wsptr + 2];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 += (((long) RANGE_CENTER) << (PASS2_BITS - PASS1_BITS)) + (ONE << (PASS2_BITS - PASS1_BITS - 1));
            tmp0 <<= CONST_BITS;

            tmp2 <<= CONST_BITS;

            tmp10 = tmp0 + tmp2;
            tmp12 = tmp0 - tmp2;

            z2 = ws32[wsptr + 1];
            z3 = ws32[wsptr + 3];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp0 = z1 + z2 * FIX_0_765366865;
            tmp2 = z1 - z3 * FIX_1_847759065;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp2, CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp2, CONST_BITS + PASS2_BITS - PASS1_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_2x1}, {@code jidctint.c} lines 4229-4283. */
    static void jpegIdct2x1(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol) {
        int tmp0, tmp1;
        int quantptr;
        byte[] outptr;
        int rangeLimit = JdMaster.RANGE_LIMIT_BASE - RANGE_SUBSET;

        quantptr = 0;
        outptr = out[outRow];

        tmp0 = coef[coefOff] * quant[quantptr];

        tmp1 = coef[coefOff + 1] * quant[quantptr + 1];

        // Add range center and fudge factor for downscale and range-limit.
        tmp0 += (RANGE_CENTER << (PASS2_BITS - PASS1_BITS)) + (1 << (PASS2_BITS - PASS1_BITS - 1));

        outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit + (((tmp0 + tmp1) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
        outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                + (((tmp0 - tmp1) >> (PASS2_BITS - PASS1_BITS)) & RANGE_MASK)];
    }
}
