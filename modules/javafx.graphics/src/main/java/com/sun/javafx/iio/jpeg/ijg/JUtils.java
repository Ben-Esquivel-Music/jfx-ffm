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
 * jutils.c:
 * Copyright (C) 1991-1996, Thomas G. Lane.
 * Modified 2009-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/** Port of {@code jutils.c} of IJG libjpeg 10. {@code jzero_far} is compiled out. */
final class JUtils {

    /*
     * jpeg_natural_order[i] is the natural-order position of the i'th element of zigzag order. Corrupt data
     * can make the Huffman decoders index past the end (a zero run reaching beyond the block); the 16 extra
     * entries of 63 keep such a store inside the block without an inner-loop test.
     */
    static final int[] jpeg_natural_order = {
         0,  1,  8, 16,  9,  2,  3, 10,
        17, 24, 32, 25, 18, 11,  4,  5,
        12, 19, 26, 33, 40, 48, 41, 34,
        27, 20, 13,  6,  7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36,
        29, 22, 15, 23, 30, 37, 44, 51,
        58, 59, 52, 45, 38, 31, 39, 46,
        53, 60, 61, 54, 47, 55, 62, 63,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order7 = {
         0,  1,  8, 16,  9,  2,  3, 10,
        17, 24, 32, 25, 18, 11,  4,  5,
        12, 19, 26, 33, 40, 48, 41, 34,
        27, 20, 13,  6, 14, 21, 28, 35,
        42, 49, 50, 43, 36, 29, 22, 30,
        37, 44, 51, 52, 45, 38, 46, 53,
        54,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order6 = {
         0,  1,  8, 16,  9,  2,  3, 10,
        17, 24, 32, 25, 18, 11,  4,  5,
        12, 19, 26, 33, 40, 41, 34, 27,
        20, 13, 21, 28, 35, 42, 43, 36,
        29, 37, 44, 45,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order5 = {
         0,  1,  8, 16,  9,  2,  3, 10,
        17, 24, 32, 25, 18, 11,  4, 12,
        19, 26, 33, 34, 27, 20, 28, 35,
        36,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order4 = {
         0,  1,  8, 16,  9,  2,  3, 10,
        17, 24, 25, 18, 11, 19, 26, 27,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order3 = {
         0,  1,  8, 16,  9,  2, 10, 17,
        18,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    static final int[] jpeg_natural_order2 = {
         0,  1,  8,  9,
        63, 63, 63, 63, 63, 63, 63, 63,
        63, 63, 63, 63, 63, 63, 63, 63
    };

    private JUtils() {
    }

    /** {@code jdiv_round_up}: ceil(a / b), for a >= 0 and b > 0. */
    static long jdivRoundUp(long a, long b) {
        return (a + b - 1L) / b;
    }

    /** {@code jround_up}: a rounded up to the next multiple of b, for a >= 0 and b > 0. */
    static long jroundUp(long a, long b) {
        a += b - 1L;
        return a - (a % b);
    }

    /**
     * {@code jcopy_sample_rows}: copies {@code numRows} rows of {@code numCols} samples, one row after the other,
     * so that overlapping ranges duplicate rows.
     */
    static void jcopySampleRows(byte[][] inputArray, int inputRow, byte[][] outputArray, int outputRow,
            int numRows, int numCols) {
        for (int row = numRows; row > 0; row--) {
            System.arraycopy(inputArray[inputRow++], 0, outputArray[outputRow++], 0, numCols);
        }
    }

    /** {@code jcopy_block_row}: copies {@code numBlocks} blocks of coefficients. */
    static void jcopyBlockRow(short[] inputRow, int inputOffset, short[] outputRow, int outputOffset, int numBlocks) {
        System.arraycopy(inputRow, inputOffset, outputRow, outputOffset, numBlocks * JConsts.DCTSIZE2);
    }
}
