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
 * jddctmgr.c:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * Modified 2002-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_10X10;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_10X5;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_11X11;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_12X12;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_12X6;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_13X13;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_14X14;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_14X7;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_15X15;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_16X16;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_16X8;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_1X1;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_1X2;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_2X1;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_2X2;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_2X4;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_3X3;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_3X6;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_4X2;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_4X4;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_4X8;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_5X10;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_5X5;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_6X12;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_6X3;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_6X6;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_7X14;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_7X7;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_8X16;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_8X4;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_9X9;
import static com.sun.javafx.iio.jpeg.ijg.JIdctInt.IDCT_ISLOW;

/**
 * Port of {@code jddctmgr.c} of IJG libjpeg 10: selects the inverse DCT of each component and builds its
 * multiplier table. Only the ISLOW tables are compiled in; every scaled kernel uses them as well.
 */
final class JdDctMgr {

    /** The IDCT method each multiplier table is set up for, or -1 when it is not set up yet. */
    final int[] curMethod = new int[JConsts.MAX_COMPONENTS];
    /** The {@code inverse_DCT[]} method of each component, as a {@code JIdctInt.IDCT_*} selector. */
    final int[] idctMethod = new int[JConsts.MAX_COMPONENTS];
    /** The kernels' {@code int workspace[]}, the largest of which is 8 x 16. */
    final int[] workspace = new int[8 * 16];
    /** The {@code INT32 workspace[]} of the 4x2 and 2x4 kernels. */
    final long[] workspace32 = new long[8];

    /** {@code start_pass}: chooses each component's kernel and fills its multiplier table. */
    void startPass(JpegDecompress cinfo) {
        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            int methodPtr;
            int method;
            switch ((compptr.dctHScaledSize << 8) + compptr.dctVScaledSize) {
                case (1 << 8) + 1 -> methodPtr = IDCT_1X1;
                case (2 << 8) + 2 -> methodPtr = IDCT_2X2;
                case (3 << 8) + 3 -> methodPtr = IDCT_3X3;
                case (4 << 8) + 4 -> methodPtr = IDCT_4X4;
                case (5 << 8) + 5 -> methodPtr = IDCT_5X5;
                case (6 << 8) + 6 -> methodPtr = IDCT_6X6;
                case (7 << 8) + 7 -> methodPtr = IDCT_7X7;
                case (9 << 8) + 9 -> methodPtr = IDCT_9X9;
                case (10 << 8) + 10 -> methodPtr = IDCT_10X10;
                case (11 << 8) + 11 -> methodPtr = IDCT_11X11;
                case (12 << 8) + 12 -> methodPtr = IDCT_12X12;
                case (13 << 8) + 13 -> methodPtr = IDCT_13X13;
                case (14 << 8) + 14 -> methodPtr = IDCT_14X14;
                case (15 << 8) + 15 -> methodPtr = IDCT_15X15;
                case (16 << 8) + 16 -> methodPtr = IDCT_16X16;
                case (16 << 8) + 8 -> methodPtr = IDCT_16X8;
                case (14 << 8) + 7 -> methodPtr = IDCT_14X7;
                case (12 << 8) + 6 -> methodPtr = IDCT_12X6;
                case (10 << 8) + 5 -> methodPtr = IDCT_10X5;
                case (8 << 8) + 4 -> methodPtr = IDCT_8X4;
                case (6 << 8) + 3 -> methodPtr = IDCT_6X3;
                case (4 << 8) + 2 -> methodPtr = IDCT_4X2;
                case (2 << 8) + 1 -> methodPtr = IDCT_2X1;
                case (8 << 8) + 16 -> methodPtr = IDCT_8X16;
                case (7 << 8) + 14 -> methodPtr = IDCT_7X14;
                case (6 << 8) + 12 -> methodPtr = IDCT_6X12;
                case (5 << 8) + 10 -> methodPtr = IDCT_5X10;
                case (4 << 8) + 8 -> methodPtr = IDCT_4X8;
                case (3 << 8) + 6 -> methodPtr = IDCT_3X6;
                case (2 << 8) + 4 -> methodPtr = IDCT_2X4;
                case (1 << 8) + 2 -> methodPtr = IDCT_1X2;
                case (JConsts.DCTSIZE << 8) + JConsts.DCTSIZE -> methodPtr = IDCT_ISLOW;
                default -> throw cinfo.err.errexit2(JError.JERR_BAD_DCTSIZE,
                        compptr.dctHScaledSize, compptr.dctVScaledSize);
            }
            method = JConsts.JDCT_ISLOW;
            idctMethod[ci] = methodPtr;

            // A component without a saved quantization table yet keeps its all-zero multipliers: its
            // coefficients are all zero too.
            if (!compptr.componentNeeded || curMethod[ci] == method) {
                continue;
            }
            JQuantTbl qtbl = compptr.quantTable;
            if (qtbl == null) {
                continue;
            }
            curMethod[ci] = method;
            int[] ismtbl = compptr.dctTable;
            for (int i = 0; i < JConsts.DCTSIZE2; i++) {
                ismtbl[i] = qtbl.quantval[i];
            }
        }
    }

    /** {@code jinit_inverse_dct}. */
    static void jinitInverseDct(JpegDecompress cinfo) {
        JdDctMgr idct = new JdDctMgr();
        cinfo.idct = idct;

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            compptr.dctTable = new int[JConsts.DCTSIZE2];
            idct.curMethod[ci] = -1;
        }
    }
}
