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
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_0_899976223;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.FIX_2_562915447;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS1_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_BITS;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_15x15} and {@code jpeg_idct_16x16} of {@code jidctint.c} of IJG libjpeg 10. C
 * {@code INT32} values are {@code long}s narrowed through {@code JInt32}, so the results match C on both widths of C's
 * {@code long}; {@code range_limit} is an offset into the static {@code JdMaster.RANGE_LIMIT}. Unlike the C, every loop
 * counts with {@code ctr} alone and derives {@code inptr}, {@code quantptr} and {@code wsptr} from it instead of
 * advancing them, and every all-zero test ORs its terms into one comparison: the values are the C's, and C2 keeps one
 * index per loop and takes one branch per test.
 */
final class JIdctIntLargeC {
    private static final long FIX_0_437016024 = (long) (0.437016024 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_144122806 = (long) (1.144122806 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_337628990 = (long) (1.337628990 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_045680613 = (long) (0.045680613 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_439773946 = (long) (1.439773946 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_547059574 = (long) (0.547059574 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_399234004 = (long) (0.399234004 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_790569415 = (long) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_353553391 = (long) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_224744871 = (long) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_831253876 = (long) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_513743148 = (long) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_176250899 = (long) (2.176250899 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_344997024 = (long) (1.344997024 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_406466353 = (long) (1.406466353 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_457431844 = (long) (2.457431844 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_112434820 = (long) (1.112434820 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_575212477 = (long) (0.575212477 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_475753014 = (long) (0.475753014 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_869244010 = (long) (0.869244010 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_306562965 = (long) (1.306562965 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_275899379 = (long) (0.275899379 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_387039845 = (long) (1.387039845 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_601344887 = (long) (0.601344887 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_509795579 = (long) (0.509795579 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_353318001 = (long) (1.353318001 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_247225013 = (long) (1.247225013 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_093201867 = (long) (1.093201867 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_897167586 = (long) (0.897167586 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_666655658 = (long) (0.666655658 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_410524528 = (long) (0.410524528 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_2_286341144 = (long) (2.286341144 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_835730603 = (long) (1.835730603 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_138617169 = (long) (0.138617169 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_071888074 = (long) (0.071888074 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_125726048 = (long) (1.125726048 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_407403738 = (long) (1.407403738 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_0_766367282 = (long) (0.766367282 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_971951411 = (long) (1.971951411 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_1_065388962 = (long) (1.065388962 * (1 << CONST_BITS) + 0.5);
    private static final long FIX_3_141271809 = (long) (3.141271809 * (1 << CONST_BITS) + 0.5);

    private JIdctIntLargeC() {
    }

    /** {@code jpeg_idct_15x15}, {@code jidctint.c} lines 2486-2720. */
    static void jpegIdct15x15(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp10, tmp11, tmp12, tmp13, tmp14, tmp15, tmp16;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26, tmp27;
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

            tmp10 = z4 * FIX_0_437016024;
            tmp11 = z4 * FIX_1_144122806;

            tmp12 = z1 - tmp10;
            tmp13 = z1 + tmp11;
            z1 -= (tmp11 - tmp10) << 1;

            z4 = z2 - z3;
            z3 += z2;
            tmp10 = z3 * FIX_1_337628990;
            tmp11 = z4 * FIX_0_045680613;
            z2 = z2 * FIX_1_439773946;

            tmp20 = tmp13 + tmp10 + tmp11;
            tmp23 = tmp12 - tmp10 + tmp11 + z2;

            tmp10 = z3 * FIX_0_547059574;
            tmp11 = z4 * FIX_0_399234004;

            tmp25 = tmp13 - tmp10 - tmp11;
            tmp26 = tmp12 + tmp10 - tmp11 - z2;

            tmp10 = z3 * FIX_0_790569415;
            tmp11 = z4 * FIX_0_353553391;

            tmp21 = tmp12 + tmp10 + tmp11;
            tmp24 = tmp13 - tmp10 + tmp11;
            tmp11 += tmp11;
            tmp22 = z1 + tmp11;
            tmp27 = z1 - tmp11 - tmp11;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z4 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z3 = z4 * FIX_1_224744871;
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp13 = z2 - z4;
            tmp15 = (z1 + tmp13) * FIX_0_831253876;
            tmp11 = tmp15 + z1 * FIX_0_513743148;
            tmp14 = tmp15 - tmp13 * FIX_2_176250899;

            tmp13 = z2 * -FIX_0_831253876;
            tmp15 = z2 * -FIX_1_344997024;
            z2 = z1 - z4;
            tmp12 = z3 + z2 * FIX_1_406466353;

            tmp10 = tmp12 + z4 * FIX_2_457431844 - tmp15;
            tmp16 = tmp12 - z1 * FIX_1_112434820 + tmp13;
            tmp12 = z2 * FIX_1_224744871 - z3;
            z2 = (z1 + z4) * FIX_0_575212477;
            tmp13 += z2 + z1 * FIX_0_475753014 - z3;
            tmp15 += z2 - z4 * FIX_0_869244010 + z3;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 14] = (int) JInt32.shr(tmp20 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 13] = (int) JInt32.shr(tmp21 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (int) JInt32.shr(tmp22 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (int) JInt32.shr(tmp23 - tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (int) JInt32.shr(tmp24 - tmp14, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25 + tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp25 - tmp15, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp26 + tmp16, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp26 - tmp16, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp27, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 15; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z1 = (long) ws[wsptr] + PASS2_OFFSET;
            z1 <<= CONST_BITS;

            z2 = (long) ws[wsptr + 2];
            z3 = (long) ws[wsptr + 4];
            z4 = (long) ws[wsptr + 6];

            tmp10 = z4 * FIX_0_437016024;
            tmp11 = z4 * FIX_1_144122806;

            tmp12 = z1 - tmp10;
            tmp13 = z1 + tmp11;
            z1 -= (tmp11 - tmp10) << 1;

            z4 = z2 - z3;
            z3 += z2;
            tmp10 = z3 * FIX_1_337628990;
            tmp11 = z4 * FIX_0_045680613;
            z2 = z2 * FIX_1_439773946;

            tmp20 = tmp13 + tmp10 + tmp11;
            tmp23 = tmp12 - tmp10 + tmp11 + z2;

            tmp10 = z3 * FIX_0_547059574;
            tmp11 = z4 * FIX_0_399234004;

            tmp25 = tmp13 - tmp10 - tmp11;
            tmp26 = tmp12 + tmp10 - tmp11 - z2;

            tmp10 = z3 * FIX_0_790569415;
            tmp11 = z4 * FIX_0_353553391;

            tmp21 = tmp12 + tmp10 + tmp11;
            tmp24 = tmp13 - tmp10 + tmp11;
            tmp11 += tmp11;
            tmp22 = z1 + tmp11;
            tmp27 = z1 - tmp11 - tmp11;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z4 = (long) ws[wsptr + 5];
            z3 = z4 * FIX_1_224744871;
            z4 = (long) ws[wsptr + 7];

            tmp13 = z2 - z4;
            tmp15 = (z1 + tmp13) * FIX_0_831253876;
            tmp11 = tmp15 + z1 * FIX_0_513743148;
            tmp14 = tmp15 - tmp13 * FIX_2_176250899;

            tmp13 = z2 * -FIX_0_831253876;
            tmp15 = z2 * -FIX_1_344997024;
            z2 = z1 - z4;
            tmp12 = z3 + z2 * FIX_1_406466353;

            tmp10 = tmp12 + z4 * FIX_2_457431844 - tmp15;
            tmp16 = tmp12 - z1 * FIX_1_112434820 + tmp13;
            tmp12 = z2 * FIX_1_224744871 - z3;
            z2 = (z1 + z4) * FIX_0_575212477;
            tmp13 += z2 + z1 * FIX_0_475753014 - z3;
            tmp15 += z2 - z4 * FIX_0_869244010 + z3;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 14] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp14, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 + tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 - tmp15, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 + tmp16, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 - tmp16, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp27, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_16x16}, {@code jidctint.c} lines 2731-2985. */
    static void jpegIdct16x16(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        long tmp0, tmp1, tmp2, tmp3, tmp10, tmp11, tmp12, tmp13;
        long tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26, tmp27;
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
            // Not in the C: a column whose AC terms are all zero gives the same value at all 16 outputs, the one the
            // full path below computes, since every term it adds to tmp0 is then zero.
            if ((coef[inptr + DCTSIZE * 1] | coef[inptr + DCTSIZE * 2] | coef[inptr + DCTSIZE * 3]
                    | coef[inptr + DCTSIZE * 4] | coef[inptr + DCTSIZE * 5] | coef[inptr + DCTSIZE * 6]
                    | coef[inptr + DCTSIZE * 7]) == 0) {
                tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
                tmp0 <<= CONST_BITS;
                tmp0 += ONE << (CONST_BITS - PASS1_BITS - 1);
                int dcval = (int) JInt32.shr(tmp0, CONST_BITS - PASS1_BITS);
                for (int k = 0; k < 16; k++) {
                    ws[wsptr + 8 * k] = dcval;
                }
                continue;
            }

            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp0 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp0 += ONE << (CONST_BITS - PASS1_BITS - 1);

            z1 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            tmp1 = z1 * FIX_1_306562965;
            tmp2 = z1 * FIX_0_541196100;

            tmp10 = tmp0 + tmp1;
            tmp11 = tmp0 - tmp1;
            tmp12 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];
            z3 = z1 - z2;
            z4 = z3 * FIX_0_275899379;
            z3 = z3 * FIX_1_387039845;

            tmp0 = z3 + z2 * FIX_2_562915447;
            tmp1 = z4 + z1 * FIX_0_899976223;
            tmp2 = z3 - z1 * FIX_0_601344887;
            tmp3 = z4 - z2 * FIX_0_509795579;

            tmp20 = tmp10 + tmp0;
            tmp27 = tmp10 - tmp0;
            tmp21 = tmp12 + tmp1;
            tmp26 = tmp12 - tmp1;
            tmp22 = tmp13 + tmp2;
            tmp25 = tmp13 - tmp2;
            tmp23 = tmp11 + tmp3;
            tmp24 = tmp11 - tmp3;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            z4 = coef[inptr + DCTSIZE * 7] * quant[quantptr + DCTSIZE * 7];

            tmp11 = z1 + z3;

            tmp1 = (z1 + z2) * FIX_1_353318001;
            tmp2 = tmp11 * FIX_1_247225013;
            tmp3 = (z1 + z4) * FIX_1_093201867;
            tmp10 = (z1 - z4) * FIX_0_897167586;
            tmp11 = tmp11 * FIX_0_666655658;
            tmp12 = (z1 - z2) * FIX_0_410524528;
            tmp0 = tmp1 + tmp2 + tmp3 - z1 * FIX_2_286341144;
            tmp13 = tmp10 + tmp11 + tmp12 - z1 * FIX_1_835730603;
            z1 = (z2 + z3) * FIX_0_138617169;
            tmp1 += z1 + z2 * FIX_0_071888074;
            tmp2 += z1 - z3 * FIX_1_125726048;
            z1 = (z3 - z2) * FIX_1_407403738;
            tmp11 += z1 - z3 * FIX_0_766367282;
            tmp12 += z1 + z2 * FIX_1_971951411;
            z2 += z4;
            z1 = z2 * -FIX_0_666655658;
            tmp1 += z1;
            tmp3 += z1 + z4 * FIX_1_065388962;
            z2 = z2 * -FIX_1_247225013;
            tmp10 += z2 + z4 * FIX_3_141271809;
            tmp12 += z2;
            z2 = (z3 + z4) * -FIX_1_353318001;
            tmp2 += z2;
            tmp3 += z2;
            z2 = (z4 - z3) * FIX_0_410524528;
            tmp10 += z2;
            tmp11 += z2;

            ws[wsptr + 8 * 0] = (int) JInt32.shr(tmp20 + tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 15] = (int) JInt32.shr(tmp20 - tmp0, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (int) JInt32.shr(tmp21 + tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 14] = (int) JInt32.shr(tmp21 - tmp1, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (int) JInt32.shr(tmp22 + tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 13] = (int) JInt32.shr(tmp22 - tmp2, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (int) JInt32.shr(tmp23 + tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (int) JInt32.shr(tmp23 - tmp3, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (int) JInt32.shr(tmp24 + tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (int) JInt32.shr(tmp24 - tmp10, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (int) JInt32.shr(tmp25 + tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (int) JInt32.shr(tmp25 - tmp11, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (int) JInt32.shr(tmp26 + tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (int) JInt32.shr(tmp26 - tmp12, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (int) JInt32.shr(tmp27 + tmp13, CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (int) JInt32.shr(tmp27 - tmp13, CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 16; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = (long) ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;

            z1 = (long) ws[wsptr + 4];
            tmp1 = z1 * FIX_1_306562965;
            tmp2 = z1 * FIX_0_541196100;

            tmp10 = tmp0 + tmp1;
            tmp11 = tmp0 - tmp1;
            tmp12 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;

            z1 = (long) ws[wsptr + 2];
            z2 = (long) ws[wsptr + 6];
            z3 = z1 - z2;
            z4 = z3 * FIX_0_275899379;
            z3 = z3 * FIX_1_387039845;

            tmp0 = z3 + z2 * FIX_2_562915447;
            tmp1 = z4 + z1 * FIX_0_899976223;
            tmp2 = z3 - z1 * FIX_0_601344887;
            tmp3 = z4 - z2 * FIX_0_509795579;

            tmp20 = tmp10 + tmp0;
            tmp27 = tmp10 - tmp0;
            tmp21 = tmp12 + tmp1;
            tmp26 = tmp12 - tmp1;
            tmp22 = tmp13 + tmp2;
            tmp25 = tmp13 - tmp2;
            tmp23 = tmp11 + tmp3;
            tmp24 = tmp11 - tmp3;

            z1 = (long) ws[wsptr + 1];
            z2 = (long) ws[wsptr + 3];
            z3 = (long) ws[wsptr + 5];
            z4 = (long) ws[wsptr + 7];

            tmp11 = z1 + z3;

            tmp1 = (z1 + z2) * FIX_1_353318001;
            tmp2 = tmp11 * FIX_1_247225013;
            tmp3 = (z1 + z4) * FIX_1_093201867;
            tmp10 = (z1 - z4) * FIX_0_897167586;
            tmp11 = tmp11 * FIX_0_666655658;
            tmp12 = (z1 - z2) * FIX_0_410524528;
            tmp0 = tmp1 + tmp2 + tmp3 - z1 * FIX_2_286341144;
            tmp13 = tmp10 + tmp11 + tmp12 - z1 * FIX_1_835730603;
            z1 = (z2 + z3) * FIX_0_138617169;
            tmp1 += z1 + z2 * FIX_0_071888074;
            tmp2 += z1 - z3 * FIX_1_125726048;
            z1 = (z3 - z2) * FIX_1_407403738;
            tmp11 += z1 - z3 * FIX_0_766367282;
            tmp12 += z1 + z2 * FIX_1_971951411;
            z2 += z4;
            z1 = z2 * -FIX_0_666655658;
            tmp1 += z1;
            tmp3 += z1 + z4 * FIX_1_065388962;
            z2 = z2 * -FIX_1_247225013;
            tmp10 += z2 + z4 * FIX_3_141271809;
            tmp12 += z2;
            z2 = (z3 + z4) * -FIX_1_353318001;
            tmp2 += z2;
            tmp3 += z2;
            z2 = (z4 - z3) * FIX_0_410524528;
            tmp10 += z2;
            tmp11 += z2;

            outptr[outCol] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 + tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 15] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp20 - tmp0, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 + tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 14] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp21 - tmp1, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 + tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp22 - tmp2, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 + tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp23 - tmp3, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 + tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp24 - tmp10, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 + tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp25 - tmp11, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 + tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp26 - tmp12, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp27 + tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((int) JInt32.shr(tmp27 - tmp13, CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
