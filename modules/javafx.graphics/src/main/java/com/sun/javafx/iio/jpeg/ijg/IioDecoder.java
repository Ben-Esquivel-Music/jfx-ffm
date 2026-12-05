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

package com.sun.javafx.iio.jpeg.ijg;

import java.io.IOException;
import java.lang.foreign.Arena;

/**
 * One JPEG decode: the libjpeg source manager, error manager and ICC profile reassembly that OpenJFX's
 * {@code iio_api.c} put around IJG libjpeg, and its entry points. The stream is touched only through
 * {@link IioCallbacks#read} and {@link IioCallbacks#skip}, with exactly the arguments and in exactly the
 * order the C made those calls. Not thread-safe: one thread at a time.
 */
public final class IioDecoder {

    /** The C buffer size: "an efficiently freadable size" in the IJG library. */
    static final int IIO_STREAMBUF_SIZE = 4096;

    /** APP2, which carries the ICC profile. */
    private static final int IIO_ICC_MARKER = JConsts.JPEG_APP0 + 2;
    /** Bytes of an ICC APP2 before the profile data: "ICC_PROFILE\0", sequence number, marker count. */
    private static final int IIO_ICC_OVERHEAD_LEN = 14;
    private static final int IIO_MAX_BYTES_IN_MARKER = 65533;
    private static final int IIO_MAX_SEQ_NO = 255;

    private final JpegDecompress cinfo;
    private final IioCallbacks cb;

    final byte[] buf;
    int nextInputByte;
    int bytesInBuffer;

    private byte[] iccData;

    private int infoWidth;
    private int infoHeight;
    private int infoJpegColorSpace;
    private int infoOutColorSpace;
    private int infoNumComponents;

    /** The one-row buffer {@code jpeg_read_scanlines} fills; {@code null} outside {@link #decompress}. */
    private byte[] scanline;
    /** The {@code JSAMPARRAY} of {@link #scanline} alone. */
    private byte[][] scanlineRows;

    private boolean disposed;

    private IioDecoder(IioCallbacks cb) {
        this.cb = cb;
        cinfo = new JpegDecompress();
        cinfo.err = new JError(this);
        cinfo.iio = this;
        buf = new byte[IIO_STREAMBUF_SIZE];
    }

    /** {@code iio_warn_no_eoi}: the missing-EOI warning, a {@code null} message. */
    private void warnNoEoi() {
        try {
            cb.emitWarning(null);
        } catch (Throwable t) {
            throw new IioPending(t);
        }
    }

    /**
     * {@code iio_output_message}: a libjpeg warning. The JNI glue cleared any exception this upcall raised
     * (checkAndClearException), so a listener's exception is swallowed here and the decode goes on.
     */
    void outputMessage() {
        String message = cinfo.err.formatMessage();
        try {
            cb.emitWarning(message);
        } catch (Throwable swallowed) {
        }
    }

    /** {@code iio_init_source}. */
    void initSource() {
        nextInputByte = 0;
        bytesInBuffer = 0;
    }

    /**
     * {@code iio_fill_input_buffer}: one read of up to a buffer. The end of the stream means the EOI marker is
     * missing: such streams are accepted with a warning and a synthetic EOI.
     */
    void fillInputBuffer() {
        int ret = readStream();
        if (ret > IIO_STREAMBUF_SIZE) {
            ret = IIO_STREAMBUF_SIZE;
        }

        if (ret <= 0) {
            warnNoEoi();

            buf[0] = (byte) 0xFF;
            buf[1] = (byte) JConsts.JPEG_EOI;
            ret = 2;
        }

        nextInputByte = 0;
        bytesInBuffer = ret;
    }

    private int readStream() {
        try {
            return cb.read(buf, 0, IIO_STREAMBUF_SIZE);
        } catch (Throwable t) {
            throw new IioPending(t);
        }
    }

    /**
     * {@code iio_skip_input_data}: skips from the buffer, or empties it and makes one stream skip of the rest.
     * A short skip is accepted as is; the bytes not skipped are later read and discarded as extraneous data.
     * A negative count is a no-op.
     */
    void skipInputData(long numBytes) {
        if (numBytes < 0) {
            return;
        }

        long ret = bytesInBuffer;
        if (ret >= numBytes) {
            nextInputByte += (int) numBytes;
            bytesInBuffer -= (int) numBytes;
            return;
        }

        bytesInBuffer = 0;
        nextInputByte = 0;

        numBytes -= ret;

        ret = skipStream(numBytes);

        if (ret <= 0) {
            warnNoEoi();

            buf[0] = (byte) 0xFF;
            buf[1] = (byte) JConsts.JPEG_EOI;
            bytesInBuffer = 2;
            nextInputByte = 0;
        }
    }

