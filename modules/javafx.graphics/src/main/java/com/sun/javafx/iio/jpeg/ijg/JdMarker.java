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
 * jdmarker.c:
 * Copyright (C) 1991-1998, Thomas G. Lane.
 * Modified 2009-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdmarker.c} of IJG libjpeg 10, less the APPn and COM processors, which are in
 * {@link JdMarkerAppn}. Branches that run only when the data source suspends are omitted: {@link IioDecoder}'s
 * source never suspends. For the same reason the marker reader works on the source's position directly instead
 * of on {@code INPUT_VARS} copies synchronised at restart points: without suspension the copies are always
 * written back before anyone else reads them. Arithmetic coding is compiled out, so DAC is skipped.
 */
final class JdMarker {

    static final int M_SOF0 = 0xc0;
    static final int M_SOF1 = 0xc1;
    static final int M_SOF2 = 0xc2;
    static final int M_SOF3 = 0xc3;
    static final int M_SOF5 = 0xc5;
    static final int M_SOF6 = 0xc6;
    static final int M_SOF7 = 0xc7;
    static final int M_JPG = 0xc8;
    static final int M_SOF9 = 0xc9;
    static final int M_SOF10 = 0xca;
    static final int M_SOF11 = 0xcb;
    static final int M_SOF13 = 0xcd;
    static final int M_SOF14 = 0xce;
    static final int M_SOF15 = 0xcf;
    static final int M_DHT = 0xc4;
    static final int M_DAC = 0xcc;
    static final int M_RST0 = 0xd0;
    static final int M_RST1 = 0xd1;
    static final int M_RST2 = 0xd2;
    static final int M_RST3 = 0xd3;
    static final int M_RST4 = 0xd4;
    static final int M_RST5 = 0xd5;
    static final int M_RST6 = 0xd6;
    static final int M_RST7 = 0xd7;
    static final int M_SOI = 0xd8;
    static final int M_EOI = 0xd9;
    static final int M_SOS = 0xda;
    static final int M_DQT = 0xdb;
    static final int M_DNL = 0xdc;
    static final int M_DRI = 0xdd;
    static final int M_DHP = 0xde;
    static final int M_EXP = 0xdf;
    static final int M_APP0 = 0xe0;
    static final int M_APP1 = 0xe1;
    static final int M_APP2 = 0xe2;
    static final int M_APP3 = 0xe3;
    static final int M_APP4 = 0xe4;
    static final int M_APP5 = 0xe5;
    static final int M_APP6 = 0xe6;
    static final int M_APP7 = 0xe7;
    static final int M_APP8 = 0xe8;
    static final int M_APP9 = 0xe9;
    static final int M_APP10 = 0xea;
    static final int M_APP11 = 0xeb;
    static final int M_APP12 = 0xec;
    static final int M_APP13 = 0xed;
    static final int M_APP14 = 0xee;
    static final int M_APP15 = 0xef;
    static final int M_JPG0 = 0xf0;
    static final int M_JPG8 = 0xf8;
    static final int M_JPG13 = 0xfd;
    static final int M_COM = 0xfe;
    static final int M_TEM = 0x01;
    static final int M_ERROR = 0x100;

    /** Values of {@link #processCom} and {@link #processAppn}: the {@code jpeg_marker_parser_method}s. */
    static final int SKIP_VARIABLE = 0;
    static final int GET_INTERESTING_APPN = 1;
    static final int SAVE_MARKER = 2;

    /** {@code SIZEOF(struct jpeg_marker_struct)} on both 64-bit targets. */
    static final long SIZEOF_SAVED_MARKER = 32;

    boolean sawSoi;
    boolean sawSof;
    int nextRestartNum;
    /** {@code unsigned int}. */
    int discardedBytes;

    int processCom;
    final int[] processAppn = new int[16];

    /** {@code unsigned int}. */
    int lengthLimitCom;
    /** {@code unsigned int}. */
    final int[] lengthLimitAppn = new int[16];

    /** C's stack arrays of {@code get_dht}, kept here so that a DHT segment allocates none. */
    final int[] dhtBits = new int[17];
    final int[] dhtHuffval = new int[256];

