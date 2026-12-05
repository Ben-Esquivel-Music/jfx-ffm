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
 * jerror.h:
 * Copyright (C) 1994-1997, Thomas G. Lane.
 * Modified 1997-2026 by Guido Vollbeding.
 * jerror.c:
 * Copyright (C) 1991-1998, Thomas G. Lane.
 * Modified 2012-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jerror.h} and {@code jerror.c} of IJG libjpeg 10: the message catalogue, the standard error
 * manager's state and its formatter. The {@code ERREXIT*} macros return a {@link JpegError} for the call site
 * to throw, where C's {@code error_exit} longjmps; warnings go to {@link IioDecoder#outputMessage()}. The
 * {@code TRACEMS*} macros are left out: the trace level is 0, so no trace message is ever shown.
 */
final class JError {

    static final int JMSG_NOMESSAGE = 0;
    static final int JERR_ARITH_NOTIMPL = 1;
    static final int JERR_BAD_ALIGN_TYPE = 2;
    static final int JERR_BAD_ALLOC_CHUNK = 3;
    static final int JERR_BAD_BUFFER_MODE = 4;
    static final int JERR_BAD_COMPONENT_ID = 5;
    static final int JERR_BAD_CROP_SPEC = 6;
    static final int JERR_BAD_DCT_COEF = 7;
    static final int JERR_BAD_DCTSIZE = 8;
    static final int JERR_BAD_DROP_SAMPLING = 9;
    static final int JERR_BAD_HUFF_TABLE = 10;
    static final int JERR_BAD_IN_COLORSPACE = 11;
    static final int JERR_BAD_J_COLORSPACE = 12;
    static final int JERR_BAD_LENGTH = 13;
    static final int JERR_BAD_LIB_VERSION = 14;
    static final int JERR_BAD_MCU_SIZE = 15;
    static final int JERR_BAD_POOL_ID = 16;
    static final int JERR_BAD_PRECISION = 17;
    static final int JERR_BAD_PROGRESSION = 18;
    static final int JERR_BAD_PROG_SCRIPT = 19;
    static final int JERR_BAD_SAMPLING = 20;
    static final int JERR_BAD_SCAN_SCRIPT = 21;
    static final int JERR_BAD_STATE = 22;
    static final int JERR_BAD_STRUCT_SIZE = 23;
    static final int JERR_BAD_VIRTUAL_ACCESS = 24;
    static final int JERR_BUFFER_SIZE = 25;
    static final int JERR_CANT_SUSPEND = 26;
    static final int JERR_CCIR601_NOTIMPL = 27;
    static final int JERR_COMPONENT_COUNT = 28;
    static final int JERR_CONVERSION_NOTIMPL = 29;
    static final int JERR_DAC_INDEX = 30;
    static final int JERR_DAC_VALUE = 31;
    static final int JERR_DHT_INDEX = 32;
    static final int JERR_DQT_INDEX = 33;
    static final int JERR_EMPTY_IMAGE = 34;
    static final int JERR_EMS_READ = 35;
    static final int JERR_EMS_WRITE = 36;
    static final int JERR_EOI_EXPECTED = 37;
    static final int JERR_FILE_READ = 38;
    static final int JERR_FILE_WRITE = 39;
    static final int JERR_FRACT_SAMPLE_NOTIMPL = 40;
    static final int JERR_HUFF_CLEN_OUTOFBOUNDS = 41;
    static final int JERR_HUFF_MISSING_CODE = 42;
    static final int JERR_IMAGE_TOO_BIG = 43;
    static final int JERR_INPUT_EMPTY = 44;
    static final int JERR_INPUT_EOF = 45;
    static final int JERR_MISMATCHED_QUANT_TABLE = 46;
    static final int JERR_MISSING_DATA = 47;
    static final int JERR_MODE_CHANGE = 48;
    static final int JERR_NOTIMPL = 49;
    static final int JERR_NOT_COMPILED = 50;
    static final int JERR_NO_ARITH_TABLE = 51;
    static final int JERR_NO_BACKING_STORE = 52;
    static final int JERR_NO_HUFF_TABLE = 53;
    static final int JERR_NO_IMAGE = 54;
    static final int JERR_NO_QUANT_TABLE = 55;
    static final int JERR_NO_SOI = 56;
    static final int JERR_OUT_OF_MEMORY = 57;
    static final int JERR_QUANT_COMPONENTS = 58;
    static final int JERR_QUANT_FEW_COLORS = 59;
    static final int JERR_QUANT_MANY_COLORS = 60;
    static final int JERR_SOF_BEFORE = 61;
    static final int JERR_SOF_DUPLICATE = 62;
    static final int JERR_SOF_NO_SOS = 63;
    static final int JERR_SOF_UNSUPPORTED = 64;
    static final int JERR_SOI_DUPLICATE = 65;
    static final int JERR_TFILE_CREATE = 66;
    static final int JERR_TFILE_READ = 67;
    static final int JERR_TFILE_SEEK = 68;
    static final int JERR_TFILE_WRITE = 69;
    static final int JERR_TOO_LITTLE_DATA = 70;
    static final int JERR_UNKNOWN_MARKER = 71;
    static final int JERR_VIRTUAL_BUG = 72;
    static final int JERR_WIDTH_OVERFLOW = 73;
    static final int JERR_XMS_READ = 74;
    static final int JERR_XMS_WRITE = 75;
    static final int JMSG_COPYRIGHT = 76;
    static final int JMSG_VERSION = 77;
    static final int JTRC_16BIT_TABLES = 78;
    static final int JTRC_ADOBE = 79;
    static final int JTRC_APP0 = 80;
    static final int JTRC_APP14 = 81;
    static final int JTRC_DAC = 82;
    static final int JTRC_DHT = 83;
    static final int JTRC_DQT = 84;
    static final int JTRC_DRI = 85;
    static final int JTRC_EMS_CLOSE = 86;
    static final int JTRC_EMS_OPEN = 87;
    static final int JTRC_EOI = 88;
    static final int JTRC_HUFFBITS = 89;
    static final int JTRC_JFIF = 90;
    static final int JTRC_JFIF_BADTHUMBNAILSIZE = 91;
    static final int JTRC_JFIF_EXTENSION = 92;
    static final int JTRC_JFIF_THUMBNAIL = 93;
    static final int JTRC_MISC_MARKER = 94;
    static final int JTRC_PARMLESS_MARKER = 95;
    static final int JTRC_QUANTVALS = 96;
    static final int JTRC_QUANT_3_NCOLORS = 97;
    static final int JTRC_QUANT_NCOLORS = 98;
    static final int JTRC_QUANT_SELECTED = 99;
    static final int JTRC_RECOVERY_ACTION = 100;
    static final int JTRC_RST = 101;
    static final int JTRC_SMOOTH_NOTIMPL = 102;
    static final int JTRC_SOF = 103;
    static final int JTRC_SOF_COMPONENT = 104;
    static final int JTRC_SOI = 105;
    static final int JTRC_SOS = 106;
    static final int JTRC_SOS_COMPONENT = 107;
    static final int JTRC_SOS_PARAMS = 108;
    static final int JTRC_TFILE_CLOSE = 109;
    static final int JTRC_TFILE_OPEN = 110;
    static final int JTRC_THUMB_JPEG = 111;
    static final int JTRC_THUMB_PALETTE = 112;
    static final int JTRC_THUMB_RGB = 113;
    static final int JTRC_UNKNOWN_IDS = 114;
    static final int JTRC_XMS_CLOSE = 115;
    static final int JTRC_XMS_OPEN = 116;
    static final int JWRN_ADOBE_XFORM = 117;
    static final int JWRN_ARITH_BAD_CODE = 118;
    static final int JWRN_BOGUS_PROGRESSION = 119;
    static final int JWRN_EXTRANEOUS_DATA = 120;
    static final int JWRN_HIT_MARKER = 121;
    static final int JWRN_HUFF_BAD_CODE = 122;
    static final int JWRN_JFIF_MAJOR = 123;
    static final int JWRN_JPEG_EOF = 124;
    static final int JWRN_MUST_RESYNC = 125;
    static final int JWRN_NOT_SEQUENTIAL = 126;
    static final int JWRN_TOO_MUCH_DATA = 127;
    static final int JMSG_LASTMSGCODE = 128;

