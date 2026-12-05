/*
 * Copyright (c) 2009, 2026, Oracle and/or its affiliates. All rights reserved.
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

package com.sun.javafx.iio.jpeg;

import com.sun.javafx.iio.ImageFrame;
import com.sun.javafx.iio.ImageMetadata;
import com.sun.javafx.iio.ImageStorage.ImageType;
import com.sun.javafx.iio.common.ImageLoaderImpl;
import com.sun.javafx.iio.common.ImageTools;
import com.sun.javafx.iio.jpeg.ijg.IioCallbacks;
import com.sun.javafx.iio.jpeg.ijg.IioDecoder;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;

public class JPEGImageLoader extends ImageLoaderImpl {

    // IJG Color codes.
    public static final int JCS_UNKNOWN = 0;       // error/unspecified
    public static final int JCS_GRAYSCALE = 1;     // monochrome
    public static final int JCS_RGB = 2;           // red/green/blue
    public static final int JCS_YCbCr = 3;         // Y/Cb/Cr (also known as YUV)
    public static final int JCS_CMYK = 4;          // C/M/Y/K
    public static final int JCS_YCC = 5;           // PhotoYCC
    public static final int JCS_RGBA = 6;          // RGB-Alpha
    public static final int JCS_YCbCrA = 7;        // Y/Cb/Cr/Alpha
    // 8 and 9 were old "Legacy" codes which the old code never identified
    // on reading anyway.  Support for writing them is being dropped, too.
    public static final int JCS_YCCA = 10;         // PhotoYCC-Alpha
    public static final int JCS_YCCK = 11;         // Y/Cb/Cr/K
    /**
     * The IJG decoder for this reader. It is assigned in the constructor and
     * set to null by dispose to avoid disposing twice.
     */
    private IioDecoder decoder;
    /**
     * The stream the decoder pulls compressed bytes from, through the read and
     * skip methods of {@link Callbacks}.
     */
    private final InputStream input;
    /** Set from the image header read by the decoder */
    private int inWidth;
    /** Set from the image header read by the decoder */
    private int inHeight;
    /**
     * Set from the image header read by the decoder.  A modified
     * IJG+NIFTY colorspace code.
     */
    private int inColorSpaceCode;
    /**
     * Set from the image header read by the decoder.  A modified
     * IJG+NIFTY colorspace code.
     */
    private int outColorSpaceCode;
    /** Set from the image header read by the decoder */
    private byte[] iccData;
    /** Set by setOutputAttributes after starting decompression. */
    private int outWidth;
    /** Set by setOutputAttributes after starting decompression. */
    private int outHeight;
    private ImageType outImageType;

    private boolean isDisposed = false;

    private Lock accessLock = new Lock();

    /*
     * Called when the image header has been read.
     */
    private void setInputAttributes(int width,
            int height,
            int colorSpaceCode,
            int outColorSpaceCode,
            int numComponents,
            byte[] iccData) throws IOException {
        this.inWidth = width;
        this.inHeight = height;
        this.inColorSpaceCode = colorSpaceCode;
        this.outColorSpaceCode = outColorSpaceCode;
        this.iccData = iccData;

        // Set outImageType.
        switch (outColorSpaceCode) {
            case JCS_GRAYSCALE:
                this.outImageType = ImageType.GRAY;
                break;
            case JCS_YCbCr:
            case JCS_YCC:
            case JCS_RGB:
                this.outImageType = ImageType.RGB;
                break;
            case JCS_CMYK:
            case JCS_YCbCrA:
            case JCS_YCCA:
            case JCS_YCCK:
            case JCS_RGBA:
                this.outImageType = ImageType.RGBA_PRE;
                break;
            case JCS_UNKNOWN:
                switch (numComponents) {
                    case 1:
                        this.outImageType = ImageType.GRAY;
                        break;
                    case 3:
                        this.outImageType = ImageType.RGB;
                        break;
                    case 4:
                        this.outImageType = ImageType.RGBA_PRE;
                        break;
                    default:
                        throw new IOException("Unsupported JPEG component count: " + numComponents);
                }
                break;
            default:
                throw new IOException("Unsupported JPEG color space: " + outColorSpaceCode);
        }
    }

    /*
     * Called after starting decompression.
     */
    private void setOutputAttributes(int width, int height) {
        this.outWidth = width;
        this.outHeight = height;
    }

    /*
     * Called by the decoder's progress callback, once per scanline before it
     * is read and once more with the output height.
     */
    void updateImageProgress(int outLinesDecoded) {
        updateImageProgress(100.0F * outLinesDecoded / outHeight);
    }

    JPEGImageLoader(InputStream input) throws IOException {
        super(JPEGDescriptor.getInstance());
        if (input == null) {
            throw new IllegalArgumentException("input == null!");
        }
        this.input = input;

        try {
            initDecompressor();
        } catch (IOException | RuntimeException | Error e) {
            dispose();
            throw e;
        }

        if (this.decoder == null) {
            dispose();
            throw new IOException("Unable to initialize JPEG decompressor");
        }
    }

    /*
     * Creates the decoder and reads the image header. A tables-only datastream
     * leaves the header width 0, for which no input attributes are set.
     */
    private void initDecompressor() throws IOException {
        this.decoder = IioDecoder.create(new Callbacks());
        if (decoder.imageWidth() != 0) {
            setInputAttributes(decoder.imageWidth(), decoder.imageHeight(),
                    decoder.jpegColorSpace(), decoder.outColorSpace(),
                    decoder.numComponents(), decoder.iccProfile());
        }
    }

    @Override
    public synchronized void dispose() {
        if(!accessLock.isLocked() && !isDisposed) {
            isDisposed = true;
            if (decoder != null) {
                decoder.dispose();
                decoder = null;
            }
        }
    }

    @Override
    public ImageFrame load(int imageIndex, double w, double h, boolean preserveAspectRatio, boolean smooth,
                           float screenPixelScale, float imagePixelScale) throws IOException {
        ImageTools.validateMaxDimensions(w, h, imagePixelScale);

        if (imageIndex != 0) {
            return null;
        }

        accessLock.lock();

        int width;
        int height;
        ImageMetadata md;
        // A listener may throw from the metadata callback. The loader is then spent, as after the decode,
        // but the listener's exception is passed on unchanged rather than wrapped like a decode failure.
        try {
            // Determine output image dimensions.
            int[] widthHeight = ImageTools.computeDimensions(
                inWidth, inHeight, (int)(w * imagePixelScale), (int)(h * imagePixelScale), preserveAspectRatio);
            width = widthHeight[0];
            height = widthHeight[1];

            md = new ImageMetadata(null, true,
                    null, null, null, null, null,
                    width, height, null, null, null);

            updateImageMetadata(md);
        } catch (RuntimeException | Error e) {
            accessLock.unlock();
            dispose();
            throw e;
        }

        ByteBuffer buffer = null;

        int outNumComponents;
        // Holds the coefficient arrays of a multi-scan image; confined to this thread for the one decode.
        Arena arena = Arena.ofConfined();
        try {
            if (decoder == null) {
                throw new IOException("Invalid JPEG decoder handle");
            }
            IioDecoder.Geometry geometry = decoder.startDecompression(arena,
                    outColorSpaceCode, width, height);
            setOutputAttributes(geometry.width(), geometry.height());
            outNumComponents = geometry.components();

            if (outWidth < 0 || outHeight < 0 || outNumComponents < 0) {
               throw new IOException("negative dimension.");
            }
            if (outWidth > (Integer.MAX_VALUE / outNumComponents)) {
               throw new IOException("bad width.");
            }
            int scanlineStride = outWidth * outNumComponents;
            if (scanlineStride > (Integer.MAX_VALUE / outHeight)) {
               throw new IOException("bad height.");
            }

            byte[] array = new byte[scanlineStride*outHeight];
            buffer = ByteBuffer.wrap(array);
            decoder.decompress(listeners != null && !listeners.isEmpty(), array);
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException(t);
        } finally {
            accessLock.unlock();
            dispose();
            arena.close();
        }

        if (buffer == null) {
            throw new IOException("Error decompressing JPEG stream!");
        }

        // Check whether the decompressed image has been scaled to the correct
        // dimensions. If not, downscale it here. Note outData, outHeight, and
        // outWidth refer to the image as returned by the decompressor. This
        // image might have been downscaled from the original source by a factor
        // of N/8 where 1 <= N <=8.
        if (outWidth != width || outHeight != height) {
            buffer = ImageTools.scaleImage(buffer,
                    outWidth, outHeight, outNumComponents, width, height, smooth);
        }

        return new ImageFrame(outImageType, buffer,
                width, height, width * outNumComponents, imagePixelScale, md);
    }

    /** The decoder's view of this loader: the stream, the warnings and the progress. */
    private final class Callbacks implements IioCallbacks {

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return input.read(buffer, offset, length);
        }

        @Override
        public long skip(long count) throws IOException {
            return input.skip(count);
        }

        @Override
        public void emitWarning(String message) {
            JPEGImageLoader.this.emitWarning(message);
        }

        @Override
        public void updateProgress(int scanline) {
            updateImageProgress(scanline);
        }
    }

    private static class Lock {
        private boolean locked;

        public Lock() {
            locked = false;
        }

        public synchronized boolean isLocked() {
            return locked;
        }

        public synchronized void lock() {
            if (locked) {
                throw new IllegalStateException("Recursive loading is not allowed.");
            }
            locked = true;
        }

        public synchronized void unlock() {
            if (!locked) {
                throw new IllegalStateException("Invalid loader state.");
            }
            locked = false;
        }
    }
}
