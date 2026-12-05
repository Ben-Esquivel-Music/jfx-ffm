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

package test.com.sun.javafx.iio;

import com.sun.javafx.iio.ImageFrame;
import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.ImageStorage;
import com.sun.javafx.iio.ImageStorage.ImageType;
import com.sun.javafx.iio.ImageStorageException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Frame;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Header;
import test.com.sun.javafx.iio.JpegSmartScaleCorpus.Scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A JPEG whose component count the loader has no image type for is refused when the loader is
 * created, with an {@code IOException} that names the count.
 * <p>
 * libjpeg guesses no colour space for 2 or for 5 to 10 components, so the decoder reports
 * {@code JCS_UNKNOWN} and would pass the samples through unconverted; the loader maps only 1, 3
 * and 4 such components to an image type. Without the refusal the image loaded into a frame whose
 * type was {@code null}, which its first consumer failed on with a {@code NullPointerException}.
 * <p>
 * The images are built from the one-component grey corpus member, so the refused counts and the
 * loading counts differ in the count alone.
 */
public class JpegComponentCountTest {

    private static final int SOF0 = 0xC0;
    private static final int SIZE = 32;

    @ParameterizedTest
    @ValueSource(ints = {2, 5, 10})
    void anUnsupportedComponentCountIsRefusedWhenTheLoaderIsCreated(int count) {
        byte[] jpeg = withComponents(count);

        IOException thrown = assertThrows(IOException.class, () -> JpegTestSupport.newLoader(jpeg),
                () -> "a JPEG of " + count + " components must be refused");
        assertEquals("Unsupported JPEG component count: " + count, thrown.getMessage());
    }

    /**
     * libjpeg guesses grey for one component, YCbCr from the ids 1 to 3 and YCCK from the ids 1 to
     * 4; the decoder converts the last two to RGB.
     */
    @ParameterizedTest
    @CsvSource({"1, GRAY", "3, RGB", "4, RGB"})
    void aSupportedComponentCountBuiltTheSameWayLoads(int count, ImageType expected) throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(withComponents(count));
        ImageFrame frame;
        try {
            frame = loader.load(0, 0, 0, true, true, 1, 1);
        } finally {
            loader.dispose();
        }

        assertNotNull(frame, () -> "a JPEG of " + count + " components must decode");
        assertEquals(SIZE, frame.getWidth(), "frame width");
        assertEquals(SIZE, frame.getHeight(), "frame height");
        assertEquals(expected, frame.getImageType(), "frame image type");
    }

    @Test
    void imageStorageReportsTheRefusalAsAnImageStorageException() {
        byte[] jpeg = withComponents(2);

        ImageStorageException thrown = assertThrows(ImageStorageException.class,
                () -> ImageStorage.getInstance().loadAll(new ByteArrayInputStream(jpeg), null, 0, 0, true, 1, true),
                "ImageStorage must report a refused JPEG like any other bad one");
        IOException cause = assertInstanceOf(IOException.class, thrown.getCause(),
                () -> "the cause must be the loader's refusal, but was " + thrown.getCause());
        assertEquals("Unsupported JPEG component count: 2", cause.getMessage());
    }

    /**
     * The grey corpus member with its frame header rewritten for {@code count} components, ids 1
     * to {@code count}, each sampled 1x1 with the grey component's quantisation table, and its one
     * scan repeated once per component, each copy selecting that component.
     */
    private static byte[] withComponents(int count) {
        byte[] gray = JpegTestSupport.requireResource(JpegTestSupport.GRAY);
        Header header = JpegSmartScaleCorpus.parse(gray);
        Frame frame = header.frame();
        if (frame.marker() != SOF0 || frame.components().size() != 1 || header.scans().size() != 1
                || frame.width() != SIZE || frame.height() != SIZE) {
            throw new IllegalStateException("expected a " + SIZE + "x" + SIZE
                    + " baseline frame of one component and one scan");
        }
        Scan scan = header.scans().get(0);
        int quantTable = gray[frame.components().get(0).offset() + 2];

        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(gray, frame.offset() + 4, 5);
        payload.write(count);
        for (int id = 1; id <= count; id++) {
            payload.write(id);
            payload.write(0x11);
            payload.write(quantTable);
        }

        int frameEnd = frame.offset() + 2 + (((gray[frame.offset() + 2] & 0xFF) << 8)
                | (gray[frame.offset() + 3] & 0xFF));
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        jpeg.write(gray, 0, frame.offset());
        jpeg.writeBytes(JpegTestSupport.markerSegment(frame.marker(), payload.toByteArray()));
        jpeg.write(gray, frameEnd, scan.offset() - frameEnd);
        for (int id = 1; id <= count; id++) {
            byte[] copy = Arrays.copyOfRange(gray, scan.offset(), scan.entropyEnd());
            copy[5] = (byte) id;
            jpeg.writeBytes(copy);
        }
        jpeg.write(gray, scan.entropyEnd(), gray.length - scan.entropyEnd());
        return jpeg.toByteArray();
    }
}