    /** {@code INPUT_BYTE}. */
    static int inputByte(JpegDecompress cinfo) {
        IioDecoder src = cinfo.iio;
        if (src.bytesInBuffer == 0) {
            src.fillInputBuffer();
        }
        src.bytesInBuffer--;
        return src.buf[src.nextInputByte++] & 0xFF;
    }

    /** {@code INPUT_2BYTES}: an unsigned 16-bit big-endian value. */
    static int input2Bytes(JpegDecompress cinfo) {
        int v = inputByte(cinfo) << 8;
        return v + inputByte(cinfo);
    }

    /** {@code get_soi}. */
    private static void getSoi(JpegDecompress cinfo) {
        if (cinfo.marker.sawSoi) {
            throw cinfo.err.errexit(JError.JERR_SOI_DUPLICATE);
        }

        cinfo.restartInterval = 0;

        cinfo.jpegColorSpace = JConsts.JCS_UNKNOWN;
        cinfo.colorTransform = JConsts.JCT_NONE;
        cinfo.ccir601Sampling = false;

        cinfo.sawJfifMarker = false;
        cinfo.jfifMajorVersion = 1;
        cinfo.jfifMinorVersion = 1;
        cinfo.densityUnit = 0;
        cinfo.xDensity = 1;
        cinfo.yDensity = 1;
        cinfo.sawAdobeMarker = false;
        cinfo.adobeTransform = 0;

        cinfo.marker.sawSoi = true;
    }

    /** {@code get_sof}. */
    private static void getSof(JpegDecompress cinfo, boolean isBaseline, boolean isProg, boolean isArith) {
        cinfo.isBaseline = isBaseline;
        cinfo.progressiveMode = isProg;
        cinfo.arithCode = isArith;

        int length = input2Bytes(cinfo);

        cinfo.dataPrecision = inputByte(cinfo);
        cinfo.imageHeight = input2Bytes(cinfo);
        cinfo.imageWidth = input2Bytes(cinfo);
        cinfo.numComponents = inputByte(cinfo);

        length -= 8;

        if (cinfo.marker.sawSof) {
            throw cinfo.err.errexit(JError.JERR_SOF_DUPLICATE);
        }

        if (cinfo.imageHeight <= 0 || cinfo.imageWidth <= 0 || cinfo.numComponents <= 0) {
            throw cinfo.err.errexit(JError.JERR_EMPTY_IMAGE);
        }

        if (length != cinfo.numComponents * 3) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }

