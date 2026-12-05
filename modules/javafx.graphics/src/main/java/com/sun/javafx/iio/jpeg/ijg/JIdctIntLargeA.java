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
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_541196100;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_765366865;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_1_847759065;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_9x9} to {@code jpeg_idct_12x12} of {@code jidctint.c} of IJG libjpeg 10. C
 * {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so the results match C on both widths of C's
 * {@code long}; {@code range_limit} is an offset into the static {@code JdMaster.RANGE_LIMIT}. Unlike the C, every loop
 * counts with {@code ctr} alone and derives {@code inptr}, {@code quantptr} and {@code wsptr} from it instead of
 * advancing them, and every all-zero test ORs its terms into one comparison: the values are the C's, and C2 keeps one
 * index per loop and takes one branch per test.
 */
final class JIdctIntLargeA {
    private static final long FIX_0_707106781 = (long) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_328926049 = (long) (1.328926049 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_083350441 = (long) (1.083350441 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_245575608 = (long) (0.245575608 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_224744871 = (long) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_909038955 = (long) (0.909038955 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_483689525 = (long) (0.483689525 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_392728481 = (long) (1.392728481 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_144122806 = (long) (1.144122806 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_437016024 = (long) (0.437016024 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_831253876 = (long) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_513743148 = (long) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_176250899 = (long) (2.176250899 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_309016994 = (long) (0.309016994 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_951056516 = (long) (0.951056516 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_396802247 = (long) (1.396802247 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_221231742 = (long) (0.221231742 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_587785252 = (long) (0.587785252 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_260073511 = (long) (1.260073511 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_642039522 = (long) (0.642039522 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_546640132 = (long) (2.546640132 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_430815045 = (long) (0.430815045 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_155664402 = (long) (1.155664402 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_356927976 = (long) (1.356927976 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_821790775 = (long) (1.821790775 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_115825087 = (long) (2.115825087 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_513598477 = (long) (1.513598477 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_788749120 = (long) (0.788749120 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_944413522 = (long) (1.944413522 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_390975730 = (long) (1.390975730 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_414213562 = (long) (1.414213562 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_398430003 = (long) (0.398430003 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_887983902 = (long) (0.887983902 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_670361295 = (long) (0.670361295 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_366151574 = (long) (0.366151574 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_923107866 = (long) (0.923107866 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_163011579 = (long) (1.163011579 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_073276588 = (long) (2.073276588 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_192193623 = (long) (1.192193623 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_798248910 = (long) (1.798248910 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_102458632 = (long) (2.102458632 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_467221301 = (long) (1.467221301 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_001388905 = (long) (1.001388905 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_684843907 = (long) (1.684843907 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_366025404 = (long) (1.366025404 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_306562965 = (long) (1.306562965 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_860918669 = (long) (0.860918669 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_261052384 = (long) (0.261052384 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_280143716 = (long) (0.280143716 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_045510580 = (long) (1.045510580 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_478575242 = (long) (1.478575242 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_586706681 = (long) (1.586706681 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_676326758 = (long) (0.676326758 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_982889723 = (long) (1.982889723 * (1 << CONST_BITS) + 0.5);

    private JIdctIntLargeA() {
    }

    /** {@code jpeg_idct_9x9}, {@code jidctint.c} lines 1230-1393. */
    static void jpegIdct9x9(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp3, tmp10, tmp11, tmp12, tmp13, tmp14;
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
            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp0 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp0 += ONE << (CONST_BITS - PASS1_BITS - 1);

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            tmp3 = z3 * FIX_0_707106781;
            tmp1 = tmp0 + tmp3;
            tmp2 = tmp0 - tmp3 - tmp3;

            tmp0 = (z1 - z2) * FIX_0_707106781;
            tmp11 = tmp2 + tmp0;
            tmp14 = tmp2 - tmp0 - tmp0;

            tmp0 = (z1 + z2) * FIX_1_328926049;
            tmp2 = z1 * FIX_1_083350441;
            tmp3 = z2 * FIX_0_245575608;

            tmp10 = tmp1 + tmp0 - tmp3;
            tmp12 = tmp1 - tmp0 + tmp2;
            tmp13 = tmp1 - tmp2 + tmp3;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            z2 = z2 * -FIX_1_224744871;

            tmp2 = (z1 + z3) * FIX_0_909038955;
            tmp3 = (z1 + z4) * FIX_0_483689525;
            tmp0 = tmp2 + tmp3 - z2;
            tmp1 = (z3 - z4) * FIX_1_392728481;
            tmp2 += z2 - tmp1;
            tmp3 += z2 + tmp1;
            tmp1 = (z1 - z3 - z4) * FIX_1_224744871;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp10 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp10 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp11 + tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp11 - tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp12 + tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp12 - tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp13 + tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp13 - tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp14, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 9; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;

            z1 = (long) ws[wsptr + 2];
            z2 = (long) ws[wsptr + 4];
            z3 = (long) ws[wsptr + 6];

            tmp3 = z3 * FIX_0_707106781;
            tmp1 = tmp0 + tmp3;
            tmp2 = tmp0 - tmp3 - tmp3;

            tmp0 = (z1 - z2) * FIX_0_707106781;
            tmp11 = tmp2 + tmp0;
            tmp14 = tmp2 - tmp0 - tmp0;

            tmp0 = (z1 + z2) * FIX_1_328926049;
            tmp2 = z1 * FIX_1_083350441;
            tmp3 = z2 * FIX_0_245575608;

            tmp10 = tmp1 + tmp0 - tmp3;
            tmp12 = tmp1 - tmp0 + tmp2;
            tmp13 = tmp1 - tmp2 + tmp3;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];

            z2 = z2 * -FIX_1_224744871;

            tmp2 = (z1 + z3) * FIX_0_909038955;
            tmp3 = (z1 + z4) * FIX_0_483689525;
            tmp0 = tmp2 + tmp3 - z2;
            tmp1 = (z3 - z4) * FIX_1_392728481;
            tmp2 += z2 - tmp1;
            tmp3 += z2 + tmp1;
            tmp1 = (z1 - z3 - z4) * FIX_1_224744871;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp10 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp11 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp12 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp13 + tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp13 - tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_10x10}, {@code jidctint.c} lines 1404-1595. */
    static void jpegIdct10x10(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14;
        long tmp20, tmp21, tmp22, tmp23, tmp24;
        long z1, z2, z3, z4, z5;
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
            z3 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z3 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z3 += ONE << (CONST_BITS - PASS1_BITS - 1);
            z4 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z1 = z4 * FIX_1_144122806;
            z2 = z4 * FIX_0_437016024;
            tmp10 = z3 + z1;
            tmp11 = z3 - z2;

            tmp22 = JInt32.shr(z3 - ((z1 - z2) << 1), CONST_BITS - PASS1_BITS);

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

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) (tmp22 + tmp12);
            ws[wsptr + 8 * 7] = (int) (tmp22 - tmp12);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp23 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 10; ctr++) {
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

    /** {@code jpeg_idct_11x11}, {@code jidctint.c} lines 1606-1792. */
    static void jpegIdct11x11(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25;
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
            tmp10 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp10 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp10 += ONE << (CONST_BITS - PASS1_BITS - 1);

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            tmp20 = (z2 - z3) * FIX_2_546640132;
            tmp23 = (z2 - z1) * FIX_0_430815045;
            z4 = z1 + z3;
            tmp24 = z4 * -FIX_1_155664402;
            z4 -= z2;
            tmp25 = tmp10 + z4 * FIX_1_356927976;
            tmp21 = tmp20 + tmp23 + tmp25 - z2 * FIX_1_821790775;
            tmp20 += tmp25 + z3 * FIX_2_115825087;
            tmp23 += tmp25 - z1 * FIX_1_513598477;
            tmp24 += tmp25;
            tmp22 = tmp24 - z3 * FIX_0_788749120;
            tmp24 += z2 * FIX_1_944413522 - z1 * FIX_1_390975730;
            tmp25 = tmp10 - z4 * FIX_1_414213562;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp11 = z1 + z2;
            tmp14 = (tmp11 + z3 + z4) * FIX_0_398430003;
            tmp11 = tmp11 * FIX_0_887983902;
            tmp12 = (z1 + z3) * FIX_0_670361295;
            tmp13 = tmp14 + (z1 + z4) * FIX_0_366151574;
            tmp10 = tmp11 + tmp12 + tmp13 - z1 * FIX_0_923107866;
            z1 = tmp14 - (z2 + z3) * FIX_1_163011579;
            tmp11 += z1 + z2 * FIX_2_073276588;
            tmp12 += z1 - z3 * FIX_1_192193623;
            z1 = (z2 + z4) * -FIX_1_798248910;
            tmp11 += z1;
            tmp13 += z1 + z4 * FIX_2_102458632;
            tmp14 += z2 * -FIX_1_467221301 + z3 * FIX_1_001388905 - z4 * FIX_1_684843907;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp22 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp23 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 11; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp10 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp10 <<= CONST_BITS;

            z1 = (long) ws[wsptr + 2];
            z2 = (long) ws[wsptr + 4];
            z3 = (long) ws[wsptr + 6];

            tmp20 = (z2 - z3) * FIX_2_546640132;
            tmp23 = (z2 - z1) * FIX_0_430815045;
            z4 = z1 + z3;
            tmp24 = z4 * -FIX_1_155664402;
            z4 -= z2;
            tmp25 = tmp10 + z4 * FIX_1_356927976;
            tmp21 = tmp20 + tmp23 + tmp25 - z2 * FIX_1_821790775;
            tmp20 += tmp25 + z3 * FIX_2_115825087;
            tmp23 += tmp25 - z1 * FIX_1_513598477;
            tmp24 += tmp25;
            tmp22 = tmp24 - z3 * FIX_0_788749120;
            tmp24 += z2 * FIX_1_944413522 - z1 * FIX_1_390975730;
            tmp25 = tmp10 - z4 * FIX_1_414213562;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];

            tmp11 = z1 + z2;
            tmp14 = (tmp11 + z3 + z4) * FIX_0_398430003;
            tmp11 = tmp11 * FIX_0_887983902;
            tmp12 = (z1 + z3) * FIX_0_670361295;
            tmp13 = tmp14 + (z1 + z4) * FIX_0_366151574;
            tmp10 = tmp11 + tmp12 + tmp13 - z1 * FIX_0_923107866;
            z1 = tmp14 - (z2 + z3) * FIX_1_163011579;
            tmp11 += z1 + z2 * FIX_2_073276588;
            tmp12 += z1 - z3 * FIX_1_192193623;
            z1 = (z2 + z4) * -FIX_1_798248910;
            tmp11 += z1;
            tmp13 += z1 + z4 * FIX_2_102458632;
            tmp14 += z2 * -FIX_1_467221301 + z3 * FIX_1_001388905 - z4 * FIX_1_684843907;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_12x12}, {@code jidctint.c} lines 1803-2011. */
    static void jpegIdct12x12(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14, tmp15;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25;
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
            z3 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            z3 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            z3 += ONE << (CONST_BITS - PASS1_BITS - 1);

            z4 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z4 = z4 * FIX_1_224744871;

            tmp10 = z3 + z4;
            tmp11 = z3 - z4;

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z4 = z1 * FIX_1_366025404;
            z1 <<= CONST_BITS;
            z2 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];
            z2 <<= CONST_BITS;

            tmp12 = z1 - z2;

            tmp21 = z3 + tmp12;
            tmp24 = z3 - tmp12;

            tmp12 = z4 + z2;

            tmp20 = tmp10 + tmp12;
            tmp25 = tmp10 - tmp12;

            tmp12 = z4 - z1 - z2;

            tmp22 = tmp11 + tmp12;
            tmp23 = tmp11 - tmp12;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp11 = z2 * FIX_1_306562965;
            tmp14 = z2 * -FIX_0_541196100;

            tmp10 = z1 + z3;
            tmp15 = (tmp10 + z4) * FIX_0_860918669;
            tmp12 = tmp15 + tmp10 * FIX_0_261052384;
            tmp10 = tmp12 + tmp11 + z1 * FIX_0_280143716;
            tmp13 = (z3 + z4) * -FIX_1_045510580;
            tmp12 += tmp13 + tmp14 - z3 * FIX_1_478575242;
            tmp13 += tmp15 - tmp11 + z4 * FIX_1_586706681;
            tmp15 += tmp14 - z1 * FIX_0_676326758 - z4 * FIX_1_982889723;

            z1 -= z4;
            z2 -= z3;
            z3 = (z1 + z2) * FIX_0_541196100;
            tmp11 = z3 + z1 * FIX_0_765366865;
            tmp14 = z3 - z2 * FIX_1_847759065;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp22 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp23 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25 + tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp25 - tmp15, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 12; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z3 = (long) ws[wsptr] + PASS2_OFFSET;
            z3 <<= CONST_BITS;

            z4 = (long) ws[wsptr + 4];
            z4 = z4 * FIX_1_224744871;

            tmp10 = z3 + z4;
            tmp11 = z3 - z4;

            z1 = (long) ws[wsptr + 2];
            z4 = z1 * FIX_1_366025404;
            z1 <<= CONST_BITS;
            z2 = (long) ws[wsptr + 6];
            z2 <<= CONST_BITS;

            tmp12 = z1 - z2;

            tmp21 = z3 + tmp12;
            tmp24 = z3 - tmp12;

            tmp12 = z4 + z2;

            tmp20 = tmp10 + tmp12;
            tmp25 = tmp10 - tmp12;

            tmp12 = z4 - z1 - z2;

            tmp22 = tmp11 + tmp12;
            tmp23 = tmp11 - tmp12;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];

            tmp11 = z2 * FIX_1_306562965;
            tmp14 = z2 * -FIX_0_541196100;

            tmp10 = z1 + z3;
            tmp15 = (tmp10 + z4) * FIX_0_860918669;
            tmp12 = tmp15 + tmp10 * FIX_0_261052384;
            tmp10 = tmp12 + tmp11 + z1 * FIX_0_280143716;
            tmp13 = (z3 + z4) * -FIX_1_045510580;
            tmp12 += tmp13 + tmp14 - z3 * FIX_1_478575242;
            tmp13 += tmp15 - tmp11 + z4 * FIX_1_586706681;
            tmp15 += tmp14 - z1 * FIX_0_676326758 - z4 * FIX_1_982889723;

            z1 -= z4;
            z2 -= z3;
            z3 = (z1 + z2) * FIX_0_541196100;
            tmp11 = z3 + z1 * FIX_0_765366865;
            tmp14 = z3 - z2 * FIX_1_847759065;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 + tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 - tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
