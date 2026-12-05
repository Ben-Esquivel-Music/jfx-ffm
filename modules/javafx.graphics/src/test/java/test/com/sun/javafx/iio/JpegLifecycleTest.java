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
import com.sun.javafx.iio.ImageLoadListener;
import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.ImageMetadata;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the loader's lifecycle: what may be called twice, what must fail, and where the failure is
 * raised.
 * <p>
 * The decoder is held in a single field, released by {@code IioDecoder.dispose} and reset to
 * {@code null}, and {@code load} disposes in its own {@code finally} whether it succeeded or not.
 * Everything below follows from that, and none of it is enforced by the type system, so a rewrite
 * can get every pixel right and still release the wrong thing twice.
 *
 * <h2>A second {@code load}</h2>
 * Calling {@code load} a second time, and calling {@code load} after {@code dispose}, are the same
 * case: a loader is spent as soon as {@code load} returns - successfully or not - because its
 * {@code finally} disposed the decoder and nulled the field. Under JNI that case was a native null
 * dereference: {@code startDecompression} cast the zeroed {@code long} to a pointer and read through
 * it without a check, a segmentation fault that took the surefire fork with it, so those two tests
 * could not be written here and were only described. {@code load} checks the field first and reports
 * {@code IOException("Invalid JPEG decoder handle")} instead. That is a defined outcome, it is
 * testable in-process, and it is pinned below: a spent loader is still not reusable, only the way it
 * says so changed - a crash became an exception, which no caller could have depended on.
 */
public class JpegLifecycleTest {

    /** A small, valid baseline JPEG; the lifecycle does not depend on the picture. */
    private static byte[] fixture;