    private long skipStream(long count) {
        try {
            return cb.skip(count);
        } catch (Throwable t) {
            throw new IioPending(t);
        }
    }

    /** {@code iio_term_source}: drops what is left in the buffer; nothing is pushed back. */
    void termSource() {
        if (bytesInBuffer > 0) {
            bytesInBuffer = 0;
        }
    }

    /** {@code iio_marker_is_icc}. */
    private static boolean markerIsIcc(JpegSavedMarker marker) {
        byte[] data = marker.data;
        return marker.marker == IIO_ICC_MARKER
                && marker.dataLength >= IIO_ICC_OVERHEAD_LEN
                && data[0] == 0x49
                && data[1] == 0x43
                && data[2] == 0x43
                && data[3] == 0x5F
                && data[4] == 0x50
                && data[5] == 0x52
                && data[6] == 0x4F
                && data[7] == 0x46
                && data[8] == 0x49
                && data[9] == 0x4C
                && data[10] == 0x45
                && data[11] == 0x0;
    }

    /**
     * {@code iio_read_icc_profile}: reassembles the profile from the saved APP2 markers by their sequence
     * numbers, which may start at 0 (some tools write that, against the ICC specification).
     */
    private void readIccProfile() throws IOException {
        int numMarkers = 0;
        int numFoundMarkers = 0;
        JpegSavedMarker[] iccMarkers = new JpegSavedMarker[IIO_MAX_SEQ_NO + 1];

        for (JpegSavedMarker marker = cinfo.markerList; marker != null; marker = marker.next) {
            if (markerIsIcc(marker)) {
                if (numMarkers == 0) {
                    numMarkers = marker.data[13] & 0xFF;
                } else if (numMarkers != (marker.data[13] & 0xFF)) {
                    throw new IOException("Invalid icc profile: inconsistent num_markers fields");
                }
                int seqNo = marker.data[12] & 0xFF;

                if (seqNo < 0 || seqNo > numMarkers) {
                    throw new IOException("Invalid icc profile: bad sequence number");
                }
                if (iccMarkers[seqNo] != null) {
                    throw new IOException("Invalid icc profile: duplicate sequence numbers");
                }
                iccMarkers[seqNo] = marker;
                numFoundMarkers++;
            }
        }

        if (numMarkers == 0) {
            return;
        }

        if (numMarkers != numFoundMarkers) {
            throw new IOException("Invalid icc profile: invalid number of icc markers");
        }

        int first = iccMarkers[0] != null ? 0 : 1;
        int last = numFoundMarkers + first;

        int totalLength = 0;
        for (int seqNo = first; seqNo < last; seqNo++) {
            if (iccMarkers[seqNo] == null) {
                throw new IOException("Invalid icc profile: missing sequence number");
            }
            int length = iccMarkers[seqNo].dataLength;
            if (IIO_ICC_OVERHEAD_LEN > length || length > IIO_MAX_BYTES_IN_MARKER) {
                throw new IOException("Invalid icc profile: invalid data length");
            }
            totalLength += length - IIO_ICC_OVERHEAD_LEN;
        }

        if (totalLength == 0) {
            throw new IOException("Invalid icc profile: found only empty markers");
        }

        byte[] data;
        try {
            data = new byte[totalLength];
        } catch (OutOfMemoryError e) {
            throw new OutOfMemoryError("Reading ICC profile");
        }
        iccData = data;

        int dst = 0;
        for (int seqNo = first; seqNo < last; seqNo++) {
            int length = iccMarkers[seqNo].dataLength - IIO_ICC_OVERHEAD_LEN;
            System.arraycopy(iccMarkers[seqNo].data, IIO_ICC_OVERHEAD_LEN, data, dst, length);
            dst += length;
        }
    }

