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
 * jdpostct.c:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdpostct.c} of IJG libjpeg 10: the post-processing controller. Without colour quantization,
 * which is compiled out, it has no buffer and no state: {@code post_process_data} is the upsampler's
 * {@code upsample} method.
 */
final class JdPostct {

    /** {@code start_pass_dpost}. */
    void startPassDpost(JpegDecompress cinfo, int passMode) {
        switch (passMode) {
            case JConsts.JBUF_PASS_THRU -> {
            }
            default -> throw cinfo.err.errexit(JError.JERR_BAD_BUFFER_MODE);
        }
    }

    /** {@code post_process_data}, which is {@code cinfo->upsample->upsample}. */
    void postProcessData(JpegDecompress cinfo, byte[][][] inputBuf, int[] inRowGroupCtr, int inRowGroupsAvail,
            byte[][] outputBuf, int[] outRowCtr, int outRowsAvail) {
        if (cinfo.master.usingMergedUpsample) {
            cinfo.mergedUpsample.upsample(cinfo, inputBuf, inRowGroupCtr, inRowGroupsAvail, outputBuf, outRowCtr,
                    outRowsAvail);
        } else {
            cinfo.upsample.sepUpsample(cinfo, inputBuf, inRowGroupCtr, inRowGroupsAvail, outputBuf, outRowCtr,
                    outRowsAvail);
        }
    }

    /** {@code jinit_d_post_controller}. */
    static void jinitDPostController(JpegDecompress cinfo) {
        JdPostct post = new JdPostct();
        cinfo.post = post;
    }
}
