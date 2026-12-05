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
 * jpeglib.h:
 * Copyright (C) 1991-1998, Thomas G. Lane.
 * Modified 2002-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code struct jpeg_decompress_struct} of {@code jpeglib.h}. Fields that {@code iio_api.c} never
 * changes from their {@code default_decompress_parms} value are the constants below; the quantizer fields and
 * {@code progress} are omitted (always unused), and so is {@code src}: the source manager is {@link #iio}.
 */
final class JpegDecompress {

    static final boolean BUFFERED_IMAGE = false;
    static final boolean RAW_DATA_OUT = false;
    static final boolean QUANTIZE_COLORS = false;
    static final boolean DO_FANCY_UPSAMPLING = true;
    static final boolean DO_BLOCK_SMOOTHING = true;
    static final int DCT_METHOD = JConsts.JDCT_ISLOW;

    JError err;
    JMemMgr mem;
    /** The C {@code client_data}, which is also the source manager. */
    IioDecoder iio;
    int globalState;

    int imageWidth;
    int imageHeight;
    int numComponents;
    int jpegColorSpace;
    int outColorSpace;
    int scaleNum;
    int scaleDenom;

    int outputWidth;
    int outputHeight;
    int outColorComponents;
    int outputComponents;
    int recOutbufHeight;

    int outputScanline;
    int inputScanNumber;
    int inputIMcuRow;
    int outputScanNumber;
    int outputIMcuRow;
    /** {@code int (*)[DCTSIZE2]}; {@code null} when not progressive. */
    int[][] coefBits;

    final JQuantTbl[] quantTblPtrs = new JQuantTbl[JConsts.NUM_QUANT_TBLS];
    final JHuffTbl[] dcHuffTblPtrs = new JHuffTbl[JConsts.NUM_HUFF_TBLS];
    final JHuffTbl[] acHuffTblPtrs = new JHuffTbl[JConsts.NUM_HUFF_TBLS];

    int dataPrecision;
    JpegComponentInfo[] compInfo;
    boolean isBaseline;
    boolean progressiveMode;
    boolean arithCode;
    /** {@code unsigned int}, 0..65535. */
    int restartInterval;

    boolean sawJfifMarker;
    int jfifMajorVersion;
    int jfifMinorVersion;
    int densityUnit;
    int xDensity;
    int yDensity;
    boolean sawAdobeMarker;
    int adobeTransform;
    int colorTransform;
    int lseMaxtrans;
    boolean ccir601Sampling;
    JpegSavedMarker markerList;

    int maxHSampFactor;
    int maxVSampFactor;
    int minDctHScaledSize;
    int minDctVScaledSize;
    int totalIMcuRows;

    int compsInScan;
    final JpegComponentInfo[] curCompInfo = new JpegComponentInfo[JConsts.MAX_COMPS_IN_SCAN];
    int mcusPerRow;
    int mcuRowsInScan;
    int blocksInMcu;
    final int[] mcuMembership = new int[JConsts.D_MAX_BLOCKS_IN_MCU];
    int ss;
    int se;
    int ah;
    int al;
    int blockSize;
    int[] naturalOrder;
    int limSe;
    int unreadMarker;

    JdMaster master;
    JdMainct main;
    JdCoefct coef;
    JdPostct post;
    JdInput inputctl;
    JdMarker marker;
    JdHuff entropy;
    JdDctMgr idct;
    JdSample upsample;
    /** {@code upsample} when the merged upsampler is used ({@link JdMaster#usingMergedUpsample}). */
    JdMerge mergedUpsample;
    JdColor cconvert;

    /** The {@code row_ctr} of {@code jpeg_read_scanlines}, whose address C passes on, allocated once. */
    int[] readScanlinesRowCtr;
}
