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
 * Port of the APPn and COM marker processors of {@code jdmarker.c} of IJG libjpeg 10, {@code examine_app0}
 * to {@code skip_variable}. A marker is saved, examined (APP0 for JFIF, APP14 for Adobe) or skipped. The
 * resume branch of {@code save_marker} and its bookkeeping run only when the data source suspends and are
 * omitted: {@link IioDecoder}'s source never suspends.
 */
final class JdMarkerAppn {

    static final int APP0_DATA_LEN = 14;
    static final int APP14_DATA_LEN = 12;
    /** Must be the largest of the above. */
    static final int APPN_DATA_LEN = 14;

    private JdMarkerAppn() {
    }

    /**
     * {@code examine_app0}: {@code datalen} bytes at {@code data}, {@code remaining} the length of the rest of
     * the marker. Only the JFIF arm has an effect; the others only traced.
     */
    private static void examineApp0(JpegDecompress cinfo, byte[] data, int datalen, int remaining) {
        if (datalen >= APP0_DATA_LEN
                && (data[0] & 0xFF) == 0x4A
                && (data[1] & 0xFF) == 0x46
                && (data[2] & 0xFF) == 0x49
                && (data[3] & 0xFF) == 0x46
                && (data[4] & 0xFF) == 0) {
            cinfo.sawJfifMarker = true;
            cinfo.jfifMajorVersion = data[5] & 0xFF;
            cinfo.jfifMinorVersion = data[6] & 0xFF;
            cinfo.densityUnit = data[7] & 0xFF;
            cinfo.xDensity = ((data[8] & 0xFF) << 8) + (data[9] & 0xFF);
            cinfo.yDensity = ((data[10] & 0xFF) << 8) + (data[11] & 0xFF);
            // Major version 1 or 2; anything else is an incompatible change, a warning since Hijaak got it wrong.
            if (cinfo.jfifMajorVersion != 1 && cinfo.jfifMajorVersion != 2) {
                cinfo.err.warnms2(JError.JWRN_JFIF_MAJOR, cinfo.jfifMajorVersion, cinfo.jfifMinorVersion);
            }
        }
    }

    /** {@code examine_app14}: only the Adobe arm has an effect; the other only traced. */
    private static void examineApp14(JpegDecompress cinfo, byte[] data, int datalen, int remaining) {
        if (datalen >= APP14_DATA_LEN
                && (data[0] & 0xFF) == 0x41
                && (data[1] & 0xFF) == 0x64
                && (data[2] & 0xFF) == 0x6F
                && (data[3] & 0xFF) == 0x62
                && (data[4] & 0xFF) == 0x65) {
            int transform = data[11] & 0xFF;
            cinfo.sawAdobeMarker = true;
            cinfo.adobeTransform = transform;
        }
    }

    /** {@code get_interesting_appn}: examines APP0 or APP14 without saving it. */
    static void getInterestingAppn(JpegDecompress cinfo) {
        byte[] b = new byte[APPN_DATA_LEN];

        int length = JdMarker.input2Bytes(cinfo);
        length -= 2;

        int numtoread;
        if (length >= APPN_DATA_LEN) {
            numtoread = APPN_DATA_LEN;
        } else if (length > 0) {
            numtoread = length;
        } else {
            numtoread = 0;
        }
        for (int i = 0; i < numtoread; i++) {
            b[i] = (byte) JdMarker.inputByte(cinfo);
        }
        length -= numtoread;

        switch (cinfo.unreadMarker) {
            case JdMarker.M_APP0 -> examineApp0(cinfo, b, numtoread, length);
            case JdMarker.M_APP14 -> examineApp14(cinfo, b, numtoread, length);
            default -> throw cinfo.err.errexit1(JError.JERR_UNKNOWN_MARKER, cinfo.unreadMarker);
        }

        if (length > 0) {
            cinfo.iio.skipInputData(length);
        }
    }

    /** {@code save_marker}: saves an APPn or COM marker into the marker list. */
    static void saveMarker(JpegDecompress cinfo) {
        JdMarker marker = cinfo.marker;
        JpegSavedMarker curMarker = null;
        int bytesRead;
        int dataLength;
        byte[] data;

        int length = JdMarker.input2Bytes(cinfo);
        length -= 2;
        if (length >= 0) {
            int limit;
            if (cinfo.unreadMarker == JdMarker.M_COM) {
                limit = marker.lengthLimitCom;
            } else {
                limit = marker.lengthLimitAppn[cinfo.unreadMarker - JdMarker.M_APP0];
            }
            if (Integer.compareUnsigned(length, limit) < 0) {
                limit = length;
            }
            data = cinfo.mem.allocLargeBytes(JdMarker.SIZEOF_SAVED_MARKER + Integer.toUnsignedLong(limit), limit);
            curMarker = new JpegSavedMarker();
            curMarker.next = null;
            curMarker.marker = cinfo.unreadMarker;
            curMarker.originalLength = length;
            curMarker.dataLength = limit;
            curMarker.data = data;
            bytesRead = 0;
            dataLength = limit;
        } else {
            bytesRead = 0;
            dataLength = 0;
            data = null;
        }

        IioDecoder src = cinfo.iio;
        while (bytesRead < dataLength) {
            if (src.bytesInBuffer == 0) {
                src.fillInputBuffer();
            }
            while (bytesRead < dataLength && src.bytesInBuffer > 0) {
                data[bytesRead] = src.buf[src.nextInputByte++];
                src.bytesInBuffer--;
                bytesRead++;
            }
        }

        if (curMarker != null) {
            if (cinfo.markerList == null) {
                cinfo.markerList = curMarker;
            } else {
                JpegSavedMarker prev = cinfo.markerList;
                while (prev.next != null) {
                    prev = prev.next;
                }
                prev.next = curMarker;
            }
            data = curMarker.data;
            length = curMarker.originalLength - dataLength;
        }

        switch (cinfo.unreadMarker) {
            case JdMarker.M_APP0 -> examineApp0(cinfo, data, dataLength, length);
            case JdMarker.M_APP14 -> examineApp14(cinfo, data, dataLength, length);
            default -> {
            }
        }

        if (length > 0) {
            cinfo.iio.skipInputData(length);
        }
    }

    /** {@code skip_variable}: skips an unknown or uninteresting variable-length marker. */
    static void skipVariable(JpegDecompress cinfo) {
        int length = JdMarker.input2Bytes(cinfo);
        length -= 2;

        if (length > 0) {
            cinfo.iio.skipInputData(length);
        }
    }
}
