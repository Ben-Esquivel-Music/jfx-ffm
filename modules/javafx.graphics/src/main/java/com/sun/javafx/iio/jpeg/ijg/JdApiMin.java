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
 * jdapimin.c:
 * Copyright (C) 1994-1998, Thomas G. Lane.
 * Modified 2009-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdapimin.c} of IJG libjpeg 10. The library-version and struct-size checks of
 * {@code jpeg_CreateDecompress} compare compile-time constants and are left out, as are the entry points
 * {@link IioDecoder} never calls. The source never suspends, so {@code JPEG_SUSPENDED} is never returned.
 */
final class JdApiMin {

    private JdApiMin() {
    }

    /** {@code jpeg_CreateDecompress}; {@code err} and {@code iio} (the C {@code client_data}) are already set. */
    static void jpegCreateDecompress(JpegDecompress cinfo) {
        cinfo.mem = null;

        try {
            cinfo.mem = new JMemMgr(cinfo.err);
        } catch (OutOfMemoryError e) {
            throw cinfo.err.errexit1(JError.JERR_OUT_OF_MEMORY, 0);
        }

        for (int i = 0; i < JConsts.NUM_QUANT_TBLS; i++) {
            cinfo.quantTblPtrs[i] = null;
        }

        for (int i = 0; i < JConsts.NUM_HUFF_TBLS; i++) {
            cinfo.dcHuffTblPtrs[i] = null;
            cinfo.acHuffTblPtrs[i] = null;
        }

        cinfo.markerList = null;
        JdMarker.jinitMarkerReader(cinfo);

        JdInput.jinitInputController(cinfo);

        cinfo.readScanlinesRowCtr = new int[1];

        cinfo.globalState = JConsts.DSTATE_START;
    }

    /** {@code jpeg_destroy_decompress}. */
    static void jpegDestroyDecompress(JpegDecompress cinfo) {
        JComApi.jpegDestroy(cinfo);
    }

    /** {@code default_decompress_parms}: guesses the colour spaces from the header. */
    private static void defaultDecompressParms(JpegDecompress cinfo) {
        switch (cinfo.numComponents) {
            case 1 -> {
                cinfo.jpegColorSpace = JConsts.JCS_GRAYSCALE;
                cinfo.outColorSpace = JConsts.JCS_GRAYSCALE;
            }
            case 3 -> {
                int cid0 = cinfo.compInfo[0].componentId;
                int cid1 = cinfo.compInfo[1].componentId;
                int cid2 = cinfo.compInfo[2].componentId;

                // The component IDs of the SOF come first, so standard spaces are found without the markers.
                if (cid0 == 0x01 && cid1 == 0x02 && cid2 == 0x03) {
                    cinfo.jpegColorSpace = JConsts.JCS_YCbCr;
                } else if (cid0 == 0x01 && cid1 == 0x22 && cid2 == 0x23) {
                    cinfo.jpegColorSpace = JConsts.JCS_BG_YCC;
                } else if (cid0 == 0x52 && cid1 == 0x47 && cid2 == 0x42) {
                    cinfo.jpegColorSpace = JConsts.JCS_RGB;
                } else if (cid0 == 0x72 && cid1 == 0x67 && cid2 == 0x62) {
                    cinfo.jpegColorSpace = JConsts.JCS_BG_RGB;
                } else if (cinfo.sawJfifMarker) {
                    cinfo.jpegColorSpace = JConsts.JCS_YCbCr;
                } else if (cinfo.sawAdobeMarker) {
                    switch (cinfo.adobeTransform) {
                        case 0 -> cinfo.jpegColorSpace = JConsts.JCS_RGB;
                        case 1 -> cinfo.jpegColorSpace = JConsts.JCS_YCbCr;
                        default -> {
                            cinfo.err.warnms1(JError.JWRN_ADOBE_XFORM, cinfo.adobeTransform);
                            cinfo.jpegColorSpace = JConsts.JCS_YCbCr;
                        }
                    }
                } else {
                    cinfo.jpegColorSpace = JConsts.JCS_YCbCr;
                }
                cinfo.outColorSpace = JConsts.JCS_RGB;
            }
            case 4 -> {
                int cid0 = cinfo.compInfo[0].componentId;
                int cid1 = cinfo.compInfo[1].componentId;
                int cid2 = cinfo.compInfo[2].componentId;
                int cid3 = cinfo.compInfo[3].componentId;

                if (cid0 == 0x01 && cid1 == 0x02 && cid2 == 0x03 && cid3 == 0x04) {
                    cinfo.jpegColorSpace = JConsts.JCS_YCCK;
                } else if (cid0 == 0x43 && cid1 == 0x4D && cid2 == 0x59 && cid3 == 0x4B) {
                    cinfo.jpegColorSpace = JConsts.JCS_CMYK;
                } else if (cinfo.sawAdobeMarker) {
                    switch (cinfo.adobeTransform) {
                        case 0 -> cinfo.jpegColorSpace = JConsts.JCS_CMYK;
                        case 2 -> cinfo.jpegColorSpace = JConsts.JCS_YCCK;
                        default -> {
                            cinfo.err.warnms1(JError.JWRN_ADOBE_XFORM, cinfo.adobeTransform);
                            cinfo.jpegColorSpace = JConsts.JCS_YCCK;
                        }
                    }
                } else {
                    cinfo.jpegColorSpace = JConsts.JCS_CMYK;
                }
                cinfo.outColorSpace = JConsts.JCS_CMYK;
            }
            default -> {
                cinfo.jpegColorSpace = JConsts.JCS_UNKNOWN;
                cinfo.outColorSpace = JConsts.JCS_UNKNOWN;
            }
        }

        cinfo.scaleNum = cinfo.blockSize;
        cinfo.scaleDenom = cinfo.blockSize;
    }