    /**
     * {@code iio_create}: reads the header through {@code callbacks}, applies the colour-space fixups and
     * reassembles any embedded ICC profile. A tables-only datastream yields a decoder whose header is all 0.
     * A stream or listener exception leaves as the very object that was thrown ({@code IOException} included).
     */
    public static IioDecoder create(IioCallbacks callbacks) throws IOException {
        IioDecoder d;
        try {
            d = new IioDecoder(callbacks);
        } catch (OutOfMemoryError e) {
            throw new OutOfMemoryError("Initializing Reader");
        }
        JpegDecompress cinfo = d.cinfo;

        boolean tablesOnly;
        try {
            JdApiMin.jpegCreateDecompress(cinfo);

            // Keep the APP2 markers: they may carry an ICC profile.
            JdMarker.jpegSaveMarkers(cinfo, IIO_ICC_MARKER, 0xFFFF);

            d.bytesInBuffer = 0;
            d.nextInputByte = 0;

            d.initSource();

            int jret = JdApiMin.jpegReadHeader(cinfo, false);

            tablesOnly = jret == JConsts.JPEG_HEADER_TABLES_ONLY;
            if (tablesOnly) {
                d.termSource();
            } else {
                fixColorSpaces(cinfo);
            }
        } catch (IioPending p) {
            throw p.rethrow();
        } catch (JpegError e) {
            throw new IOException(cinfo.err.formatMessage());
        } catch (OutOfMemoryError e) {
            cinfo.err.errexit1(JError.JERR_OUT_OF_MEMORY, 2);
            throw new IOException(cinfo.err.formatMessage());
        }

        if (!tablesOnly) {
            d.readIccProfile();

            d.infoWidth = cinfo.imageWidth;
            d.infoHeight = cinfo.imageHeight;
            d.infoJpegColorSpace = cinfo.jpegColorSpace;
            d.infoOutColorSpace = cinfo.outColorSpace;
            d.infoNumComponents = cinfo.numComponents;
        }
        return d;
    }

    /** The adjustments {@code iio_create} makes to the colour spaces libjpeg guessed. */
    private static void fixColorSpaces(JpegDecompress cinfo) {
        switch (cinfo.jpegColorSpace) {
            case JConsts.JCS_YCbCr -> {
                // An Adobe transform other than 1 is not guessed at: the user reads such a file as a raster.
                if (cinfo.sawAdobeMarker && cinfo.adobeTransform != 1) {
                    cinfo.jpegColorSpace = JConsts.JCS_UNKNOWN;
                    cinfo.outColorSpace = JConsts.JCS_UNKNOWN;
                }
            }
            case JConsts.JCS_YCCK -> {
                if (cinfo.sawAdobeMarker && cinfo.adobeTransform != 2) {
                    cinfo.jpegColorSpace = JConsts.JCS_UNKNOWN;
                    cinfo.outColorSpace = JConsts.JCS_UNKNOWN;
                } else {
                    cinfo.outColorSpace = JConsts.JCS_RGB;
                }
            }
            case JConsts.JCS_CMYK -> {
                // Only a 4-channel image whose second two channels are not subsampled is taken to be CMYK.
                int hSamp0 = cinfo.compInfo[0].hSampFactor;
                int hSamp1 = cinfo.compInfo[1].hSampFactor;
                int hSamp2 = cinfo.compInfo[2].hSampFactor;

                int vSamp0 = cinfo.compInfo[0].vSampFactor;
                int vSamp1 = cinfo.compInfo[1].vSampFactor;
                int vSamp2 = cinfo.compInfo[2].vSampFactor;

                if ((hSamp1 > hSamp0 && hSamp2 > hSamp0) || (vSamp1 > vSamp0 && vSamp2 > vSamp0)) {
                    cinfo.jpegColorSpace = JConsts.JCS_YCCK;
                }

                cinfo.outColorSpace = JConsts.JCS_RGB;
            }
            default -> {
            }
        }
    }

    /** The image width, or 0 for a tables-only datastream. */
    public int imageWidth() {
        return infoWidth;
    }

    public int imageHeight() {
        return infoHeight;
    }

    /** The JPEG colour space after the fixups of {@link #create}, a {@code J_COLOR_SPACE} value. */
    public int jpegColorSpace() {
        return infoJpegColorSpace;
    }

    /** The output colour space the decoder produces by default, a {@code J_COLOR_SPACE} value. */
    public int outColorSpace() {
        return infoOutColorSpace;
    }

    public int numComponents() {
        return infoNumComponents;
    }

    /** The reassembled ICC profile, or {@code null} when the file has none (never an empty array). */
    public byte[] iccProfile() {
        return iccData;
    }

