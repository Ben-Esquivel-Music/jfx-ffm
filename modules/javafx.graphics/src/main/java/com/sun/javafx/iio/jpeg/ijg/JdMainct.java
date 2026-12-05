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
 * jdmainct.c:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * Modified 2002-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdmainct.c} of IJG libjpeg 10: the main buffer controller, between the coefficient
 * controller and the post-processor. Neither upsampler of this library needs context rows, so the
 * context-row machinery is left out, as is the crank mode of the compiled-out two-pass quantizer.
 */
final class JdMainct {

    /** The downsampled data of one iMCU row, per component; {@code null} for a component not needed. */
    final byte[][][] buffer = new byte[JConsts.MAX_COMPONENTS][][];

    /** {@code rowgroup_ctr}, whose address C passes on: counts the row groups output to the post-processor. */
    final int[] rowgroupCtr = new int[1];
    /** Row groups available to the post-processor. */
    int rowgroupsAvail;

    /** {@code start_pass_main}: initialises for a processing pass. */
    void startPassMain(JpegDecompress cinfo, int passMode) {
        switch (passMode) {
            case JConsts.JBUF_PASS_THRU -> rowgroupCtr[0] = rowgroupsAvail;
            default -> throw cinfo.err.errexit(JError.JERR_BAD_BUFFER_MODE);
        }
    }

    /**
     * {@code process_data_simple_main}: decodes an iMCU row when the buffer is empty and feeds it to the
     * post-processor. At the bottom of the image the post-processor may receive garbage row groups; it stops at
     * the image height on its own.
     */
    void processDataSimpleMain(JpegDecompress cinfo, byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        if (rowgroupCtr[0] >= rowgroupsAvail) {
            cinfo.coef.decompressDataDispatch(cinfo, buffer);
            rowgroupCtr[0] = 0;
        }

        cinfo.post.postProcessData(cinfo, buffer, rowgroupCtr, rowgroupsAvail, outputBuf, outRowCtr,
                outRowsAvail);
    }

    /** {@code jinit_d_main_controller}. */
    static void jinitDMainController(JpegDecompress cinfo, boolean needFullBuffer) {
        JdMainct mainp = new JdMainct();
        cinfo.main = mainp;

        if (needFullBuffer) {
            throw cinfo.err.errexit(JError.JERR_BAD_BUFFER_MODE);
        }

        int ngroups = cinfo.minDctVScaledSize;
        mainp.rowgroupsAvail = ngroups;

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            if (!compptr.componentNeeded) {
                continue;
            }
            int rgroup = (compptr.vSampFactor * compptr.dctVScaledSize) / cinfo.minDctVScaledSize;
            mainp.buffer[ci] = cinfo.mem.allocSarray(compptr.widthInBlocks * compptr.dctHScaledSize,
                    rgroup * ngroups);
        }
    }
}