    static final int JMSG_STR_PARM_MAX = 80;

    private static final int LAST_JPEG_MESSAGE = JMSG_LASTMSGCODE - 1;

    /** {@code jpeg_std_message_table}, the texts of {@code jerror.h} byte for byte, indexed by code. */
    static final String[] MESSAGES = {
        "Bogus message code %d",
        "Sorry, there are legal restrictions on arithmetic coding",
        "ALIGN_TYPE is wrong, please fix",
        "MAX_ALLOC_CHUNK is wrong, please fix",
        "Bogus buffer control mode",
        "Invalid component ID %d in SOS",
        "Invalid crop request",
        "DCT coefficient out of range",
        "DCT scaled block size %dx%d not supported",
        "Component index %d: mismatching sampling ratio %d:%d, %d:%d, %c",
        "Bogus Huffman table definition",
        "Bogus input colorspace",
        "Bogus JPEG colorspace",
        "Bogus marker length",
        "Wrong JPEG library version: library is %d, caller expects %d",
        "Sampling factors too large for interleaved scan",
        "Invalid memory pool code %d",
        "Unsupported JPEG data precision %d",
        "Invalid progressive parameters Ss=%d Se=%d Ah=%d Al=%d",
        "Invalid progressive parameters at scan script entry %d",
        "Bogus sampling factors",
        "Invalid scan script at entry %d",
        "Improper call to JPEG library in state %d",
        "JPEG parameter struct mismatch: library thinks size is %u, caller expects %u",
        "Bogus virtual array access",
        "Buffer passed to JPEG library is too small",
        "Suspension not allowed here",
        "CCIR601 sampling not implemented yet",
        "Too many color components: %d, max %d",
        "Unsupported color conversion request",
        "Bogus DAC index %d",
        "Bogus DAC value 0x%x",
        "Bogus DHT index %d",
        "Bogus DQT index %d",
        "Empty JPEG image (DNL not supported)",
        "Read from EMS failed",
        "Write to EMS failed",
        "Didn't expect more than one scan",
        "Input file read error",
        "Output file write error --- out of disk space?",
        "Fractional sampling not implemented yet",
        "Huffman code size table out of bounds",
        "Missing Huffman code table entry",
        "Maximum supported image dimension is %u pixels",
        "Empty input file",
        "Premature end of input file",
        "Cannot transcode due to multiple use of quantization table %d",
        "Scan script does not transmit all data",
        "Invalid color quantization mode change",
        "Not implemented yet",
        "Requested feature was omitted at compile time",
        "Arithmetic table 0x%02x was not defined",
        "Backing store not supported",
        "Huffman table 0x%02x was not defined",
        "JPEG datastream contains no image",
        "Quantization table 0x%02x was not defined",
        "Not a JPEG file: starts with 0x%02x 0x%02x",
        "Insufficient memory (case %d)",
        "Cannot quantize more than %d color components",
        "Cannot quantize to fewer than %d colors",
        "Cannot quantize to more than %d colors",
        "Invalid JPEG file structure: %s before SOF",
        "Invalid JPEG file structure: two SOF markers",
        "Invalid JPEG file structure: missing SOS marker",
        "Unsupported JPEG process: SOF type 0x%02x",
        "Invalid JPEG file structure: two SOI markers",
        "Failed to create temporary file %s",
        "Read failed on temporary file",
        "Seek failed on temporary file",
        "Write failed on temporary file --- out of disk space?",
        "Application transferred too few scanlines",
        "Unsupported marker type 0x%02x",
        "Virtual array controller messed up",
        "Image too wide for this implementation",
        "Read from XMS failed",
        "Write to XMS failed",
        "Copyright (C) 2026, Thomas G. Lane, Guido Vollbeding",
        "10  25-Jan-2026",
        "Caution: quantization tables are too coarse for baseline JPEG",
        "Adobe APP14 marker: version %d, flags 0x%04x 0x%04x, transform %d",
        "Unknown APP0 marker (not JFIF), length %u",
        "Unknown APP14 marker (not Adobe), length %u",
        "Define Arithmetic Conditioning 0x%02x: 0x%02x",
        "Define Huffman Table 0x%02x",
        "Define Quantization Table %d  precision %d",
        "Define Restart Interval %u",
        "Freed EMS handle %u",
        "Obtained EMS handle %u",
        "End Of Image",
        "        %3d %3d %3d %3d %3d %3d %3d %3d",
        "JFIF APP0 marker: version %d.%02d, density %dx%d  %d",
        "Warning: thumbnail image size does not match data length %u",
        "JFIF extension marker: type 0x%02x, length %u",
        "    with %d x %d thumbnail image",
        "Miscellaneous marker 0x%02x, length %u",
        "Unexpected marker 0x%02x",
        "        %4u %4u %4u %4u %4u %4u %4u %4u",
        "Quantizing to %d = %d*%d*%d colors",
        "Quantizing to %d colors",
        "Selected %d colors for quantization",
        "At marker 0x%02x, recovery action %d",
        "RST%d",
        "Smoothing not supported with nonstandard sampling ratios",
        "Start Of Frame 0x%02x: width=%u, height=%u, components=%d",
        "    Component %d: %dhx%dv q=%d",
        "Start Of Image",
        "Start Of Scan: %d components",
        "    Component %d: dc=%d ac=%d",
        "  Ss=%d, Se=%d, Ah=%d, Al=%d",
        "Closed temporary file %s",
        "Opened temporary file %s",
        "JFIF extension marker: JPEG-compressed thumbnail image, length %u",
        "JFIF extension marker: palette thumbnail image, length %u",
        "JFIF extension marker: RGB thumbnail image, length %u",
        "Unrecognized component IDs %d %d %d, assuming YCbCr",
        "Freed XMS handle %u",
        "Obtained XMS handle %u",
        "Unknown Adobe color transform code %d",
        "Corrupt JPEG data: bad arithmetic code",
        "Inconsistent progression sequence for component %d coefficient %d",
        "Corrupt JPEG data: %u extraneous bytes before marker 0x%02x",
        "Corrupt JPEG data: premature end of data segment",
        "Corrupt JPEG data: bad Huffman code",
        "Warning: unknown JFIF revision number %d.%02d",
        "Premature end of JPEG file",
        "Corrupt JPEG data: found marker 0x%02x instead of RST%d",
        "Invalid SOS parameters for sequential JPEG",
        "Application transferred too many scanlines",
    };

