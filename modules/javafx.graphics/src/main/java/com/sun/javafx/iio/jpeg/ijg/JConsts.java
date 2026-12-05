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
 * jpegint.h:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 1997-2020 by Guido Vollbeding.
 * jmorecfg.h:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 1997-2025 by Guido Vollbeding.
 * jdct.h:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * Modified 2002-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Constants of {@code jpeglib.h}, {@code jpegint.h}, {@code jmorecfg.h} and {@code jdct.h} of IJG libjpeg 10,
 * with their C names and values for this build's configuration (8-bit samples). C enums are {@code int}
 * constants with the C enumerator values.
 */
final class JConsts {

    static final int DCTSIZE = 8;
    static final int DCTSIZE2 = 64;
    static final int NUM_QUANT_TBLS = 4;
    static final int NUM_HUFF_TBLS = 4;
    static final int NUM_ARITH_TBLS = 16;
    static final int MAX_COMPS_IN_SCAN = 4;
    static final int MAX_SAMP_FACTOR = 4;
    static final int D_MAX_BLOCKS_IN_MCU = 10;

    static final int MAX_COMPONENTS = 10;
    static final long JPEG_MAX_DIMENSION = 65500L;

    static final int JPEG_DATA_PRECISION = 8;
    static final int MAXJSAMPLE = 255;
    static final int CENTERJSAMPLE = 128;

    static final int RANGE_BITS = 2;
    static final int RANGE_CENTER = CENTERJSAMPLE << RANGE_BITS;
    static final int RANGE_MASK = RANGE_CENTER * 2 - 1;
    static final int RANGE_SUBSET = RANGE_CENTER - CENTERJSAMPLE;

    /** {@code jdct.h}'s {@code ONE}, an {@code INT32}. */
    static final long ONE = 1L;

    static final int JCS_UNKNOWN = 0;
    static final int JCS_GRAYSCALE = 1;
    static final int JCS_RGB = 2;
    static final int JCS_YCbCr = 3;
    static final int JCS_CMYK = 4;
    static final int JCS_YCCK = 5;
    static final int JCS_BG_RGB = 6;
    static final int JCS_BG_YCC = 7;

    static final int RGB_RED = 0;
    static final int RGB_GREEN = 1;
    static final int RGB_BLUE = 2;
    static final int RGB_PIXELSIZE = 3;

    static final int JCT_NONE = 0;
    static final int JCT_SUBTRACT_GREEN = 1;

    static final int JDCT_ISLOW = 0;
    static final int JDCT_IFAST = 1;
    static final int JDCT_FLOAT = 2;

    static final int DSTATE_START = 200;
    static final int DSTATE_INHEADER = 201;
    static final int DSTATE_READY = 202;
    static final int DSTATE_PRELOAD = 203;
    static final int DSTATE_PRESCAN = 204;
    static final int DSTATE_SCANNING = 205;
    static final int DSTATE_RAW_OK = 206;
    static final int DSTATE_BUFIMAGE = 207;
    static final int DSTATE_BUFPOST = 208;
    static final int DSTATE_RDCOEFS = 209;
    static final int DSTATE_STOPPING = 210;

    static final int JPEG_SUSPENDED = 0;
    static final int JPEG_HEADER_OK = 1;
    static final int JPEG_HEADER_TABLES_ONLY = 2;
    static final int JPEG_REACHED_SOS = 1;
    static final int JPEG_REACHED_EOI = 2;
    static final int JPEG_ROW_COMPLETED = 3;
    static final int JPEG_SCAN_COMPLETED = 4;

    static final int JPEG_RST0 = 0xD0;
    static final int JPEG_EOI = 0xD9;
    static final int JPEG_APP0 = 0xE0;
    static final int JPEG_COM = 0xFE;

    static final int JBUF_PASS_THRU = 0;
    static final int JBUF_SAVE_SOURCE = 1;
    static final int JBUF_CRANK_DEST = 2;
    static final int JBUF_SAVE_AND_PASS = 3;

    static final int JPOOL_PERMANENT = 0;
    static final int JPOOL_IMAGE = 1;
    static final int JPOOL_NUMPOOLS = 2;

    private JConsts() {
    }
}