    @BeforeAll
    static void createFixture() {
        fixture = JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(64, 48),
                JpegTestSupport.QUALITY, false);
    }

    /**
     * {@code dispose} on a loader that has never decoded releases the decoder that the constructor
     * created. This is the path {@code ImageStorage} takes whenever a caller loads
     * metadata and then abandons the image.
     */
    @Test
    void disposeWithoutLoadIsHarmless() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        assertDoesNotThrow(loader::dispose, "disposing an unused loader must not throw");
    }

    /**
     * {@code dispose} is idempotent. It has to be: {@code load} already disposed the loader, and
     * every caller in the codebase disposes again in its own {@code finally}. The guard is the
     * {@code isDisposed} flag plus the nulled decoder field, and dropping either one turns this into
     * a double release.
     */
    @Test
    void disposeIsIdempotent() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        loader.dispose();
        assertDoesNotThrow(loader::dispose, "a second dispose must be a no-op, not a double free");
        assertDoesNotThrow(loader::dispose, "and so must a third");
    }

    /**
     * The ordinary caller's sequence: load, then dispose in a {@code finally}. {@code load} has
     * already disposed by then, so this is the double dispose that happens in production on every
     * single image.
     */
    @Test
    void disposeAfterASuccessfulLoadIsHarmless() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        ImageFrame frame = loader.load(0, 0, 0, true, true, 1, 1);
        assertNotNull(frame, "the fixture must decode");
        assertDoesNotThrow(loader::dispose, "disposing after load must not free anything twice");
    }

    /**
     * A second {@code load} on a loader that has already decoded is refused by the decoder check of
     * {@code load}: its {@code finally} disposed the decoder and nulled the field, and {@code load}
     * reports a {@code null} decoder as an {@code IOException} rather than dereferencing it as the JNI
     * code did. The loader stays disposable afterwards.
     */
    @Test
    void aSecondLoadIsRefusedWithAnInvalidDecoderHandle() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        assertNotNull(loader.load(0, 0, 0, true, true, 1, 1), "the first load must decode");

        IOException thrown = assertThrows(IOException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "a loader is spent once load has returned, so a second load must be refused");
        assertEquals("Invalid JPEG decoder handle", thrown.getMessage());
        assertDoesNotThrow(loader::dispose, "a refused load must leave the loader disposable");
    }

    /** The same case reached the other way round: {@code dispose} first, then {@code load}. */
    @Test
    void loadAfterDisposeIsRefusedWithAnInvalidDecoderHandle() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        loader.dispose();

        IOException thrown = assertThrows(IOException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "a disposed loader must refuse to load");
        assertEquals("Invalid JPEG decoder handle", thrown.getMessage());
        assertDoesNotThrow(loader::dispose, "and must still be disposable afterwards");
    }

    /**
     * Asking for an image index other than 0 returns null, and does so before the loader is locked
     * or the decoder is touched - so the loader is still usable and still has to be
     * disposed. JPEG holds one image per stream; this is how a caller finds that out.
     */
    @Test
    void aSecondImageIndexReturnsNullAndLeavesTheLoaderUsable() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        try {
            assertNull(loader.load(1, 0, 0, true, true, 1, 1),
                    "a JPEG stream has exactly one image, so index 1 must return null");
            assertNotNull(loader.load(0, 0, 0, true, true, 1, 1),
                    "the rejected index must not have consumed the loader");
        } finally {
            loader.dispose();
        }
    }

    /**
     * Re-entering {@code load} from the metadata callback is rejected by {@code JPEGImageLoader}'s
     * own lock, and the {@code IllegalStateException} escapes the outer {@code load} unchanged.
     * <p>
     * This is the one form of "load called twice" that can be tested in-process, and it is the
     * interesting one: the metadata callback is delivered by the loader itself, before the decoder
     * starts, so the lock rejects the second entry before the decoder is touched. The exception
     * leaves the outer {@code load} before its decode {@code try}, so it is not wrapped; the outer
     * {@code load} still unlocks and disposes on its way out. A loader left locked would refuse the
     * further {@code load} below with the same {@code IllegalStateException}, and {@code dispose}
     * would skip it because it tests {@code isLocked} first, so its decoder would never be released.
     * One unlocked but not disposed would decode instead.
     */
    @Test
    void aRecursiveLoadFromTheMetadataCallbackIsRejected() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        loader.addListener(new ReentrantListener(true));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "re-entering load from a listener must be rejected");
        assertEquals("Recursive loading is not allowed.", thrown.getMessage());
        assertSpent(loader);
    }

    /**
     * A listener's own exception from the metadata callback leaves {@code load} as that very
     * object, not wrapped like a failure of the decode, and the loader is unlocked and disposed
     * all the same. The listener throws only once, so the further {@code load} is decided by the
     * loader's state alone.
     */
    @Test
    void aListenerThrowingFromTheMetadataCallbackLeavesTheLoaderSpent() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        RuntimeException failure = new RuntimeException("thrown by the metadata listener");
        loader.addListener(new ThrowingMetadataListener(failure));

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "a listener's exception from the metadata callback must abort the load");
        assertSame(failure, thrown, () -> "load must throw the listener's own exception unchanged,"
                + " but threw " + thrown);
        assertSpent(loader);
    }

    /**
     * An {@code Error} from a listener, such as an {@code OutOfMemoryError}, takes the same way out
     * as a {@code RuntimeException}; without this test only the {@code RuntimeException} half of
     * that way out would be checked.
     */
    @Test
    void anErrorThrownFromTheMetadataCallbackLeavesTheLoaderSpent() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        ListenerError failure = new ListenerError();
        loader.addListener(new ThrowingMetadataListener(failure));

        ListenerError thrown = assertThrows(ListenerError.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "a listener's error from the metadata callback must abort the load");
        assertSame(failure, thrown, () -> "load must throw the listener's own error unchanged, but threw " + thrown);
        assertSpent(loader);
    }

    /**
     * A listener that re-enters {@code load} from the metadata callback and catches the refusal
     * itself must leave the outer {@code load} undisturbed: the refused inner call never held the
     * lock, so it must neither release the outer call's lock nor dispose its decoder. The outer
     * {@code load} then decodes exactly what a plain decode of the fixture does.
     */
    @Test
    void aRecursiveLoadRefusedAndCaughtByTheListenerLeavesTheOuterLoadIntact() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        SwallowingReentrantListener listener = new SwallowingReentrantListener();
        loader.addListener(listener);

        ImageFrame frame;
        try {
            frame = loader.load(0, 0, 0, true, true, 1, 1);
        } finally {
            loader.dispose();
        }

        assertEquals(1, listener.failures.size(), () -> "the listener must have re-entered exactly once,"
                + " but recorded " + listener.failures);
        IllegalStateException refusal = assertInstanceOf(IllegalStateException.class, listener.failures.get(0),
                () -> "the inner load must be refused by the lock, but failed with " + listener.failures.get(0));
        assertEquals("Recursive loading is not allowed.", refusal.getMessage());
        assertNotNull(frame, "the outer load must decode");
        assertArrayEquals(JpegTestSupport.decode(fixture, JpegTestSupport.FULL).pixels(),
                JpegTestSupport.pixels(frame), "the outer load must decode what a plain decode does");
    }

    /**
     * Re-entering {@code load} from the progress callback is rejected too, but it comes back
     * wrapped: the progress callback runs from inside {@code IioDecoder.decompress}, which carries the
     * {@code IllegalStateException} out of libjpeg unchanged and rethrows it, and {@code load}'s
     * {@code catch (Throwable t) -> new IOException(t)} wraps it on the way out.
     * <p>
     * This is the most valuable assertion in this class. It is the only place a test can observe
     * what happens when a listener called from inside the running decoder throws an unchecked
     * exception: the exception must survive, must not be replaced by a generic JPEG error, and the
     * loader must still be unlocked and disposed on the way out - which the next two assertions
     * check by disposing again and by decoding a fresh loader afterwards.
     */
    @Test
    void aRecursiveLoadFromTheProgressCallbackSurfacesAsAWrappedIOException() throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(fixture);
        loader.addListener(new ReentrantListener(false));

        IOException thrown = assertThrows(IOException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "an exception thrown inside a decoder callback must not be swallowed");
        IllegalStateException cause = assertInstanceOf(IllegalStateException.class, thrown.getCause(),
                () -> "load must carry the listener's own exception as the cause, but the cause was "
                        + thrown.getCause());
        assertEquals("Recursive loading is not allowed.", cause.getMessage());

        assertDoesNotThrow(loader::dispose,
                "load must have unlocked and disposed on its way out, even failing from a callback");
        assertNotNull(JpegTestSupport.decode(fixture, JpegTestSupport.FULL),
                "a failure inside a callback must not leave the decoder unusable for everyone else");
    }

    /**
     * {@code loader} is unlocked and disposed: a further {@code load} gets past the lock and finds
     * no decoder, and {@code dispose} is a no-op.
     */
    private static void assertSpent(ImageLoader loader) {
        IOException thrown = assertThrows(IOException.class,
                () -> loader.load(0, 0, 0, true, true, 1, 1),
                "a load that failed before the decode must leave the loader unlocked and disposed");
        assertEquals("Invalid JPEG decoder handle", thrown.getMessage());
        assertDoesNotThrow(loader::dispose, "a spent loader must still be disposable");
    }

    /**
     * Calls {@code load} again from a callback, once. {@code fromMetadata} chooses which callback -
     * before the decoder is touched, or from inside it.
     */
    private static final class ReentrantListener implements ImageLoadListener {

        private final boolean fromMetadata;
        private boolean reentered;

        ReentrantListener(boolean fromMetadata) {
            this.fromMetadata = fromMetadata;
        }

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
            if (!fromMetadata) {
                reenter(loader);
            }
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
            if (fromMetadata) {
                reenter(loader);
            }
        }

        private void reenter(ImageLoader loader) {
            if (reentered) {
                return;
            }
            reentered = true;
            try {
                // The same loader on purpose: two loaders would be independent, each with its own
                // decoder, and the lock exists to stop one loader being driven twice.
                loader.load(0, 0, 0, true, true, 1, 1);
            } catch (IOException e) {
                // The recursive call is expected to be refused by the lock, which throws
                // IllegalStateException; an IOException here would mean it got further than that,
                // and letting it escape as an unchecked exception would hide which one happened.
                throw new IllegalStateException("the recursive load failed with an IOException"
                        + " instead of being refused by the lock", e);
            }
        }
    }

    /** Thrown by a listener; not a JDK error type, so it cannot be mistaken for a real JVM failure. */
    private static final class ListenerError extends Error {

        ListenerError() {
            super("thrown by the metadata listener");
        }
    }

    /** Throws the given exception or error from the first metadata callback and from no other. */
    private static final class ThrowingMetadataListener implements ImageLoadListener {

        private final RuntimeException exception;
        private final Error error;
        private boolean threw;

        ThrowingMetadataListener(RuntimeException exception) {
            this.exception = exception;
            this.error = null;
        }

        ThrowingMetadataListener(Error error) {
            this.exception = null;
            this.error = error;
        }

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
            if (threw) {
                return;
            }
            threw = true;
            if (exception != null) {
                throw exception;
            }
            throw error;
        }
    }

    /** Re-enters {@code load} from the first metadata callback and records, instead of throwing, its failure. */
    private static final class SwallowingReentrantListener implements ImageLoadListener {

        private final List<Exception> failures = new ArrayList<>();
        private boolean reentered;

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
            if (reentered) {
                return;
            }
            reentered = true;
            try {
                loader.load(0, 0, 0, true, true, 1, 1);
            } catch (IOException | RuntimeException e) {
                failures.add(e);
            }
        }
    }
}
