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
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_0_899976223;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.FIX_2_562915447;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt32.PASS2_OFFSET;

/**
 * Port of the kernels {@code jpeg_idct_15x15} and {@code jpeg_idct_16x16} of {@code jidctint.c} of IJG libjpeg 10 where
 * C's {@code long}, and so {@code INT32}, has 32 bits (Windows): the statements of {@code JIdctIntLargeC} with
 * {@code int} temporaries, which wrap and shift exactly as the C's 32-bit {@code INT32} does.
 * {@code JIdctInt.inverseDct} runs these kernels when {@code JInt32.IS_32} is true.
 */
final class JIdctInt32LargeC {
    private static final int FIX_0_437016024 = (int) (0.437016024 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_144122806 = (int) (1.144122806 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_337628990 = (int) (1.337628990 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_045680613 = (int) (0.045680613 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_439773946 = (int) (1.439773946 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_547059574 = (int) (0.547059574 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_399234004 = (int) (0.399234004 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_790569415 = (int) (0.790569415 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_353553391 = (int) (0.353553391 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_224744871 = (int) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_831253876 = (int) (0.831253876 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_513743148 = (int) (0.513743148 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_176250899 = (int) (2.176250899 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_344997024 = (int) (1.344997024 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_406466353 = (int) (1.406466353 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_457431844 = (int) (2.457431844 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_112434820 = (int) (1.112434820 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_575212477 = (int) (0.575212477 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_475753014 = (int) (0.475753014 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_869244010 = (int) (0.869244010 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_306562965 = (int) (1.306562965 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_275899379 = (int) (0.275899379 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_387039845 = (int) (1.387039845 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_601344887 = (int) (0.601344887 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_509795579 = (int) (0.509795579 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_353318001 = (int) (1.353318001 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_247225013 = (int) (1.247225013 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_093201867 = (int) (1.093201867 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_897167586 = (int) (0.897167586 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_666655658 = (int) (0.666655658 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_410524528 = (int) (0.410524528 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_286341144 = (int) (2.286341144 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_835730603 = (int) (1.835730603 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_138617169 = (int) (0.138617169 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_071888074 = (int) (0.071888074 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_125726048 = (int) (1.125726048 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_407403738 = (int) (1.407403738 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_766367282 = (int) (0.766367282 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_971951411 = (int) (1.971951411 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_065388962 = (int) (1.065388962 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_3_141271809 = (int) (3.141271809 * (1 << CONST_BITS) + 0.5);

    private JIdctInt32LargeC() {
    }

    /** {@code jpeg_idct_15x15}, {@code jidctint.c} lines 2486-2720. */
    static void jpegIdct15x15(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp10, tmp11, tmp12, tmp13, tmp14, tmp15, tmp16;
        int tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26, tmp27;
        int z1, z2, z3, z4;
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
            z1 += 1 << (CONST_BITS - PASS1_BITS - 1);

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

            ws[wsptr + 8 * 0] = (tmp20 + tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 14] = (tmp20 - tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (tmp21 + tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 13] = (tmp21 - tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (tmp22 + tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (tmp22 - tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (tmp23 + tmp13) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (tmp23 - tmp13) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (tmp24 + tmp14) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (tmp24 - tmp14) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (tmp25 + tmp15) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (tmp25 - tmp15) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (tmp26 + tmp16) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (tmp26 - tmp16) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = tmp27 >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 15; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z1 = ws[wsptr] + PASS2_OFFSET;
            z1 <<= CONST_BITS;

            z2 = ws[wsptr + 2];
            z3 = ws[wsptr + 4];
            z4 = ws[wsptr + 6];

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

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z4 = ws[wsptr + 5];
            z3 = z4 * FIX_1_224744871;
            z4 = ws[wsptr + 7];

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
                    + ((tmp20 + tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 14] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp20 - tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 + tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 - tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 + tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 - tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 + tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 - tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 + tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 - tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 + tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 - tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 + tmp16) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 - tmp16) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + (tmp27 >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_16x16}, {@code jidctint.c} lines 2731-2985. */
    static void jpegIdct16x16(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp3, tmp10, tmp11, tmp12, tmp13;
        int tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26, tmp27;
        int z1, z2, z3, z4;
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
                tmp0 += 1 << (CONST_BITS - PASS1_BITS - 1);
                int dcval = tmp0 >> (CONST_BITS - PASS1_BITS);
                for (int k = 0; k < 16; k++) {
                    ws[wsptr + 8 * k] = dcval;
                }
                continue;
            }

            tmp0 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp0 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp0 += 1 << (CONST_BITS - PASS1_BITS - 1);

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

            ws[wsptr + 8 * 0] = (tmp20 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 15] = (tmp20 - tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (tmp21 + tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 14] = (tmp21 - tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (tmp22 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 13] = (tmp22 - tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (tmp23 + tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 12] = (tmp23 - tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (tmp24 + tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 11] = (tmp24 - tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (tmp25 + tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 10] = (tmp25 - tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (tmp26 + tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 9] = (tmp26 - tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 7] = (tmp27 + tmp13) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 8] = (tmp27 - tmp13) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 16; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            tmp0 = ws[wsptr] + PASS2_OFFSET;
            tmp0 <<= CONST_BITS;

            z1 = ws[wsptr + 4];
            tmp1 = z1 * FIX_1_306562965;
            tmp2 = z1 * FIX_0_541196100;

            tmp10 = tmp0 + tmp1;
            tmp11 = tmp0 - tmp1;
            tmp12 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;

            z1 = ws[wsptr + 2];
            z2 = ws[wsptr + 6];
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

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z3 = ws[wsptr + 5];
            z4 = ws[wsptr + 7];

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
                    + ((tmp20 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 15] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp20 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 + tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 14] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 - tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 + tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 - tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 + tmp3) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 - tmp3) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 + tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 - tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 + tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 - tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 + tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 - tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp27 + tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp27 - tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
