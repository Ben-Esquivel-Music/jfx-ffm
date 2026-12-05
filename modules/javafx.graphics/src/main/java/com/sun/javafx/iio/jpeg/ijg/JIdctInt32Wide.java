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
 * Port of the kernels {@code jpeg_idct_16x8} to {@code jpeg_idct_12x6} of {@code jidctint.c} of IJG libjpeg 10 where
 * C's {@code long}, and so {@code INT32}, has 32 bits (Windows): the statements of {@code JIdctIntWide} with
 * {@code int} temporaries, which wrap and shift exactly as the C's 32-bit {@code INT32} does.
 * {@code JIdctInt.inverseDct} runs these kernels when {@code JInt32.IS_32} is true.
 */
final class JIdctInt32Wide {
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
    private static final int FIX_1_105676686 = (int) (1.105676686 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_273079590 = (int) (0.273079590 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_719280954 = (int) (1.719280954 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_334852607 = (int) (1.334852607 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_197448846 = (int) (1.197448846 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_126980169 = (int) (1.126980169 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_752406978 = (int) (0.752406978 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_061150426 = (int) (1.061150426 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_467085129 = (int) (0.467085129 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_158341681 = (int) (0.158341681 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_424103948 = (int) (0.424103948 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_2_373959773 = (int) (2.373959773 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_405321284 = (int) (1.405321284 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_6906431334 = (int) (1.6906431334 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_674957567 = (int) (0.674957567 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_707106781 = (int) (0.707106781 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_224744871 = (int) (1.224744871 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_366025404 = (int) (0.366025404 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_366025404 = (int) (1.366025404 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_860918669 = (int) (0.860918669 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_261052384 = (int) (0.261052384 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_280143716 = (int) (0.280143716 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_045510580 = (int) (1.045510580 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_478575242 = (int) (1.478575242 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_586706681 = (int) (1.586706681 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_0_676326758 = (int) (0.676326758 * (1 << CONST_BITS) + 0.5);
    private static final int FIX_1_982889723 = (int) (1.982889723 * (1 << CONST_BITS) + 0.5);

    private JIdctInt32Wide() {
    }

    /** {@code jpeg_idct_16x8}, {@code jidctint.c} lines 2995-3267. */
    static void jpegIdct16x8(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp3, tmp10, tmp11, tmp12, tmp13;
        int tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26, tmp27;
        int z1, z2, z3, z4;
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

            ws[wsptr + DCTSIZE * 0] = (tmp10 + tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 7] = (tmp10 - tmp3) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 1] = (tmp11 + tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 6] = (tmp11 - tmp2) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 2] = (tmp12 + tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 5] = (tmp12 - tmp1) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 3] = (tmp13 + tmp0) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + DCTSIZE * 4] = (tmp13 - tmp0) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 8; ctr++) {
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

    /** {@code jpeg_idct_14x7}, {@code jidctint.c} lines 3277-3467. */
    static void jpegIdct14x7(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp10, tmp11, tmp12, tmp13, tmp14, tmp15, tmp16;
        int tmp20, tmp21, tmp22, tmp23, tmp24, tmp25, tmp26;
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
            tmp23 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp23 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp23 += 1 << (CONST_BITS - PASS1_BITS - 1);

            z1 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            z2 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            z3 = coef[inptr + DCTSIZE * 6] * quant[quantptr + DCTSIZE * 6];

            tmp20 = (z2 - z3) * FIX_0_881747734;
            tmp22 = (z1 - z2) * FIX_0_314692123;
            tmp21 = tmp20 + tmp22 + tmp23 - z2 * FIX_1_841218003;
            tmp10 = z1 + z3;
            z2 -= tmp10;
            tmp10 = tmp10 * FIX_1_274162392 + tmp23;
            tmp20 += tmp10 - z3 * FIX_0_077722536;
            tmp22 += tmp10 - z1 * FIX_2_470602249;
            tmp23 += z2 * FIX_1_414213562;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];

            tmp11 = (z1 + z2) * FIX_0_935414347;
            tmp12 = (z1 - z2) * FIX_0_170262339;
            tmp10 = tmp11 - tmp12;
            tmp11 += tmp12;
            tmp12 = (z2 + z3) * -FIX_1_378756276;
            tmp11 += tmp12;
            z2 = (z1 + z3) * FIX_0_613604268;
            tmp10 += z2;
            tmp12 += z2 + z3 * FIX_1_870828693;

            ws[wsptr + 8 * 0] = (tmp20 + tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 6] = (tmp20 - tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = (tmp21 + tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (tmp21 - tmp11) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 2] = (tmp22 + tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 4] = (tmp22 - tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = tmp23 >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 7; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z1 = ws[wsptr] + PASS2_OFFSET;
            z1 <<= CONST_BITS;
            z4 = ws[wsptr + 4];
            z2 = z4 * FIX_1_274162392;
            z3 = z4 * FIX_0_314692123;
            z4 = z4 * FIX_0_881747734;

            tmp10 = z1 + z2;
            tmp11 = z1 + z3;
            tmp12 = z1 - z4;

            tmp23 = z1 - ((z2 + z3 - z4) << 1);

            z1 = ws[wsptr + 2];
            z2 = ws[wsptr + 6];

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

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z3 = ws[wsptr + 5];
            z4 = ws[wsptr + 7];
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
                    + ((tmp20 + tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 13] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp20 - tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 + tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 12] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 - tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 + tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 - tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 + tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 - tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 + tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 - tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 + tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 - tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 + tmp16) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp26 - tmp16) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }

    /** {@code jpeg_idct_12x6}, {@code jidctint.c} lines 3477-3652. */
    static void jpegIdct12x6(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp10, tmp11, tmp12, tmp13, tmp14, tmp15;
        int tmp20, tmp21, tmp22, tmp23, tmp24, tmp25;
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
            tmp10 = coef[inptr + DCTSIZE * 0] * quant[quantptr + DCTSIZE * 0];
            tmp10 <<= CONST_BITS;
            // Add fudge factor here for final descale.
            tmp10 += 1 << (CONST_BITS - PASS1_BITS - 1);
            tmp12 = coef[inptr + DCTSIZE * 4] * quant[quantptr + DCTSIZE * 4];
            tmp20 = tmp12 * FIX_0_707106781;
            tmp11 = tmp10 + tmp20;
            tmp21 = (tmp10 - tmp20 - tmp20) >> (CONST_BITS - PASS1_BITS);
            tmp20 = coef[inptr + DCTSIZE * 2] * quant[quantptr + DCTSIZE * 2];
            tmp10 = tmp20 * FIX_1_224744871;
            tmp20 = tmp11 + tmp10;
            tmp22 = tmp11 - tmp10;

            z1 = coef[inptr + DCTSIZE * 1] * quant[quantptr + DCTSIZE * 1];
            z2 = coef[inptr + DCTSIZE * 3] * quant[quantptr + DCTSIZE * 3];
            z3 = coef[inptr + DCTSIZE * 5] * quant[quantptr + DCTSIZE * 5];
            tmp11 = (z1 + z3) * FIX_0_366025404;
            tmp10 = tmp11 + ((z1 + z2) << CONST_BITS);
            tmp12 = tmp11 + ((z3 - z2) << CONST_BITS);
            tmp11 = (z1 - z2 - z3) << PASS1_BITS;

            ws[wsptr + 8 * 0] = (tmp20 + tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 5] = (tmp20 - tmp10) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 1] = tmp21 + tmp11;
            ws[wsptr + 8 * 4] = tmp21 - tmp11;
            ws[wsptr + 8 * 2] = (tmp22 + tmp12) >> (CONST_BITS - PASS1_BITS);
            ws[wsptr + 8 * 3] = (tmp22 - tmp12) >> (CONST_BITS - PASS1_BITS);
        }

        for (ctr = 0; ctr < 6; ctr++) {
            wsptr = ctr * 8;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z3 = ws[wsptr] + PASS2_OFFSET;
            z3 <<= CONST_BITS;

            z4 = ws[wsptr + 4];
            z4 = z4 * FIX_1_224744871;

            tmp10 = z3 + z4;
            tmp11 = z3 - z4;

            z1 = ws[wsptr + 2];
            z4 = z1 * FIX_1_366025404;
            z1 <<= CONST_BITS;
            z2 = ws[wsptr + 6];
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

            z1 = ws[wsptr + 1];
            z2 = ws[wsptr + 3];
            z3 = ws[wsptr + 5];
            z4 = ws[wsptr + 7];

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
                    + ((tmp20 + tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 11] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp20 - tmp10) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 + tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 10] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp21 - tmp11) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 + tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 9] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp22 - tmp12) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 + tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 8] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp23 - tmp13) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 + tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp24 - tmp14) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 + tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp25 - tmp15) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
