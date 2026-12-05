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
 * jdcolor.c:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 2011-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.CENTERJSAMPLE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.MAXJSAMPLE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_BLUE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_GREEN;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_PIXELSIZE;
import static com.sun.javafx.iio.jpeg.ijg.JConsts.RGB_RED;
import static com.sun.javafx.iio.jpeg.ijg.JdMaster.RANGE_LIMIT;
import static com.sun.javafx.iio.jpeg.ijg.JdMaster.RANGE_LIMIT_BASE;

/**
 * Port of {@code jdcolor.c} of IJG libjpeg 10: output colour space conversion, including the CMYK and YCCK to
 * RGB converters JavaFX added (JDK-8096615). The {@code INT32} tables hold values below 2^26 and are
 * {@code int} arrays; every input row is read at its component's row offset, which is nonzero only where the
 * upsampler handed over its input rows unchanged.
 */
final class JdColor {

    static final int YCC_RGB_CONVERT = 0;
    static final int RGB_GRAY_CONVERT = 1;
    static final int RGB1_RGB_CONVERT = 2;
    static final int RGB1_GRAY_CONVERT = 3;
    static final int RGB_CONVERT = 4;
    static final int NULL_CONVERT = 5;
    static final int GRAYSCALE_CONVERT = 6;
    static final int GRAY_RGB_CONVERT = 7;
    static final int YCCK_RGB_CONVERT = 8;
    static final int CMYK_RGB_CONVERT = 9;
    static final int YCCK_CMYK_CONVERT = 10;
    static final int CMYK_YK_CONVERT = 11;

    private static final int SCALEBITS = 16;
    private static final int ONE_HALF = 1 << (SCALEBITS - 1);
    private static final int FIX_1_402 = fix(1.402);
    private static final int FIX_1_772 = fix(1.772);
    private static final int FIX_0_714136286 = fix(0.714136286);
    private static final int FIX_0_344136286 = fix(0.344136286);
    private static final int FIX_2_804 = fix(2.804);
    private static final int FIX_3_544 = fix(3.544);
    private static final int FIX_1_428272572 = fix(1.428272572);
    private static final int FIX_0_688272572 = fix(0.688272572);
    private static final int FIX_0_299 = fix(0.299);
    private static final int FIX_0_587 = fix(0.587);
    private static final int FIX_0_114 = fix(0.114);

    /**
     * The four tables of {@code build_ycc_rgb_table}, and of {@code build_bg_ycc_rgb_table}, depend on no decode
     * parameter, so each set is built once, into one array at these offsets: static arrays let C2 prove the
     * converters' table indexes in bounds, and one array needs one register.
     */
    private static final int CR_R = 0;
    private static final int CB_B = MAXJSAMPLE + 1;
    private static final int CR_G = 2 * (MAXJSAMPLE + 1);
    private static final int CB_G = 3 * (MAXJSAMPLE + 1);
    private static final int[] YCC_TAB = new int[4 * (MAXJSAMPLE + 1)];
    private static final int[] BG_YCC_TAB = new int[4 * (MAXJSAMPLE + 1)];

    /**
     * {@code range_limit} of {@code ycc_rgb_convert}, wrapped to a power of two: entry {@code v & LIMIT_MASK}
     * holds {@code RANGE_LIMIT[RANGE_LIMIT_BASE + v]} for every v from {@code -RANGE_LIMIT_BASE} to the end of
     * {@code RANGE_LIMIT}. A sample plus an entry of either table set lies in -454..705, so the mask changes no
     * index; it lets C2 drop the bounds check of the load.
     */
    private static final byte[] LIMIT = new byte[2048];
    private static final int LIMIT_MASK = LIMIT.length - 1;

    static {
        buildYccRgbTable();
        buildBgYccRgbTable();
        for (int v = -RANGE_LIMIT_BASE; v < RANGE_LIMIT.length - RANGE_LIMIT_BASE; v++) {
            LIMIT[v & LIMIT_MASK] = RANGE_LIMIT[RANGE_LIMIT_BASE + v];
        }
    }

