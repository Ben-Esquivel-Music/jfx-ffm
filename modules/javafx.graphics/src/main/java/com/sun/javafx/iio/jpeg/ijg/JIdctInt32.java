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

/**
 * Port of the kernel {@code jpeg_idct_islow} of {@code jidctint.c} of IJG libjpeg 10 where C's {@code long}, and so
 * {@code INT32}, has 32 bits (Windows): the statements of {@code JIdctInt} with {@code int} temporaries, which wrap and
 * shift exactly as the C's 32-bit {@code INT32} does. {@code JIdctInt.inverseDct} runs these kernels when
 * {@code JInt32.IS_32} is true.
 */
final class JIdctInt32 {
    static final int FIX_0_298631336 = 2446;
    static final int FIX_0_390180644 = 3196;
    static final int FIX_0_541196100 = 4433;
    static final int FIX_0_765366865 = 6270;
    static final int FIX_0_899976223 = 7373;
    static final int FIX_1_175875602 = 9633;
    static final int FIX_1_501321110 = 12299;
    static final int FIX_1_847759065 = 15137;
    static final int FIX_1_961570560 = 16069;
    static final int FIX_2_053119869 = 16819;
    static final int FIX_2_562915447 = 20995;
    static final int FIX_3_072711026 = 25172;

    static final int PASS2_OFFSET = (RANGE_CENTER << PASS2_BITS) + (1 << (PASS2_BITS - 1));

    private JIdctInt32() {
    }

    /** {@code jpeg_idct_islow}, {@code jidctint.c} lines 191-455. */
    static void jpegIdctIslow(int[] quant, short[] coef, int coefOff, byte[][] out, int outRow, int outCol, int[] ws) {
        int tmp0, tmp1, tmp2, tmp3;
        int tmp10, tmp11, tmp12, tmp13;
        int z1, z2, z3;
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

        for (ctr = 0; ctr < DCTSIZE; ctr++) {
            wsptr = ctr * DCTSIZE;
            outptr = out[outRow + ctr];

            // Add range center and fudge factor for final descale and range-limit.
            z2 = ws[wsptr] + PASS2_OFFSET;

            // Rows whose AC terms are all zero are rarer here (5% to 10%), but still worth the test.
            if ((ws[wsptr + 1] | ws[wsptr + 2] | ws[wsptr + 3] | ws[wsptr + 4] | ws[wsptr + 5] | ws[wsptr + 6]
                    | ws[wsptr + 7]) == 0) {
                byte dcval = JdMaster.RANGE_LIMIT[rangeLimit + (z2 >> PASS2_BITS & RANGE_MASK)];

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

            z3 = ws[wsptr + 4];
            z2 <<= CONST_BITS;
            z3 <<= CONST_BITS;

            tmp0 = z2 + z3;
            tmp1 = z2 - z3;

            z2 = ws[wsptr + 2];
            z3 = ws[wsptr + 6];

            z1 = (z2 + z3) * FIX_0_541196100;
            tmp2 = z1 + z2 * FIX_0_765366865;
            tmp3 = z1 - z3 * FIX_1_847759065;

            tmp10 = tmp0 + tmp2;
            tmp13 = tmp0 - tmp2;
            tmp11 = tmp1 + tmp3;
            tmp12 = tmp1 - tmp3;

            tmp0 = ws[wsptr + 7];
            tmp1 = ws[wsptr + 5];
            tmp2 = ws[wsptr + 3];
            tmp3 = ws[wsptr + 1];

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
                    + ((tmp10 + tmp3) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 7] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp10 - tmp3) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 1] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 + tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 6] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp11 - tmp2) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 2] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 + tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 5] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp12 - tmp1) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 3] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp13 + tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
            outptr[outCol + 4] = JdMaster.RANGE_LIMIT[rangeLimit
                    + ((tmp13 - tmp0) >> (CONST_BITS + PASS2_BITS) & RANGE_MASK)];
        }
    }
}
