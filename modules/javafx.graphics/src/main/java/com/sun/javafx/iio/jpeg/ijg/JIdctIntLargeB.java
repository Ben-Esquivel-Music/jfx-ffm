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
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_MASK;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RANGE_SUBSET;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.CONST_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_13x13} and {@code jpeg_idct_14x14} of {@code jidctint.c} of IJG libjpeg 10. C
 * {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so the results match C on both widths of C's
 * {@code long}; {@code range_limit} is an offset into the static {@code JdMaster.RANGE_LIMIT}. Unlike the C, every loop
 * counts with {@code ctr} alone and derives {@code inptr}, {@code quantptr} and {@code wsptr} from it instead of
 * advancing them, and every all-zero test ORs its terms into one comparison: the values are the C's, and C2 keeps one
 * index per loop and takes one branch per test.
 */
final class JIdctIntLargeB {
    private static final long FIX_1_155388986 = (long) (1.155388986 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_096834934 = (long) (0.096834934 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_373119086 = (long) (1.373119086 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_501487041 = (long) (0.501487041 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_316450131 = (long) (0.316450131 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_486914739 = (long) (0.486914739 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_058554052 = (long) (1.058554052 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_252223920 = (long) (1.252223920 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_435816023 = (long) (0.435816023 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_937303064 = (long) (0.937303064 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_170464608 = (long) (0.170464608 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_803364869 = (long) (0.803364869 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_414213562 = (long) (1.414213562 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_322312651 = (long) (1.322312651 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_163874945 = (long) (1.163874945 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_937797057 = (long) (0.937797057 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_020082300 = (long) (2.020082300 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_338443458 = (long) (0.338443458 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_837223564 = (long) (0.837223564 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_572116027 = (long) (1.572116027 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_205608352 = (long) (2.205608352 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_657217813 = (long) (0.657217813 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_318774355 = (long) (0.318774355 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_466105296 = (long) (0.466105296 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_384515595 = (long) (0.384515595 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_742345811 = (long) (1.742345811 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_274162392 = (long) (1.274162392 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_314692123 = (long) (0.314692123 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_881747734 = (long) (0.881747734 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_105676686 = (long) (1.105676686 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_273079590 = (long) (0.273079590 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_719280954 = (long) (1.719280954 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_613604268 = (long) (0.613604268 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_378756276 = (long) (1.378756276 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_334852607 = (long) (1.334852607 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_197448846 = (long) (1.197448846 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_126980169 = (long) (1.126980169 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_752406978 = (long) (0.752406978 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_061150426 = (long) (1.061150426 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_467085129 = (long) (0.467085129 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_158341681 = (long) (0.158341681 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_424103948 = (long) (0.424103948 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_373959773 = (long) (2.373959773 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_405321284 = (long) (1.405321284 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_6906431334 = (long) (1.6906431334 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_674957567 = (long) (0.674957567 * (1 << CONST_BITS) + 0.5);

    private JIdctIntLargeB() {
    }

    /** {@code jpeg_idct_13x13}, {@code jidctint.c} lines 2022-2242. */
    static void jpegIdct13x13(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14, tmp15;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26;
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
            z1 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z1 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z1 += ONE << (CONST_BITS - PASS1_BITS - 1);

            z2 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z3 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z4 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            tmp10 = z3 + z4;
            tmp11 = z3 - z4;

            tmp12 = tmp10 * FIX_1_155388986;
            tmp13 = tmp11 * FIX_0_096834934 + z1;

            tmp20 = z2 * FIX_1_373119086 + tmp12 + tmp13;
            tmp22 = z2 * FIX_0_501487041 - tmp12 + tmp13;

            tmp12 = tmp10 * FIX_0_316450131;
            tmp13 = tmp11 * FIX_0_486914739 + z1;

            tmp21 = z2 * FIX_1_058554052 - tmp12 + tmp13;
            tmp25 = z2 * -FIX_1_252223920 + tmp12 + tmp13;

            tmp12 = tmp10 * FIX_0_435816023;
            tmp13 = tmp11 * FIX_0_937303064 - z1;

            tmp23 = z2 * -FIX_0_170464608 - tmp12 - tmp13;
            tmp24 = z2 * -FIX_0_803364869 + tmp12 - tmp13;

            tmp26 = (tmp11 - z2) * FIX_1_414213562 + z1;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp11 = (z1 + z2) * FIX_1_322312651;
            tmp12 = (z1 + z3) * FIX_1_163874945;
            tmp15 = z1 + z4;
            tmp13 = tmp15 * FIX_0_937797057;
            tmp10 = tmp11 + tmp12 + tmp13 - z1 * FIX_2_020082300;
            tmp14 = (z2 + z3) * -FIX_0_338443458;
            tmp11 += tmp14 + z2 * FIX_0_837223564;
            tmp12 += tmp14 - z3 * FIX_1_572116027;
            tmp14 = (z2 + z4) * -FIX_1_163874945;
            tmp11 += tmp14;
            tmp13 += tmp14 + z4 * FIX_2_205608352;
            tmp14 = (z3 + z4) * -FIX_0_657217813;
            tmp12 += tmp14;
            tmp13 += tmp14;
            tmp15 = tmp15 * FIX_0_338443458;
            tmp14 = tmp15 + z1 * FIX_0_318774355 - z2 * FIX_0_466105296;
            z1 = (z3 - z2) * FIX_0_937797057;
            tmp14 += z1;
            tmp15 += z1 + z3 * FIX_0_384515595 - z4 * FIX_1_742345811;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (int) JInt32.shr(tmp22 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp23 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25 + tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp25 - tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp26, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 13; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z1 = (long) ws[wsptr] + PASS2_OFFSET;
            z1 <<= CONST_BITS;

            z2 = (long) ws[wsptr + 2];
            z3 = (long) ws[wsptr + 4];
            z4 = (long) ws[wsptr + 6];

            tmp10 = z3 + z4;
            tmp11 = z3 - z4;

            tmp12 = tmp10 * FIX_1_155388986;
            tmp13 = tmp11 * FIX_0_096834934 + z1;

            tmp20 = z2 * FIX_1_373119086 + tmp12 + tmp13;
            tmp22 = z2 * FIX_0_501487041 - tmp12 + tmp13;

            tmp12 = tmp10 * FIX_0_316450131;
            tmp13 = tmp11 * FIX_0_486914739 + z1;

            tmp21 = z2 * FIX_1_058554052 - tmp12 + tmp13;
            tmp25 = z2 * -FIX_1_252223920 + tmp12 + tmp13;

            tmp12 = tmp10 * FIX_0_435816023;
            tmp13 = tmp11 * FIX_0_937303064 - z1;

            tmp23 = z2 * -FIX_0_170464608 - tmp12 - tmp13;
            tmp24 = z2 * -FIX_0_803364869 + tmp12 - tmp13;

            tmp26 = (tmp11 - z2) * FIX_1_414213562 + z1;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];

            tmp11 = (z1 + z2) * FIX_1_322312651;
            tmp12 = (z1 + z3) * FIX_1_163874945;
            tmp15 = z1 + z4;
            tmp13 = tmp15 * FIX_0_937797057;
            tmp10 = tmp11 + tmp12 + tmp13 - z1 * FIX_2_020082300;
            tmp14 = (z2 + z3) * -FIX_0_338443458;
            tmp11 += tmp14 + z2 * FIX_0_837223564;
            tmp12 += tmp14 - z3 * FIX_1_572116027;
            tmp14 = (z2 + z4) * -FIX_1_163874945;
            tmp11 += tmp14;
            tmp13 += tmp14 + z4 * FIX_2_205608352;
            tmp14 = (z3 + z4) * -FIX_0_657217813;
            tmp12 += tmp14;
            tmp13 += tmp14;
            tmp15 = tmp15 * FIX_0_338443458;
            tmp14 = tmp15 + z1 * FIX_0_318774355 - z2 * FIX_0_466105296;
            z1 = (z3 - z2) * FIX_0_937797057;
            tmp14 += z1;
            tmp15 += z1 + z3 * FIX_0_384515595 - z4 * FIX_1_742345811;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 + tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 - tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_14x14}, {@code jidctint.c} lines 2253-2475. */
    static void jpegIdct14x14(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14, tmp15, tmp16;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26;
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
            z1 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z1 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z1 += ONE << (CONST_BITS - PASS1_BITS - 1);
            z4 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z2 = z4 * FIX_1_274162392;
            z3 = z4 * FIX_0_314692123;
            z4 = z4 * FIX_0_881747734;

            tmp10 = z1 + z2;
            tmp11 = z1 + z3;
            tmp12 = z1 - z4;

            tmp23 = JInt32.shr(z1 - ((z2 + z3 - z4) << 1), CONST_BITS - PASS1_BITS);

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            z3 = (z1 + z2) * FIX_1_105676686;

            tmp13 = z3 + z1 * FIX_0_273079590;
            tmp14 = z3 - z2 * FIX_1_719280954;
            tmp15 = z1 * FIX_0_613604268 - z2 * FIX_1_378756276;

            tmp20 = tmp10 + tmp13;
            tmp26 = tmp10 - tmp13;
            tmp21 = tmp11 + tmp14;
            tmp25 = tmp11 - tmp14;
            tmp22 = tmp12 + tmp15;
            tmp24 = tmp12 - tmp15;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];
            tmp13 = z4 << CONST_BITS;

            tmp14 = z1 + z3;
            tmp11 = (z1 + z2) * FIX_1_334852607;
            tmp12 = tmp14 * FIX_1_197448846;
            tmp10 = tmp11 + tmp12 + tmp13 - z1 * FIX_1_126980169;
            tmp14 = tmp14 * FIX_0_752406978;
            tmp16 = tmp14 - z1 * FIX_1_061150426;
            z1 -= z2;
            tmp15 = z1 * FIX_0_467085129 - tmp13;
            tmp16 += tmp15;
            z1 += z4;
            z4 = (z2 + z3) * -FIX_0_158341681 - tmp13;
            tmp11 += z4 - z2 * FIX_0_424103948;
            tmp12 += z4 - z3 * FIX_2_373959773;
            z4 = (z3 - z2) * FIX_1_405321284;
            tmp14 += z4 + tmp13 - z3 * FIX_1_6906431334;
            tmp15 += z4 + z2 * FIX_0_674957567;

            tmp13 = (z1 - z3) << PASS1_BITS;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 13] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (int) JInt32.shr(tmp22 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) (tmp23 + tmp13);
            ws[wsptr + 8 * 10] = (int) (tmp23 - tmp13);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25 + tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp25 - tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp26 + tmp16, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp26 - tmp16, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 14; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z1 = (long) ws[wsptr] + PASS2_OFFSET;
            z1 <<= CONST_BITS;
            z4 = (long) ws[wsptr + 4];
            z2 = z4 * FIX_1_274162392;
            z3 = z4 * FIX_0_314692123;
            z4 = z4 * FIX_0_881747734;

            tmp10 = z1 + z2;
            tmp11 = z1 + z3;
            tmp12 = z1 - z4;

            tmp23 = z1 - ((z2 + z3 - z4) << 1);

            z1 = (long) ws[wsptr + 2];
            z2 = (long) ws[wsptr + 6];

            z3 = (z1 + z2) * FIX_1_105676686;

            tmp13 = z3 + z1 * FIX_0_273079590;
            tmp14 = z3 - z2 * FIX_1_719280954;
            tmp15 = z1 * FIX_0_613604268 - z2 * FIX_1_378756276;

            tmp20 = tmp10 + tmp13;
            tmp26 = tmp10 - tmp13;
            tmp21 = tmp11 + tmp14;
            tmp25 = tmp11 - tmp14;
            tmp22 = tmp12 + tmp15;
            tmp24 = tmp12 - tmp15;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];
            z4 <<= CONST_BITS;

            tmp14 = z1 + z3;
            tmp11 = (z1 + z2) * FIX_1_334852607;
            tmp12 = tmp14 * FIX_1_197448846;
            tmp10 = tmp11 + tmp12 + z4 - z1 * FIX_1_126980169;
            tmp14 = tmp14 * FIX_0_752406978;
            tmp16 = tmp14 - z1 * FIX_1_061150426;
            z1 -= z2;
            tmp15 = z1 * FIX_0_467085129 - z4;
            tmp16 += tmp15;
            tmp13 = (z2 + z3) * -FIX_0_158341681 - z4;
            tmp11 += tmp13 - z2 * FIX_0_424103948;
            tmp12 += tmp13 - z3 * FIX_2_373959773;
            tmp13 = (z3 - z2) * FIX_1_405321284;
            tmp14 += tmp13 + z4 - z3 * FIX_1_6906431334;
            tmp15 += tmp13 + z2 * FIX_0_674957567;

            tmp13 = ((z1 - z3) << CONST_BITS) + z4;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 + tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 - tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 + tmp16, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 - tmp16, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