    /** The {@code color_convert} method, as a selector. */
    int colorConvert;

    /** Whether {@code ycc_rgb_convert} uses the tables of {@code build_bg_ycc_rgb_table}. */
    boolean bgYcc;

    int[] rYTab;
    int[] gYTab;
    int[] bYTab;

    /** {@code FIX(x)}. */
    private static int fix(double x) {
        return (int) (x * (1L << SCALEBITS) + 0.5);
    }

    /** Calls the selected {@code color_convert} method. */
    void colorConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        switch (colorConvert) {
            case YCC_RGB_CONVERT -> yccRgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf, outputRow,
                    numRows);
            case RGB_GRAY_CONVERT -> rgbGrayConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case RGB1_RGB_CONVERT -> rgb1RgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case RGB1_GRAY_CONVERT -> rgb1GrayConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case RGB_CONVERT -> rgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf, outputRow,
                    numRows);
            case NULL_CONVERT -> nullConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf, outputRow,
                    numRows);
            case GRAYSCALE_CONVERT -> grayscaleConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case GRAY_RGB_CONVERT -> grayRgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case YCCK_RGB_CONVERT -> ycckRgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case CMYK_RGB_CONVERT -> cmykRgbConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            case YCCK_CMYK_CONVERT -> ycckCmykConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf,
                    outputRow, numRows);
            default -> cmykYkConvert(cinfo, inputBuf, inputRowOffset, inputRow, outputBuf, outputRow, numRows);
        }
    }

    /** {@code build_ycc_rgb_table}: the tables of the normal case, sYCC. */
    private static void buildYccRgbTable() {
        for (int i = 0, x = -CENTERJSAMPLE; i <= MAXJSAMPLE; i++, x++) {
            YCC_TAB[CR_R + i] = (FIX_1_402 * x + ONE_HALF) >> SCALEBITS;
            YCC_TAB[CB_B + i] = (FIX_1_772 * x + ONE_HALF) >> SCALEBITS;
            YCC_TAB[CR_G + i] = (-FIX_0_714136286) * x;
            // ONE_HALF is added here so that the inner loop need not.
            YCC_TAB[CB_G + i] = (-FIX_0_344136286) * x + ONE_HALF;
        }
    }

    /** {@code build_bg_ycc_rgb_table}: the tables of the wide gamut case, bg-sYCC. */
    private static void buildBgYccRgbTable() {
        for (int i = 0, x = -CENTERJSAMPLE; i <= MAXJSAMPLE; i++, x++) {
            BG_YCC_TAB[CR_R + i] = (FIX_2_804 * x + ONE_HALF) >> SCALEBITS;
            BG_YCC_TAB[CB_B + i] = (FIX_3_544 * x + ONE_HALF) >> SCALEBITS;
            BG_YCC_TAB[CR_G + i] = (-FIX_1_428272572) * x;
            BG_YCC_TAB[CB_G + i] = (-FIX_0_688272572) * x + ONE_HALF;
        }
    }

    /**
     * {@code ycc_rgb_convert} (jdcolor.c:188-228); range-limiting is essential because DCT losses add noise. Each
     * pixel gets the C's statements; the range limit is read through {@link #LIMIT} at the same entries, and the
     * loop converts two pixels per iteration, which C2 compiles to fewer instructions per pixel.
     */
    private void yccRgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;
        byte[] limit = LIMIT;
        int[] tab = bgYcc ? BG_YCC_TAB : YCC_TAB;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int col = 0;
            for (; col + 1 < numCols; col += 2) {
                int y = inptr0[col] & 0xFF;
                int cb = inptr1[col] & 0xFF;
                int cr = inptr2[col] & 0xFF;
                int out = col * RGB_PIXELSIZE;
                outptr[out + RGB_RED] = limit[(y + tab[CR_R + cr]) & LIMIT_MASK];
                outptr[out + RGB_GREEN] = limit[(y + ((tab[CB_G + cb] + tab[CR_G + cr]) >> SCALEBITS)) & LIMIT_MASK];
                outptr[out + RGB_BLUE] = limit[(y + tab[CB_B + cb]) & LIMIT_MASK];
                y = inptr0[col + 1] & 0xFF;
                cb = inptr1[col + 1] & 0xFF;
                cr = inptr2[col + 1] & 0xFF;
                out += RGB_PIXELSIZE;
                outptr[out + RGB_RED] = limit[(y + tab[CR_R + cr]) & LIMIT_MASK];
                outptr[out + RGB_GREEN] = limit[(y + ((tab[CB_G + cb] + tab[CR_G + cr]) >> SCALEBITS)) & LIMIT_MASK];
                outptr[out + RGB_BLUE] = limit[(y + tab[CB_B + cb]) & LIMIT_MASK];
            }
            for (; col < numCols; col++) {
                int y = inptr0[col] & 0xFF;
                int cb = inptr1[col] & 0xFF;
                int cr = inptr2[col] & 0xFF;
                int out = col * RGB_PIXELSIZE;
                outptr[out + RGB_RED] = limit[(y + tab[CR_R + cr]) & LIMIT_MASK];
                outptr[out + RGB_GREEN] = limit[(y + ((tab[CB_G + cb] + tab[CR_G + cr]) >> SCALEBITS)) & LIMIT_MASK];
                outptr[out + RGB_BLUE] = limit[(y + tab[CB_B + cb]) & LIMIT_MASK];
            }
        }
    }

    /** {@code build_rgb_y_table}: the tables of the RGB to Y conversion. */
    private void buildRgbYTable() {
        rYTab = new int[MAXJSAMPLE + 1];
        gYTab = new int[MAXJSAMPLE + 1];
        bYTab = new int[MAXJSAMPLE + 1];

        for (int i = 0; i <= MAXJSAMPLE; i++) {
            rYTab[i] = FIX_0_299 * i;
            gYTab[i] = FIX_0_587 * i;
            bYTab[i] = FIX_0_114 * i + ONE_HALF;
        }
    }

    /** {@code rgb_gray_convert}. */
    private void rgbGrayConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int[] rytab = rYTab;
        int[] gytab = gYTab;
        int[] bytab = bYTab;
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            for (int col = 0; col < numCols; col++) {
                int y = rytab[inptr0[col] & 0xFF];
                y += gytab[inptr1[col] & 0xFF];
                y += bytab[inptr2[col] & 0xFF];
                outptr[col] = (byte) (y >> SCALEBITS);
            }
        }
    }

    /** {@code rgb1_rgb_convert}: undoes the subtract-green transform; MAXJSAMPLE + 1 is a power of 2. */
    private static void rgb1RgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset,
            int inputRow, byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                int r = inptr0[col] & 0xFF;
                int g = inptr1[col] & 0xFF;
                int b = inptr2[col] & 0xFF;
                outptr[out + RGB_RED] = (byte) ((r + g - CENTERJSAMPLE) & MAXJSAMPLE);
                outptr[out + RGB_GREEN] = (byte) g;
                outptr[out + RGB_BLUE] = (byte) ((b + g - CENTERJSAMPLE) & MAXJSAMPLE);
                out += RGB_PIXELSIZE;
            }
        }
    }

    /** {@code rgb1_gray_convert}. */
    private void rgb1GrayConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int[] rytab = rYTab;
        int[] gytab = gYTab;
        int[] bytab = bYTab;
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            for (int col = 0; col < numCols; col++) {
                int r = inptr0[col] & 0xFF;
                int g = inptr1[col] & 0xFF;
                int b = inptr2[col] & 0xFF;
                int y = rytab[(r + g - CENTERJSAMPLE) & MAXJSAMPLE];
                y += gytab[g];
                y += bytab[(b + g - CENTERJSAMPLE) & MAXJSAMPLE];
                outptr[col] = (byte) (y >> SCALEBITS);
            }
        }
    }

    /** {@code rgb_convert}. */
    private static void rgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                outptr[out + RGB_RED] = inptr0[col];
                outptr[out + RGB_GREEN] = inptr1[col];
                outptr[out + RGB_BLUE] = inptr2[col];
                out += RGB_PIXELSIZE;
            }
        }
    }

    /** {@code null_convert}: interleaves the needed components unchanged. */
    private static void nullConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int outComps = cinfo.outColorComponents;
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] startptr = outputBuf[outputRow++];
            int start = 0;
            for (int ci = 0; ci < cinfo.numComponents; ci++) {
                if (!cinfo.compInfo[ci].componentNeeded) {
                    continue;
                }
                byte[] inptr = inputBuf[ci][inputRowOffset[ci] + inputRow];
                int in = 0;
                int out = start++;
                for (int count = numCols; count > 0; count--) {
                    startptr[out] = inptr[in++];
                    out += outComps;
                }
            }
            inputRow++;
        }
    }

    /** {@code grayscale_convert}: copies the Y component. */
    private static void grayscaleConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset,
            int inputRow, byte[][] outputBuf, int outputRow, int numRows) {
        JUtils.jcopySampleRows(inputBuf[0], inputRowOffset[0] + inputRow, outputBuf, outputRow, numRows,
                cinfo.outputWidth);
    }

    /** {@code gray_rgb_convert}. */
    private static void grayRgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset,
            int inputRow, byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr = inputBuf[0][inputRowOffset[0] + inputRow++];
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                byte v = inptr[col];
                outptr[out + RGB_RED] = v;
                outptr[out + RGB_GREEN] = v;
                outptr[out + RGB_BLUE] = v;
                out += RGB_PIXELSIZE;
            }
        }
    }

    /** {@code ycck_rgb_convert} (JDK-8096615): YCCK to CMY, then each scaled by K. */
    private void ycckRgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;
        int[] tab = YCC_TAB;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            byte[] inptr3 = inputBuf[3][inputRowOffset[3] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                int y = inptr0[col] & 0xFF;
                int cb = inptr1[col] & 0xFF;
                int cr = inptr2[col] & 0xFF;
                int k = inptr3[col] & 0xFF;
                int c = MAXJSAMPLE - (y + tab[CR_R + cr]);
                int m = MAXJSAMPLE - (y + ((tab[CB_G + cb] + tab[CR_G + cr]) >> SCALEBITS));
                int yel = MAXJSAMPLE - (y + tab[CB_B + cb]);
                int r = c * k / MAXJSAMPLE;
                int g = m * k / MAXJSAMPLE;
                int b = yel * k / MAXJSAMPLE;
                outptr[out + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + r];
                outptr[out + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + g];
                outptr[out + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + b];
                out += RGB_PIXELSIZE;
            }
        }
    }

    /** {@code cmyk_rgb_convert} (JDK-8096615): each of C, M and Y scaled by K. */
    private static void cmykRgbConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset,
            int inputRow, byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            byte[] inptr3 = inputBuf[3][inputRowOffset[3] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                int c = inptr0[col] & 0xFF;
                int m = inptr1[col] & 0xFF;
                int y = inptr2[col] & 0xFF;
                int k = inptr3[col] & 0xFF;
                int r = c * k / MAXJSAMPLE;
                int g = m * k / MAXJSAMPLE;
                int b = y * k / MAXJSAMPLE;
                outptr[out + RGB_RED] = RANGE_LIMIT[RANGE_LIMIT_BASE + r];
                outptr[out + RGB_GREEN] = RANGE_LIMIT[RANGE_LIMIT_BASE + g];
                outptr[out + RGB_BLUE] = RANGE_LIMIT[RANGE_LIMIT_BASE + b];
                out += RGB_PIXELSIZE;
            }
        }
    }

    /** {@code ycck_cmyk_convert}: YCC to CMY by the inverted YCC to RGB transform; K passes unchanged. */
    private void ycckCmykConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int numCols = cinfo.outputWidth;
        int[] tab = YCC_TAB;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            byte[] inptr3 = inputBuf[3][inputRowOffset[3] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                int y = inptr0[col] & 0xFF;
                int cb = inptr1[col] & 0xFF;
                int cr = inptr2[col] & 0xFF;
                outptr[out] = RANGE_LIMIT[RANGE_LIMIT_BASE + MAXJSAMPLE - (y + tab[CR_R + cr])];
                outptr[out + 1] = RANGE_LIMIT[RANGE_LIMIT_BASE + MAXJSAMPLE
                        - (y + ((tab[CB_G + cb] + tab[CR_G + cr]) >> SCALEBITS))];
                outptr[out + 2] = RANGE_LIMIT[RANGE_LIMIT_BASE + MAXJSAMPLE - (y + tab[CB_B + cb])];
                outptr[out + 3] = inptr3[col];
                out += 4;
            }
        }
    }

    /** {@code cmyk_yk_convert}: the Y and K of CMYK, for colourless YCCK output. */
    private void cmykYkConvert(JpegDecompress cinfo, byte[][][] inputBuf, int[] inputRowOffset, int inputRow,
            byte[][] outputBuf, int outputRow, int numRows) {
        int[] rytab = rYTab;
        int[] gytab = gYTab;
        int[] bytab = bYTab;
        int numCols = cinfo.outputWidth;

        while (--numRows >= 0) {
            byte[] inptr0 = inputBuf[0][inputRowOffset[0] + inputRow];
            byte[] inptr1 = inputBuf[1][inputRowOffset[1] + inputRow];
            byte[] inptr2 = inputBuf[2][inputRowOffset[2] + inputRow];
            byte[] inptr3 = inputBuf[3][inputRowOffset[3] + inputRow];
            inputRow++;
            byte[] outptr = outputBuf[outputRow++];
            int out = 0;
            for (int col = 0; col < numCols; col++) {
                int y = rytab[MAXJSAMPLE - (inptr0[col] & 0xFF)];
                y += gytab[MAXJSAMPLE - (inptr1[col] & 0xFF)];
                y += bytab[MAXJSAMPLE - (inptr2[col] & 0xFF)];
                outptr[out] = (byte) (y >> SCALEBITS);
                outptr[out + 1] = inptr3[col];
                out += 2;
            }
        }
    }

    /** {@code start_pass_dcolor}: no work needed. */
    void startPassDcolor(JpegDecompress cinfo) {
    }

    /** {@code jinit_color_deconverter}: checks the colour spaces and selects the conversion. */
    static void jinitColorDeconverter(JpegDecompress cinfo) {
        JdColor cconvert = new JdColor();
        cinfo.cconvert = cconvert;

        switch (cinfo.jpegColorSpace) {
            case JConsts.JCS_GRAYSCALE -> {
                if (cinfo.numComponents != 1) {
                    throw cinfo.err.errexit(JError.JERR_BAD_J_COLORSPACE);
                }
            }
            case JConsts.JCS_RGB, JConsts.JCS_YCbCr, JConsts.JCS_BG_RGB, JConsts.JCS_BG_YCC -> {
                if (cinfo.numComponents != 3) {
                    throw cinfo.err.errexit(JError.JERR_BAD_J_COLORSPACE);
                }
            }
            case JConsts.JCS_CMYK, JConsts.JCS_YCCK -> {
                if (cinfo.numComponents != 4) {
                    throw cinfo.err.errexit(JError.JERR_BAD_J_COLORSPACE);
                }
            }
            default -> {
                if (cinfo.numComponents < 1) {
                    throw cinfo.err.errexit(JError.JERR_BAD_J_COLORSPACE);
                }
            }
        }

        if (cinfo.colorTransform != 0
                && (cinfo.lseMaxtrans != MAXJSAMPLE
                        || (cinfo.jpegColorSpace != JConsts.JCS_RGB && cinfo.jpegColorSpace != JConsts.JCS_BG_RGB))) {
            throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
        }

        switch (cinfo.outColorSpace) {
            case JConsts.JCS_GRAYSCALE -> {
                cinfo.outColorComponents = 1;
                switch (cinfo.jpegColorSpace) {
                    case JConsts.JCS_GRAYSCALE, JConsts.JCS_YCbCr, JConsts.JCS_BG_YCC -> {
                        cconvert.colorConvert = GRAYSCALE_CONVERT;
                        for (int ci = 1; ci < cinfo.numComponents; ci++) {
                            cinfo.compInfo[ci].componentNeeded = false;
                        }
                    }
                    case JConsts.JCS_RGB -> {
                        switch (cinfo.colorTransform) {
                            case JConsts.JCT_NONE -> cconvert.colorConvert = RGB_GRAY_CONVERT;
                            case JConsts.JCT_SUBTRACT_GREEN -> cconvert.colorConvert = RGB1_GRAY_CONVERT;
                            default -> throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                        }
                        cconvert.buildRgbYTable();
                    }
                    default -> throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                }
            }
            case JConsts.JCS_RGB -> {
                cinfo.outColorComponents = RGB_PIXELSIZE;
                switch (cinfo.jpegColorSpace) {
                    case JConsts.JCS_GRAYSCALE -> cconvert.colorConvert = GRAY_RGB_CONVERT;
                    case JConsts.JCS_YCbCr -> cconvert.colorConvert = YCC_RGB_CONVERT;
                    case JConsts.JCS_BG_YCC -> {
                        cconvert.colorConvert = YCC_RGB_CONVERT;
                        cconvert.bgYcc = true;
                    }
                    case JConsts.JCS_RGB -> {
                        switch (cinfo.colorTransform) {
                            case JConsts.JCT_NONE -> cconvert.colorConvert = RGB_CONVERT;
                            case JConsts.JCT_SUBTRACT_GREEN -> cconvert.colorConvert = RGB1_RGB_CONVERT;
                            default -> throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                        }
                    }
                    case JConsts.JCS_YCCK -> cconvert.colorConvert = YCCK_RGB_CONVERT;
                    case JConsts.JCS_CMYK -> cconvert.colorConvert = CMYK_RGB_CONVERT;
                    default -> throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                }
            }
            case JConsts.JCS_BG_RGB -> {
                if (cinfo.jpegColorSpace != JConsts.JCS_BG_RGB) {
                    throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                }
                cinfo.outColorComponents = RGB_PIXELSIZE;
                switch (cinfo.colorTransform) {
                    case JConsts.JCT_NONE -> cconvert.colorConvert = RGB_CONVERT;
                    case JConsts.JCT_SUBTRACT_GREEN -> cconvert.colorConvert = RGB1_RGB_CONVERT;
                    default -> throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
                }
            }
            case JConsts.JCS_CMYK -> {
                if (cinfo.jpegColorSpace != JConsts.JCS_YCCK) {
                    nullConversion(cinfo, cconvert);
                } else {
                    cinfo.outColorComponents = 4;
                    cconvert.colorConvert = YCCK_CMYK_CONVERT;
                }
            }
            case JConsts.JCS_YCCK -> {
                // Only the Y and K of CMYK are supported for colourless output.
                if (cinfo.jpegColorSpace != JConsts.JCS_CMYK
                        || !cinfo.compInfo[0].componentNeeded
                        || cinfo.compInfo[1].componentNeeded
                        || cinfo.compInfo[2].componentNeeded
                        || !cinfo.compInfo[3].componentNeeded) {
                    nullConversion(cinfo, cconvert);
                } else {
                    cinfo.outColorComponents = 2;
                    cinfo.compInfo[1].componentNeeded = true;
                    cinfo.compInfo[2].componentNeeded = true;
                    cconvert.colorConvert = CMYK_YK_CONVERT;
                    cconvert.buildRgbYTable();
                }
            }
            default -> nullConversion(cinfo, cconvert);
        }

        cinfo.outputComponents = cinfo.outColorComponents;
    }

    /** The {@code def_label} arm of {@code jinit_color_deconverter}: the null conversion to the same space. */
    private static void nullConversion(JpegDecompress cinfo, JdColor cconvert) {
        if (cinfo.outColorSpace != cinfo.jpegColorSpace) {
            throw cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
        }
        int i = 0;
        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            if (cinfo.compInfo[ci].componentNeeded) {
                i++;
            }
        }
        cinfo.outColorComponents = i;
        cconvert.colorConvert = NULL_CONVERT;
    }
}
