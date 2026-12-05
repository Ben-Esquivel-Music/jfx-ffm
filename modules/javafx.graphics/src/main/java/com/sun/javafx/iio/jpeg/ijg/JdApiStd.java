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
 * jdapistd.c:
 * Copyright (C) 1994-1996, Thomas G. Lane.
 * Modified 2002-2013 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import java.lang.foreign.Arena;

/**
 * Port of {@code jdapistd.c} of IJG libjpeg 10: the full-decompression entry points. Buffered-image mode,
 * raw-data output and the progress monitor are never enabled by {@link IioDecoder} and are left out, as are
 * the entry points it never calls; so is the return for a suspended input, which cannot happen here.
 */
final class JdApiStd {

    private JdApiStd() {
    }

    /**
     * {@code jpeg_start_decompress}: initialises the decompressor and, for a multi-scan file, reads every scan
     * into the coefficient buffer. The arena receives that buffer.
     */
    static boolean jpegStartDecompress(JpegDecompress cinfo, Arena arena) {
        if (cinfo.globalState == JConsts.DSTATE_READY) {
            JdMaster.jinitMasterDecompress(cinfo, arena);
            cinfo.globalState = JConsts.DSTATE_PRELOAD;
        }
        if (cinfo.globalState == JConsts.DSTATE_PRELOAD) {
            if (cinfo.inputctl.hasMultipleScans) {
                for (;;) {
                    int retcode = cinfo.inputctl.consumeInput(cinfo);
                    if (retcode == JConsts.JPEG_REACHED_EOI) {
                        break;
                    }
                }
            }
            cinfo.outputScanNumber = cinfo.inputScanNumber;
        } else if (cinfo.globalState != JConsts.DSTATE_PRESCAN) {
            throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }
        return outputPassSetup(cinfo);
    }

    /** {@code output_pass_setup}: sets up for the output pass; there is never a dummy pass. */
    private static boolean outputPassSetup(JpegDecompress cinfo) {
        if (cinfo.globalState != JConsts.DSTATE_PRESCAN) {
            cinfo.master.prepareForOutputPass(cinfo);
            cinfo.outputScanline = 0;
            cinfo.globalState = JConsts.DSTATE_PRESCAN;
        }
        cinfo.globalState = JConsts.DSTATE_SCANNING;
        return true;
    }

    /**
     * {@code jpeg_read_scanlines}: decodes up to {@code maxLines} rows into {@code scanlines} and returns how
     * many it produced.
     */
    static int jpegReadScanlines(JpegDecompress cinfo, byte[][] scanlines, int maxLines) {
        if (cinfo.globalState != JConsts.DSTATE_SCANNING) {
            throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }
        if (cinfo.outputScanline >= cinfo.outputHeight) {
            cinfo.err.warnms(JError.JWRN_TOO_MUCH_DATA);
            return 0;
        }

        int[] rowCtr = cinfo.readScanlinesRowCtr;
        rowCtr[0] = 0;
        cinfo.main.processDataSimpleMain(cinfo, scanlines, rowCtr, maxLines);
        cinfo.outputScanline += rowCtr[0];
        return rowCtr[0];
    }
}