    /**
     * {@code iio_start_decompression}: starts decoding to {@code outColorSpace}, a {@code J_COLOR_SPACE} value,
     * at the largest of the scales 1/1, 1/2, 1/4 and 1/8 that still covers {@code destWidth} x
     * {@code destHeight}. The arena holds the coefficient arrays until it is closed.
     */
    public Geometry startDecompression(Arena arena, int outColorSpace, int destWidth, int destHeight)
            throws IOException {
        try {
            cinfo.outColorSpace = outColorSpace;

            cinfo.scaleNum = 1;

            float xScale = (float) destWidth / (float) cinfo.imageWidth;
            float yScale = (float) destHeight / (float) cinfo.imageHeight;
            float maxScale = xScale > yScale ? xScale : yScale;

            if (maxScale > 0.5) {
                cinfo.scaleDenom = 1;
            } else if (maxScale > 0.25) {
                cinfo.scaleDenom = 2;
            } else if (maxScale > 0.125) {
                cinfo.scaleDenom = 4;
            } else {
                cinfo.scaleDenom = 8;
            }

            JdApiStd.jpegStartDecompress(cinfo, arena);
        } catch (IioPending p) {
            throw p.rethrow();
        } catch (JpegError e) {
            throw new IOException(cinfo.err.formatMessage());
        } catch (OutOfMemoryError e) {
            cinfo.err.errexit1(JError.JERR_OUT_OF_MEMORY, 2);
            throw new IOException(cinfo.err.formatMessage());
        }

        return new Geometry(cinfo.outputWidth, cinfo.outputHeight, cinfo.outputComponents);
    }

    /** {@code iio_progress}: the listener's progress; its exception aborts the decode. */
    private void progress(int scanline) {
        try {
            cb.updateProgress(scanline);
        } catch (Throwable t) {
            throw new IioPending(t);
        }
    }

    /**
     * {@code iio_read_scanlines}: one progress call before each row is read, the row copied to {@code dst} at a
     * stride of {@code output_width * output_components}, the final progress call, then
     * {@code jpeg_finish_decompress}.
     */
    private void readScanlines(boolean reportProgress, byte[] dst) {
        int bytesPerRow = cinfo.outputWidth * cinfo.outputComponents;
        int row = 0;

        while (cinfo.outputScanline < cinfo.outputHeight) {
            if (reportProgress) {
                progress(cinfo.outputScanline);
            }

            if (JdApiStd.jpegReadScanlines(cinfo, scanlineRows, 1) == 1) {
                System.arraycopy(scanline, 0, dst, row, bytesPerRow);
                row += bytesPerRow;
            }
        }

        if (reportProgress) {
            progress(cinfo.outputHeight);
        }

        JdApiMin.jpegFinishDecompress(cinfo);
    }

    /**
     * {@code iio_decompress}: every scanline into {@code dst}, then {@code jpeg_finish_decompress}. The size
     * checks and the scanline allocation precede the decode and fail with
     * {@code OutOfMemoryError("Reading JPEG Stream")}, as the JNI glue's did.
     */
    public void decompress(boolean reportProgress, byte[] dst) throws IOException {
        long width = cinfo.outputWidth;
        long components = cinfo.outputComponents;
        long height = cinfo.outputHeight;
        if (!(width > 0 && components >= 0 && (0x7fffffff / width) > components)) {
            throw new OutOfMemoryError("Reading JPEG Stream");
        }
        long bytesPerRow = width * components;
        if (!(bytesPerRow > 0 && height >= 0 && (0x7fffffff / bytesPerRow) > height)) {
            throw new OutOfMemoryError("Reading JPEG Stream");
        }
        if (dst == null || dst.length < bytesPerRow * height) {
            throw new OutOfMemoryError("Reading JPEG Stream");
        }

        try {
            scanline = new byte[(int) bytesPerRow];
            scanlineRows = new byte[][] {scanline};
        } catch (OutOfMemoryError e) {
            throw new OutOfMemoryError("Reading JPEG Stream");
        }

        try {
            readScanlines(reportProgress, dst);
        } catch (IioPending p) {
            throw p.rethrow();
        } catch (JpegError e) {
            throw new IOException(cinfo.err.formatMessage());
        } catch (OutOfMemoryError e) {
            cinfo.err.errexit1(JError.JERR_OUT_OF_MEMORY, 2);
            throw new IOException(cinfo.err.formatMessage());
        } finally {
            scanline = null;
            scanlineRows = null;
        }
    }

    /** {@code iio_dispose}. Idempotent. */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        JdApiMin.jpegDestroyDecompress(cinfo);
        iccData = null;
    }

    /** The output geometry {@link #startDecompression} reports. */
    public record Geometry(int width, int height, int components) {
    }
}