    /**
     * {@code jpeg_read_header}: reads up to the first SOS and saves the tables and parameters. A tables-only
     * datastream returns {@code JPEG_HEADER_TABLES_ONLY} at its EOI, after {@code jpeg_abort} reset the
     * object, unless {@code requireImage} makes it an error.
     */
    static int jpegReadHeader(JpegDecompress cinfo, boolean requireImage) {
        if (cinfo.globalState != JConsts.DSTATE_START && cinfo.globalState != JConsts.DSTATE_INHEADER) {
            throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }

        int retcode = jpegConsumeInput(cinfo);

        switch (retcode) {
            case JConsts.JPEG_REACHED_SOS -> retcode = JConsts.JPEG_HEADER_OK;
            case JConsts.JPEG_REACHED_EOI -> {
                if (requireImage) {
                    throw cinfo.err.errexit(JError.JERR_NO_IMAGE);
                }
                // Resets to the start state, which also frees any temporary memory.
                JComApi.jpegAbort(cinfo);
                retcode = JConsts.JPEG_HEADER_TABLES_ONLY;
            }
            default -> {
            }
        }

        return retcode;
    }

    /**
     * {@code jpeg_consume_input}: the state machine for initial setup and for the transition from header
     * scanning to ready-for-start_decompress; the input itself goes through the input controller.
     */
    static int jpegConsumeInput(JpegDecompress cinfo) {
        int retcode;

        switch (cinfo.globalState) {
            case JConsts.DSTATE_START, JConsts.DSTATE_INHEADER -> {
                if (cinfo.globalState == JConsts.DSTATE_START) {
                    cinfo.inputctl.resetInputController(cinfo);
                    cinfo.iio.initSource();
                    cinfo.globalState = JConsts.DSTATE_INHEADER;
                }
                retcode = cinfo.inputctl.consumeInput(cinfo);
                if (retcode == JConsts.JPEG_REACHED_SOS) {
                    defaultDecompressParms(cinfo);
                    cinfo.globalState = JConsts.DSTATE_READY;
                }
            }
            case JConsts.DSTATE_READY -> retcode = JConsts.JPEG_REACHED_SOS;
            case JConsts.DSTATE_PRELOAD, JConsts.DSTATE_PRESCAN, JConsts.DSTATE_SCANNING, JConsts.DSTATE_RAW_OK,
                 JConsts.DSTATE_BUFIMAGE, JConsts.DSTATE_BUFPOST, JConsts.DSTATE_STOPPING ->
                retcode = cinfo.inputctl.consumeInput(cinfo);
            default -> throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }
        return retcode;
    }

    /**
     * {@code jpeg_finish_decompress}: ends the output pass, reads the rest of the datastream up to EOI and
     * resets the object. Returns false only when the input side has not finished its scan, which the
     * single-pass coefficient controller reports as {@code JPEG_SUSPENDED}.
     */
    static boolean jpegFinishDecompress(JpegDecompress cinfo) {
        if (cinfo.globalState == JConsts.DSTATE_SCANNING || cinfo.globalState == JConsts.DSTATE_RAW_OK) {
            if (cinfo.outputScanline < cinfo.outputHeight) {
                throw cinfo.err.errexit(JError.JERR_TOO_LITTLE_DATA);
            }
            cinfo.master.finishOutputPass(cinfo);
            cinfo.globalState = JConsts.DSTATE_STOPPING;
        } else if (cinfo.globalState == JConsts.DSTATE_BUFIMAGE) {
            cinfo.globalState = JConsts.DSTATE_STOPPING;
        } else if (cinfo.globalState != JConsts.DSTATE_STOPPING) {
            throw cinfo.err.errexit1(JError.JERR_BAD_STATE, cinfo.globalState);
        }
        while (!cinfo.inputctl.eoiReached) {
            if (cinfo.inputctl.consumeInput(cinfo) == JConsts.JPEG_SUSPENDED) {
                return false;
            }
        }
        cinfo.iio.termSource();
        JComApi.jpegAbort(cinfo);
        return true;
    }
}