    private final IioDecoder iio;

    int msgCode;
    /** The {@code int} arm of {@code msg_parm}; no reachable format reads the arm the previous message wrote. */
    final int[] msgParmI = new int[8];
    /** The {@code char} arm of {@code msg_parm}. */
    String msgParmS;
    /** A C {@code long}: wraps at the platform's width. */
    long numWarnings;

    /** {@code jpeg_std_error}, with {@code iio_output_message} as the output method. */
    JError(IioDecoder iio) {
        this.iio = iio;
    }

    /** {@code emit_message} for a warning; only warnings reach it, as the trace macros are left out. */
    void emitMessage(int msgLevel) {
        if (msgLevel < 0) {
            if (numWarnings == 0) {
                iio.outputMessage();
            }
            numWarnings = JInt32.wrap(numWarnings + 1);
        }
    }

    /** {@code format_message}: the subset of {@code sprintf} the catalogue uses, printed as C prints it. */
    String formatMessage() {
        int code = msgCode;
        String msgtext = null;
        if (code > 0 && code <= LAST_JPEG_MESSAGE) {
            msgtext = MESSAGES[code];
        }
        if (msgtext == null) {
            msgParmI[0] = code;
            msgtext = MESSAGES[0];
        }
        int first = msgtext.indexOf('%');
        boolean isstring = first >= 0 && first + 1 < msgtext.length() && msgtext.charAt(first + 1) == 's';

        StringBuilder buffer = new StringBuilder(msgtext.length() + 16);
        int arg = 0;
        int i = 0;
        while (i < msgtext.length()) {
            char ch = msgtext.charAt(i++);
            if (ch != '%') {
                buffer.append(ch);
                continue;
            }
            boolean zeroPad = false;
            int width = 0;
            ch = msgtext.charAt(i++);
            if (ch == '0') {
                zeroPad = true;
                ch = msgtext.charAt(i++);
            }
            while (ch >= '0' && ch <= '9') {
                width = width * 10 + (ch - '0');
                ch = msgtext.charAt(i++);
            }
            String text;
            if (ch == 's') {
                text = isstring ? String.valueOf(msgParmS) : "";
            } else {
                int v = msgParmI[arg++];
                text = switch (ch) {
                    case 'd' -> Integer.toString(v);
                    case 'u' -> Integer.toUnsignedString(v);
                    case 'x' -> Integer.toHexString(v);
                    case 'c' -> String.valueOf((char) (v & 0xFF));
                    default -> "";
                };
            }
            pad(buffer, text, width, zeroPad);
        }
        return buffer.toString();
    }

