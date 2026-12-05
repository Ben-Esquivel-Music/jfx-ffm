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
 * Port of {@code jpeg_component_info} of {@code jpeglib.h}. {@code JDIMENSION} fields are {@code int}: every
 * value lies in {@code [0, 2^31)}. {@code dct_table} is the ISLOW multiplier table, the only arm of its union
 * this build compiles.
 */
final class JpegComponentInfo {

    int componentId;
    int componentIndex;
    int hSampFactor;
    int vSampFactor;
    int quantTblNo;
    int dcTblNo;
    int acTblNo;
    int widthInBlocks;
    int heightInBlocks;
    int dctHScaledSize;
    int dctVScaledSize;
    int downsampledWidth;
    int downsampledHeight;
    boolean componentNeeded;
    int mcuWidth;
    int mcuHeight;
    int mcuBlocks;
    int mcuSampleWidth;
    int lastColWidth;
    int lastRowHeight;
    JQuantTbl quantTable;
    int[] dctTable;
}