        if (cinfo.compInfo == null) {
            cinfo.mem.checkSmall((long) cinfo.numComponents * JMemMgr.SIZEOF_STRUCT_BOUND);
            JpegComponentInfo[] compInfo = new JpegComponentInfo[cinfo.numComponents];
            for (int ci = 0; ci < compInfo.length; ci++) {
                compInfo[ci] = new JpegComponentInfo();
            }
            cinfo.compInfo = compInfo;
        }

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            int c = inputByte(cinfo);
            int compptr = 0;
            for (int i = 0; i < ci; i++, compptr++) {
                if (c == cinfo.compInfo[compptr].componentId) {
                    compptr = 0;
                    c = cinfo.compInfo[compptr].componentId;
                    compptr++;
                    for (i = 1; i < ci; i++, compptr++) {
                        if (cinfo.compInfo[compptr].componentId > c) {
                            c = cinfo.compInfo[compptr].componentId;
                        }
                    }
                    c++;
                    break;
                }
            }
            JpegComponentInfo comp = cinfo.compInfo[compptr];
            comp.componentId = c;
            comp.componentIndex = ci;
            c = inputByte(cinfo);
            comp.hSampFactor = (c >> 4) & 15;
            comp.vSampFactor = c & 15;
            comp.quantTblNo = inputByte(cinfo);
        }

        cinfo.marker.sawSof = true;
    }

    /** {@code get_sos}. */
    private static void getSos(JpegDecompress cinfo) {
        if (!cinfo.marker.sawSof) {
            throw cinfo.err.errexits(JError.JERR_SOF_BEFORE, "SOS");
        }

        int length = input2Bytes(cinfo);

        int n = inputByte(cinfo);

        if (length != n * 2 + 6 || n > JConsts.MAX_COMPS_IN_SCAN || (n == 0 && !cinfo.progressiveMode)) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }

        cinfo.compsInScan = n;

        for (int i = 0; i < n; i++) {
            int c = inputByte(cinfo);

            for (int ci = 0; ci < i; ci++) {
                if (c == cinfo.curCompInfo[ci].componentId) {
                    c = cinfo.curCompInfo[0].componentId;
                    for (ci = 1; ci < i; ci++) {
                        JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                        if (compptr.componentId > c) {
                            c = compptr.componentId;
                        }
                    }
                    c++;
                    break;
                }
            }

            JpegComponentInfo found = null;
            for (int ci = 0; ci < cinfo.numComponents; ci++) {
                if (c == cinfo.compInfo[ci].componentId) {
                    found = cinfo.compInfo[ci];
                    break;
                }
            }
            if (found == null) {
                throw cinfo.err.errexit1(JError.JERR_BAD_COMPONENT_ID, c);
            }

            cinfo.curCompInfo[i] = found;
            c = inputByte(cinfo);
            found.dcTblNo = (c >> 4) & 15;
            found.acTblNo = c & 15;
        }

        int c = inputByte(cinfo);
        cinfo.ss = c;
        c = inputByte(cinfo);
        cinfo.se = c;
        c = inputByte(cinfo);
        cinfo.ah = (c >> 4) & 15;
        cinfo.al = c & 15;

        cinfo.marker.nextRestartNum = 0;

        if (n != 0) {
            cinfo.inputScanNumber++;
        }
    }

    /** {@code get_dht}. */
    private static void getDht(JpegDecompress cinfo) {
        int[] bits = cinfo.marker.dhtBits;
        int[] huffval = cinfo.marker.dhtHuffval;

        int length = input2Bytes(cinfo);
        length -= 2;

        while (length > 16) {
            int index = inputByte(cinfo);

            bits[0] = 0;
            int count = 0;
            for (int i = 1; i <= 16; i++) {
                bits[i] = inputByte(cinfo);
                count += bits[i];
            }

            length -= 1 + 16;

            if (count > 256 || count > length) {
                throw cinfo.err.errexit(JError.JERR_BAD_HUFF_TABLE);
            }

            for (int i = 0; i < count; i++) {
                huffval[i] = inputByte(cinfo);
            }

            length -= count;

            JHuffTbl[] htblptr;
            if ((index & 0x10) != 0) {
                index -= 0x10;
                htblptr = cinfo.acHuffTblPtrs;
            } else {
                htblptr = cinfo.dcHuffTblPtrs;
            }

            if (index < 0 || index >= JConsts.NUM_HUFF_TBLS) {
                throw cinfo.err.errexit1(JError.JERR_DHT_INDEX, index);
            }

            if (htblptr[index] == null) {
                htblptr[index] = JComApi.jpegAllocHuffTable();
            }

            System.arraycopy(bits, 0, htblptr[index].bits, 0, bits.length);
            if (count > 0) {
                System.arraycopy(huffval, 0, htblptr[index].huffval, 0, count);
            }
        }

        if (length != 0) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }
    }

    /** {@code get_dqt}; the {@code trace_level >= 2} block is left out (the trace level is 0). */
    private static void getDqt(JpegDecompress cinfo) {
        int length = input2Bytes(cinfo);
        length -= 2;

        while (length > 0) {
            length--;
            int n = inputByte(cinfo);
            int prec = n >> 4;
            n &= 0x0F;

            if (n >= JConsts.NUM_QUANT_TBLS) {
                throw cinfo.err.errexit1(JError.JERR_DQT_INDEX, n);
            }

            if (cinfo.quantTblPtrs[n] == null) {
                cinfo.quantTblPtrs[n] = JComApi.jpegAllocQuantTable();
            }
            JQuantTbl quantPtr = cinfo.quantTblPtrs[n];

            int count;
            if (prec != 0) {
                if (length < JConsts.DCTSIZE2 * 2) {
                    for (int i = 0; i < JConsts.DCTSIZE2; i++) {
                        quantPtr.quantval[i] = 1;
                    }
                    count = length >> 1;
                } else {
                    count = JConsts.DCTSIZE2;
                }
            } else {
                if (length < JConsts.DCTSIZE2) {
                    for (int i = 0; i < JConsts.DCTSIZE2; i++) {
                        quantPtr.quantval[i] = 1;
                    }
                    count = length;
                } else {
                    count = JConsts.DCTSIZE2;
                }
            }

            int[] naturalOrder = switch (count) {
                case 2 * 2 -> JUtils.jpeg_natural_order2;
                case 3 * 3 -> JUtils.jpeg_natural_order3;
                case 4 * 4 -> JUtils.jpeg_natural_order4;
                case 5 * 5 -> JUtils.jpeg_natural_order5;
                case 6 * 6 -> JUtils.jpeg_natural_order6;
                case 7 * 7 -> JUtils.jpeg_natural_order7;
                default -> JUtils.jpeg_natural_order;
            };

            for (int i = 0; i < count; i++) {
                int tmp = prec != 0 ? input2Bytes(cinfo) : inputByte(cinfo);
                quantPtr.quantval[naturalOrder[i]] = tmp;
            }

            length -= count;
            if (prec != 0) {
                length -= count;
            }
        }

        if (length != 0) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }
    }

    /** {@code get_dri}. */
    private static void getDri(JpegDecompress cinfo) {
        int length = input2Bytes(cinfo);

        if (length != 4) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }

        cinfo.restartInterval = input2Bytes(cinfo);
    }

    /** {@code get_lse}; each {@code goto bad} is a {@link #badLse} throw at the same point. */
    private static void getLse(JpegDecompress cinfo) {
        if (!cinfo.marker.sawSof) {
            throw cinfo.err.errexits(JError.JERR_SOF_BEFORE, "LSE");
        }

        if (cinfo.numComponents < 3) {
            throw badLse(cinfo);
        }

        int length = input2Bytes(cinfo);

        if (length != 24) {
            throw cinfo.err.errexit(JError.JERR_BAD_LENGTH);
        }

        if (inputByte(cinfo) != 0x0D) {
            throw cinfo.err.errexit1(JError.JERR_UNKNOWN_MARKER, cinfo.unreadMarker);
        }
        cinfo.lseMaxtrans = input2Bytes(cinfo);
        if (inputByte(cinfo) != 3
                || inputByte(cinfo) != cinfo.compInfo[1].componentId
                || inputByte(cinfo) != cinfo.compInfo[0].componentId
                || inputByte(cinfo) != cinfo.compInfo[2].componentId
                || inputByte(cinfo) != 0x80
                || input2Bytes(cinfo) != 0
                || input2Bytes(cinfo) != 0
                || inputByte(cinfo) != 0
                || input2Bytes(cinfo) != 1
                || input2Bytes(cinfo) != 0
                || inputByte(cinfo) != 0
                || input2Bytes(cinfo) != 1
                || input2Bytes(cinfo) != 0) {
            throw badLse(cinfo);
        }

        cinfo.colorTransform = JConsts.JCT_SUBTRACT_GREEN;
    }

    private static JpegError badLse(JpegDecompress cinfo) {
        return cinfo.err.errexit(JError.JERR_CONVERSION_NOTIMPL);
    }

    /** {@code next_marker}: the result is never 0 or 0xFF, but need not be a valid marker code. */
    private static void nextMarker(JpegDecompress cinfo) {
        int c;
        for (;;) {
            c = inputByte(cinfo);
            while (c != 0xFF) {
                cinfo.marker.discardedBytes++;
                c = inputByte(cinfo);
            }
            do {
                c = inputByte(cinfo);
            } while (c == 0xFF);
            if (c != 0) {
                break;
            }
            cinfo.marker.discardedBytes += 2;
        }

        if (cinfo.marker.discardedBytes != 0) {
            cinfo.err.warnms2(JError.JWRN_EXTRANEOUS_DATA, cinfo.marker.discardedBytes, c);
            cinfo.marker.discardedBytes = 0;
        }

        cinfo.unreadMarker = c;
    }

    /** {@code first_marker}: SOI must come first, with no garbage or fill before it. */
    private static void firstMarker(JpegDecompress cinfo) {
        int c = inputByte(cinfo);
        int c2 = inputByte(cinfo);
        if (c != 0xFF || c2 != M_SOI) {
            throw cinfo.err.errexit2(JError.JERR_NO_SOI, c, c2);
        }

        cinfo.unreadMarker = c2;
    }

    /** {@code read_markers}: reads markers until SOS or EOI; may return a pseudo SOS (no components). */
    int readMarkers(JpegDecompress cinfo) {
        for (;;) {
            if (cinfo.unreadMarker == 0) {
                if (!cinfo.marker.sawSoi) {
                    firstMarker(cinfo);
                } else {
                    nextMarker(cinfo);
                }
            }
            switch (cinfo.unreadMarker) {
                case M_SOI -> getSoi(cinfo);
                case M_SOF0 -> getSof(cinfo, true, false, false);
                case M_SOF1 -> getSof(cinfo, false, false, false);
                case M_SOF2 -> getSof(cinfo, false, true, false);
                case M_SOF9 -> getSof(cinfo, false, false, true);
                case M_SOF10 -> getSof(cinfo, false, true, true);
                case M_SOF3, M_SOF5, M_SOF6, M_SOF7, M_JPG, M_SOF11, M_SOF13, M_SOF14, M_SOF15 ->
                    throw cinfo.err.errexit1(JError.JERR_SOF_UNSUPPORTED, cinfo.unreadMarker);
                case M_SOS -> {
                    getSos(cinfo);
                    cinfo.unreadMarker = 0;
                    return JConsts.JPEG_REACHED_SOS;
                }
                case M_EOI -> {
                    cinfo.unreadMarker = 0;
                    return JConsts.JPEG_REACHED_EOI;
                }
                case M_DAC -> JdMarkerAppn.skipVariable(cinfo);
                case M_DHT -> getDht(cinfo);
                case M_DQT -> getDqt(cinfo);
                case M_DRI -> getDri(cinfo);
                case M_JPG8 -> getLse(cinfo);
                case M_APP0, M_APP1, M_APP2, M_APP3, M_APP4, M_APP5, M_APP6, M_APP7, M_APP8, M_APP9, M_APP10,
                     M_APP11, M_APP12, M_APP13, M_APP14, M_APP15 ->
                    processMarker(cinfo, processAppn[cinfo.unreadMarker - M_APP0]);
                case M_COM -> processMarker(cinfo, processCom);
                case M_RST0, M_RST1, M_RST2, M_RST3, M_RST4, M_RST5, M_RST6, M_RST7, M_TEM -> {
                }
                case M_DNL -> JdMarkerAppn.skipVariable(cinfo);
                default -> throw cinfo.err.errexit1(JError.JERR_UNKNOWN_MARKER, cinfo.unreadMarker);
            }
            cinfo.unreadMarker = 0;
        }
    }

    /** Calls the {@code jpeg_marker_parser_method} that {@code processor} names. */
    private static void processMarker(JpegDecompress cinfo, int processor) {
        switch (processor) {
            case GET_INTERESTING_APPN -> JdMarkerAppn.getInterestingAppn(cinfo);
            case SAVE_MARKER -> JdMarkerAppn.saveMarker(cinfo);
            default -> JdMarkerAppn.skipVariable(cinfo);
        }
    }

    /**
     * {@code read_restart_marker}: reads the restart marker expected next; if another marker is there, the
     * recovery of {@link #jpegResyncToRestart} applies.
     */
    void readRestartMarker(JpegDecompress cinfo) {
        if (cinfo.unreadMarker == 0) {
            nextMarker(cinfo);
        }

        if (cinfo.unreadMarker == M_RST0 + nextRestartNum) {
            cinfo.unreadMarker = 0;
        } else {
            jpegResyncToRestart(cinfo, nextRestartNum);
        }

        nextRestartNum = (nextRestartNum + 1) & 7;
    }

    /**
     * {@code jpeg_resync_to_restart}. The input cannot be backed up, so the actions are: 1, discard the
     * marker and let the entropy decoder resume at the next byte; 2, read forward to the next marker and
     * decide again; 3, leave the marker unread, so the entropy decoder fills an empty segment with zeros and
     * the marker is processed again. A restart marker at most two counts behind the expected one gets 2, at
     * most two ahead gets 3, the expected one or one further away gets 1; any other valid marker gets 3 (it
     * must not overrun the end of the scan), and a code below SOF0, which is no marker at all, gets 2.
     */
    static void jpegResyncToRestart(JpegDecompress cinfo, int desired) {
        int marker = cinfo.unreadMarker;
        int action;

        cinfo.err.warnms2(JError.JWRN_MUST_RESYNC, marker, desired);

        for (;;) {
            if (marker < M_SOF0) {
                action = 2;
            } else if (marker < M_RST0 || marker > M_RST7) {
                action = 3;
            } else {
                if (marker == M_RST0 + ((desired + 1) & 7) || marker == M_RST0 + ((desired + 2) & 7)) {
                    action = 3;
                } else if (marker == M_RST0 + ((desired - 1) & 7) || marker == M_RST0 + ((desired - 2) & 7)) {
                    action = 2;
                } else {
                    action = 1;
                }
            }
            switch (action) {
                case 1 -> {
                    cinfo.unreadMarker = 0;
                    return;
                }
                case 2 -> {
                    nextMarker(cinfo);
                    marker = cinfo.unreadMarker;
                }
                default -> {
                    return;
                }
            }
        }
    }

    /** {@code reset_marker_reader}. */
    void resetMarkerReader(JpegDecompress cinfo) {
        cinfo.compInfo = null;
        cinfo.inputScanNumber = 0;
        cinfo.unreadMarker = 0;
        sawSoi = false;
        sawSof = false;
        discardedBytes = 0;
    }

    /** {@code jinit_marker_reader}: APP0 and APP14 are examined and discarded, COM and other APPn skipped. */
    static void jinitMarkerReader(JpegDecompress cinfo) {
        JdMarker marker = new JdMarker();
        cinfo.marker = marker;
        marker.processCom = SKIP_VARIABLE;
        marker.lengthLimitCom = 0;
        for (int i = 0; i < 16; i++) {
            marker.processAppn[i] = SKIP_VARIABLE;
            marker.lengthLimitAppn[i] = 0;
        }
        marker.processAppn[0] = GET_INTERESTING_APPN;
        marker.processAppn[14] = GET_INTERESTING_APPN;
        marker.resetMarkerReader(cinfo);
    }

    /** {@code jpeg_save_markers}. */
    static void jpegSaveMarkers(JpegDecompress cinfo, int markerCode, int lengthLimit) {
        JdMarker marker = cinfo.marker;

        long maxlength = JInt32.wrap(JMemMgr.MAX_ALLOC_CHUNK - SIZEOF_SAVED_MARKER);
        if (JInt32.wrap(Integer.toUnsignedLong(lengthLimit)) > maxlength) {
            lengthLimit = (int) maxlength;
        }

        int processor;
        if (lengthLimit != 0) {
            processor = SAVE_MARKER;
            if (markerCode == M_APP0 && Integer.compareUnsigned(lengthLimit, JdMarkerAppn.APP0_DATA_LEN) < 0) {
                lengthLimit = JdMarkerAppn.APP0_DATA_LEN;
            } else if (markerCode == M_APP14
                    && Integer.compareUnsigned(lengthLimit, JdMarkerAppn.APP14_DATA_LEN) < 0) {
                lengthLimit = JdMarkerAppn.APP14_DATA_LEN;
            }
        } else {
            processor = SKIP_VARIABLE;
            if (markerCode == M_APP0 || markerCode == M_APP14) {
                processor = GET_INTERESTING_APPN;
            }
        }

        if (markerCode == M_COM) {
            marker.processCom = processor;
            marker.lengthLimitCom = lengthLimit;
        } else if (markerCode >= M_APP0 && markerCode <= M_APP15) {
            marker.processAppn[markerCode - M_APP0] = processor;
            marker.lengthLimitAppn[markerCode - M_APP0] = lengthLimit;
        } else {
            throw cinfo.err.errexit1(JError.JERR_UNKNOWN_MARKER, markerCode);
        }
    }
}