    private static void pad(StringBuilder buffer, String text, int width, boolean zeroPad) {
        int fill = width - text.length();
        if (fill <= 0) {
            buffer.append(text);
        } else if (!zeroPad) {
            buffer.repeat(' ', fill).append(text);
        } else if (text.startsWith("-")) {
            buffer.append('-').repeat('0', fill).append(text, 1, text.length());
        } else {
            buffer.repeat('0', fill).append(text);
        }
    }

    /** {@code reset_error_mgr}. */
    void resetErrorMgr() {
        numWarnings = 0;
        msgCode = 0;
    }

    /** {@code ERREXIT}. */
    JpegError errexit(int code) {
        msgCode = code;
        return new JpegError();
    }

    /** {@code ERREXIT1}. */
    JpegError errexit1(int code, int p1) {
        msgCode = code;
        msgParmI[0] = p1;
        return new JpegError();
    }

    /** {@code ERREXIT2}. */
    JpegError errexit2(int code, int p1, int p2) {
        msgCode = code;
        msgParmI[0] = p1;
        msgParmI[1] = p2;
        return new JpegError();
    }

    /** {@code ERREXIT4}. */
    JpegError errexit4(int code, int p1, int p2, int p3, int p4) {
        msgCode = code;
        msgParmI[0] = p1;
        msgParmI[1] = p2;
        msgParmI[2] = p3;
        msgParmI[3] = p4;
        return new JpegError();
    }

    /** {@code ERREXITS}. */
    JpegError errexits(int code, String str) {
        msgCode = code;
        msgParmS = str.length() > JMSG_STR_PARM_MAX ? str.substring(0, JMSG_STR_PARM_MAX) : str;
        return new JpegError();
    }

    /** {@code WARNMS}. */
    void warnms(int code) {
        msgCode = code;
        emitMessage(-1);
    }

    /** {@code WARNMS1}. */
    void warnms1(int code, int p1) {
        msgCode = code;
        msgParmI[0] = p1;
        emitMessage(-1);
    }

    /** {@code WARNMS2}. */
    void warnms2(int code, int p1, int p2) {
        msgCode = code;
        msgParmI[0] = p1;
        msgParmI[1] = p2;
        emitMessage(-1);
    }
}
