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

package test.com.sun.glass.ui.win;

import com.sun.glass.ui.win.WinGlassNativeShim;
import com.sun.glass.ui.win.WinGlassNativeShim.PostedMessage;
import com.sun.glass.ui.win.WinGlassNativeShim.SentMessage;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static test.com.sun.glass.ui.win.WinNativeToolkit.hex;

/**
 * A toolkit that a second {@code gwin_app_create} displaced: toolkit A is created on one thread, toolkit B on another,
 * and B's window is published in place of A's, which lives on. JavaFX never does this; a caller of the C ABI can.
 * Each test runs in a {@link WinGlassChild} JVM, every toolkit on a daemon thread of its own.
 * <ul>
 * <li>When A destroys its own window on its own thread, which stays alive, a {@code gwin_invoke_and_wait} queued for
 * A returns {@code GWIN_ERR_NO_TOOLKIT}, its runnable not run, while one queued for B stays blocked, B stays published
 * and {@code DllMain} retires nothing; B's end then releases B's call.</li>
 * <li>A's {@code gwin_run_loop} returns when A's window is closed by a posted {@code WM_CLOSE}, and by a sent one,
 * with no {@code WM_QUIT} and nothing else posted to A's thread by the test; B stays published and runs a
 * {@code gwin_invoke_later}.</li>
 * <li>A nested event loop A entered before B existed returns when a posted {@code WM_CLOSE} closes A's window, and
 * then A's {@code gwin_run_loop} returns.</li>
 * </ul>
 * A call is counted as queued by the counter of queued cross-thread calls, which moves only once a call is linked
 * for its toolkit window and its message is sent; a run in which a call was not seen queued is invalid, not a pass.
 */
@EnabledOnOs(OS.WINDOWS)
public class WinDisplacedToolkitNativeTest {

    /** How long a scenario waits for any one step that should happen. */
    private static final int WAIT_MILLIS = 8_000;

    /** How long a scenario waits for a step that should not happen. */
    private static final int HOLD_MILLIS = 2_000;

    private static String noToolkit;

    @BeforeAll
    static void requireNatives() {
        WinGlassNatives.require();
        noToolkit = Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_NO_TOOLKIT"));
    }

    /*
     * The calls queued for the displaced toolkit.
     */

    @Test
    @Timeout(120)
    public void destroyingTheDisplacedToolkitWindowReleasesTheCallQueuedForItAndOnlyThatOne() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinDisplacedToolkitNativeTest.class,
                "displacedWindowDestroyed");
        System.out.println("displaced window destroyed: " + run.values());
        assertStarted(run, "a");
        if (!"1".equals(run.value("ca.queued"))) {
            fail("INVALID RUN, not a pass: the call for A was never seen queued (the counter of queued cross-thread"
                    + " calls at exactly 1) within " + WAIT_MILLIS + " ms: " + run.describe());
        }
        assertStarted(run, "b");
        if (!publicationOf(run, "b").equals(run.value("b.publishedAtStart"))) {
            fail("INVALID RUN, not a pass: B's gwin_app_create did not publish B's window in place of A's, so A was"
                    + " not displaced: " + run.describe());
        }
        if (!"2".equals(run.value("cb.queued"))) {
            fail("INVALID RUN, not a pass: the call for B was never seen queued (the counter of queued cross-thread"
                    + " calls at exactly 2) within " + WAIT_MILLIS + " ms: " + run.describe());
        }
        if (!"true".equals(run.value("ca.blockedAtDestroy"))) {
            fail("INVALID RUN, not a pass: the call for A had returned before A's window was destroyed, so the run"
                    + " tested nothing: " + run.describe());
        }
        assertEquals("true", run.value("a.destroyStep"), "A did not run its destroy step: " + run.describe());
        assertEquals("true", run.value("a.destroyed"),
                "DestroyWindow of A's toolkit window on A's thread failed: " + run.describe());
        assertEquals("false", run.value("afterDestroy.aWindow"), run.describe());
        assertEquals("true", run.value("ca.returned"), "the gwin_invoke_and_wait queued for the displaced toolkit A"
                + " did not return within " + WAIT_MILLIS + " ms of A's window being destroyed on A's thread, which"
                + " still lives: " + run.describe());
        assertEquals(noToolkit, run.value("ca.status"), run.describe());
        assertEquals("false", run.value("ca.ran"),
                "the runnable of the call queued for A ran although A's window was destroyed: " + run.describe());
        assertEquals(publicationOf(run, "b"), run.value("afterDestroy.published"),
                "destroying the displaced toolkit A's window changed B's publication: " + run.describe());
        assertEquals("true", run.value("cb.blockedAfterHold"), "the gwin_invoke_and_wait queued for B returned"
                + " within " + HOLD_MILLIS + " ms of A's window being destroyed, although B still lives: "
                + run.describe());
        assertEquals("2", run.value("afterDestroy.queued"), run.describe());
        assertEquals("0", run.value("afterDestroy.dllMainRetire"), "DllMain retired a thread's publication, so the"
                + " call for A may have been released by a thread end and not by A's window: " + run.describe());
        assertEquals("true", run.value("b.terminateStep"), "B did not run its terminate step: " + run.describe());
        assertEquals("true", run.value("cb.returned"), "the gwin_invoke_and_wait queued for B did not return within "
                + WAIT_MILLIS + " ms of B's gwin_terminate_loop: " + run.describe());
        assertEquals(noToolkit, run.value("cb.status"), run.describe());
        assertEquals("false", run.value("cb.ran"), run.describe());
        assertEquals("0x0,0", run.value("afterTerminate.published"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. Neither toolkit pumps, so each call stays queued until something releases it:
     * A destroys its own window in a step on its thread and then waits, alive, and B ends its toolkit with
     * {@code gwin_terminate_loop} in a step on its thread.
     */
    static void displacedWindowDestroyed(Map<String, String> out) {
        ToolkitThread a = ToolkitThread.embedded("A");
        if (!recordStart(out, "a", a)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        QueuedCall ca = QueuedCall.start("CA");
        if (!awaitQueued(out, "ca", 1)) {
            return;
        }
        ToolkitThread b = ToolkitThread.embedded("B");
        if (!recordStart(out, "b", b)) {
            return;
        }
        out.put("b.publishedAtStart", published());
        QueuedCall cb = QueuedCall.start("CB");
        if (!awaitQueued(out, "cb", 2)) {
            return;
        }
        out.put("ca.blockedAtDestroy", Boolean.toString(!ca.hasReturned()));
        out.put("a.destroyStep", Boolean.toString(a.runStep(() -> out.put("a.destroyed",
                Boolean.toString(WinGlassNativeShim.destroyWindow(a.hwnd()))), WAIT_MILLIS)));
        out.put("ca.returned", Boolean.toString(ca.await(WAIT_MILLIS)));
        ca.record(out, "ca");
        out.put("afterDestroy.aWindow", Boolean.toString(WinGlassNativeShim.isWindow(a.hwnd())));
        out.put("afterDestroy.published", published());
        out.put("cb.blockedAfterHold", Boolean.toString(!cb.await(HOLD_MILLIS)));
        out.put("afterDestroy.queued", counter(WinGlassNativeShim.COUNTER_ACTION_QUEUED));
        out.put("afterDestroy.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        out.put("b.terminateStep", Boolean.toString(b.runStep(WinGlassNativeShim::toolkitTerminateLoop, WAIT_MILLIS)));
        out.put("cb.returned", Boolean.toString(cb.await(WAIT_MILLIS)));
        cb.record(out, "cb");
        out.put("afterTerminate.published", published());
        a.release();
        b.release();
    }

    /*
     * The displaced toolkit's run loop.
     */

    @Test
    @Timeout(120)
    public void theDisplacedToolkitsRunLoopReturnsWhenAPostedCloseDestroysItsWindow() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinDisplacedToolkitNativeTest.class, "displacedLoopPosted");
        System.out.println("displaced loop, posted close: " + run.values());
        assertDisplaced(run);
        assertEquals("true", run.value("close.posted"), "the WM_CLOSE was not posted to A's window: "
                + run.describe());
        assertDisplacedLoopReturned(run, "a posted WM_CLOSE");
    }

    /** Runs in {@link WinGlassChild}. */
    static void displacedLoopPosted(Map<String, String> out) {
        displacedLoop(out, false);
    }

    @Test
    @Timeout(120)
    public void theDisplacedToolkitsRunLoopReturnsWhenASentCloseDestroysItsWindow() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinDisplacedToolkitNativeTest.class, "displacedLoopSent");
        System.out.println("displaced loop, sent close: " + run.values());
        assertDisplaced(run);
        assertNotEquals("0", run.value("close.returned"), "the WM_CLOSE sent to A's window was not handled within "
                + WAIT_MILLIS + " ms (GetLastError " + run.value("close.lastError") + "): " + run.describe());
        assertDisplacedLoopReturned(run, "a sent WM_CLOSE");
    }

    /** Runs in {@link WinGlassChild}. */
    static void displacedLoopSent(Map<String, String> out) {
        displacedLoop(out, true);
    }

    /**
     * Both toolkits pump. Once B is published this thread closes A's window with a {@code WM_CLOSE}, sent or posted,
     * and posts nothing else to A's thread: a sent one is handled inside A's {@code GetMessage}, which then goes on
     * waiting until the one-shot thread timer that A's window sets at its {@code WM_NCDESTROY} gives it a message.
     */
    private static void displacedLoop(Map<String, String> out, boolean sent) {
        ToolkitThread a = ToolkitThread.pumping("A");
        if (!recordStart(out, "a", a) || !recordLooping(out, "a", a)) {
            return;
        }
        ToolkitThread b = ToolkitThread.pumping("B");
        if (!recordStart(out, "b", b) || !recordLooping(out, "b", b)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        out.put("beforeClose.published", published());
        if (sent) {
            SentMessage close = WinGlassNativeShim.sendMessageTimeout(a.hwnd(), WinGlassNativeShim.WM_CLOSE,
                    WAIT_MILLIS);
            out.put("close.returned", Long.toString(close.returned()));
            out.put("close.lastError", Integer.toString(close.lastError()));
        } else {
            PostedMessage close = WinGlassNativeShim.postMessage(a.hwnd(), WinGlassNativeShim.WM_CLOSE);
            out.put("close.posted", Boolean.toString(close.posted()));
            out.put("close.lastError", Integer.toString(close.lastError()));
        }
        out.put("a.loopReturned", Boolean.toString(a.awaitLoopReturn(WAIT_MILLIS)));
        recordAfterClose(out, a, b);
    }

    /*
     * The displaced toolkit's nested event loop.
     */

    @Test
    @Timeout(120)
    public void theDisplacedToolkitsNestedLoopAndThenItsRunLoopReturnWhenAPostedCloseDestroysItsWindow() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinDisplacedToolkitNativeTest.class, "displacedNestedLoop");
        System.out.println("displaced nested loop: " + run.values());
        assertEquals("0", run.value("nested.post"), run.describe());
        if (!"true".equals(run.value("nested.entering"))) {
            fail("INVALID RUN, not a pass: the runnable posted to A before B existed, which enters the nested loop,"
                    + " did not start within " + WAIT_MILLIS + " ms: " + run.describe());
        }
        assertEquals("A", run.value("nested.thread"), run.describe());
        assertDisplaced(run);
        assertEquals("true", run.value("close.posted"), "the WM_CLOSE was not posted to A's window: "
                + run.describe());
        assertEquals("true", run.value("nested.returned"), "the nested event loop of the displaced toolkit A did not"
                + " return within " + WAIT_MILLIS + " ms of a posted WM_CLOSE destroying A's window: "
                + run.describe());
        assertDisplacedLoopReturned(run, "a posted WM_CLOSE handled in its nested loop");
        assertTrue(Long.parseLong(run.value("nested.returnSequence"))
                        < Long.parseLong(run.value("a.loopReturnSequence")),
                "A's gwin_run_loop returned before its nested loop: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The runnable that enters the nested loop is posted while A is still the
     * published toolkit, so A's pump dispatches it; the {@code WM_CLOSE} posted later can only be retrieved by that
     * nested loop, because the pump below it waits for the runnable to return.
     */
    static void displacedNestedLoop(Map<String, String> out) {
        ToolkitThread a = ToolkitThread.pumping("A");
        if (!recordStart(out, "a", a) || !recordLooping(out, "a", a)) {
            return;
        }
        CountDownLatch entering = new CountDownLatch(1);
        CountDownLatch nestedReturned = new CountDownLatch(1);
        out.put("nested.post", Integer.toString(a.invokeLater(() -> {
            out.put("nested.thread", Thread.currentThread().getName());
            entering.countDown();
            WinGlassNativeShim.toolkitEnterNestedEventLoop();
            out.put("nested.returnSequence", Long.toString(WinGlassNativeShim.nextSequence()));
            nestedReturned.countDown();
        })));
        out.put("nested.entering", Boolean.toString(WinNativeToolkit.await(entering, WAIT_MILLIS)));
        ToolkitThread b = ToolkitThread.pumping("B");
        if (!recordStart(out, "b", b) || !recordLooping(out, "b", b)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        out.put("beforeClose.published", published());
        PostedMessage close = WinGlassNativeShim.postMessage(a.hwnd(), WinGlassNativeShim.WM_CLOSE);
        out.put("close.posted", Boolean.toString(close.posted()));
        out.put("nested.returned", Boolean.toString(WinNativeToolkit.await(nestedReturned, WAIT_MILLIS)));
        out.put("a.loopReturned", Boolean.toString(a.awaitLoopReturn(WAIT_MILLIS)));
        out.put("a.loopReturnSequence", Long.toString(a.loopReturnSequence()));
        recordAfterClose(out, a, b);
    }

    /*
     * Helpers.
     */

    /**
     * After A's window was closed: A's window and the publication, a {@code gwin_invoke_later} that B must run, the
     * {@code DllMain} counter, then B's end and both threads' release.
     */
    private static void recordAfterClose(Map<String, String> out, ToolkitThread a, ToolkitThread b) {
        out.put("afterClose.aWindow", Boolean.toString(WinGlassNativeShim.isWindow(a.hwnd())));
        out.put("afterClose.published", published());
        CountDownLatch ran = new CountDownLatch(1);
        AtomicReference<String> ranOn = new AtomicReference<>("");
        out.put("b.invokeLater", Integer.toString(b.invokeLater(() -> {
            ranOn.set(Thread.currentThread().getName());
            ran.countDown();
        })));
        out.put("b.ran", Boolean.toString(WinNativeToolkit.await(ran, WAIT_MILLIS)));
        out.put("b.ranOn", ranOn.get());
        out.put("afterClose.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        out.put("b.terminate", Integer.toString(b.invokeLater(WinGlassNativeShim::toolkitTerminateLoop)));
        out.put("b.loopReturned", Boolean.toString(b.awaitLoopReturn(WAIT_MILLIS)));
        a.release();
        b.release();
    }

    /** Both toolkits pump, and B, not A, was the published toolkit when A's window was closed. */
    private static void assertDisplaced(WinGlassChildJvm.Run run) {
        assertStarted(run, "a");
        assertEquals("true", run.value("a.looping"), "A's gwin_run_loop did not start: " + run.describe());
        assertStarted(run, "b");
        assertEquals("true", run.value("b.looping"), "B's gwin_run_loop did not start: " + run.describe());
        if (!publicationOf(run, "b").equals(run.value("beforeClose.published"))) {
            fail("INVALID RUN, not a pass: B was not the published toolkit when A's window was closed, so A was not"
                    + " displaced: " + run.describe());
        }
    }

    /** What {@link #recordAfterClose} recorded, for a test whose A's {@code gwin_run_loop} must have returned. */
    private static void assertDisplacedLoopReturned(WinGlassChildJvm.Run run, String close) {
        assertEquals("true", run.value("a.loopReturned"), "the gwin_run_loop of the displaced toolkit A did not"
                + " return within " + WAIT_MILLIS + " ms of " + close + " destroying A's window, with no WM_QUIT and"
                + " nothing else posted to A's thread by the test: " + run.describe());
        assertEquals("false", run.value("afterClose.aWindow"), "A's window still exists: " + run.describe());
        assertEquals(publicationOf(run, "b"), run.value("afterClose.published"),
                "closing the displaced toolkit A's window changed B's publication: " + run.describe());
        assertEquals("0", run.value("b.invokeLater"),
                "gwin_invoke_later was refused after A's window closed, although B is published: " + run.describe());
        assertEquals("true", run.value("b.ran"), "the runnable posted after A's window closed did not run within "
                + WAIT_MILLIS + " ms: " + run.describe());
        assertEquals("B", run.value("b.ranOn"), "the runnable posted after A's window closed did not run on B's"
                + " thread: " + run.describe());
        assertEquals("0", run.value("afterClose.dllMainRetire"), run.describe());
        assertEquals("0", run.value("b.terminate"), run.describe());
        assertEquals("true", run.value("b.loopReturned"), run.describe());
    }

    /**
     * Waits for the counter of queued cross-thread calls to reach {@code expected} and records it as
     * {@code <prefix>.queued}; whether it is exactly {@code expected}.
     */
    private static boolean awaitQueued(Map<String, String> out, String prefix, long expected) {
        WinGlassChild.waitFor(WAIT_MILLIS,
                () -> WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_QUEUED) >= expected);
        long queued = WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_QUEUED);
        out.put(prefix + ".queued", Long.toString(queued));
        return queued == expected;
    }

    /**
     * Waits for {@code toolkit} to have created its toolkit window and records {@code <prefix>.created},
     * {@code .hwnd} and {@code .tid}; whether it has, with a window.
     */
    private static boolean recordStart(Map<String, String> out, String prefix, ToolkitThread toolkit) {
        boolean created = toolkit.awaitCreated(WAIT_MILLIS);
        out.put(prefix + ".created", Boolean.toString(created));
        if (!created) {
            return false;
        }
        out.put(prefix + ".hwnd", hex(toolkit.hwnd()));
        out.put(prefix + ".tid", Long.toString(toolkit.threadId()));
        return toolkit.hwnd() != 0;
    }

    /** Waits for {@code toolkit}'s {@code gwin_run_loop} to have run its launchable; records and answers whether. */
    private static boolean recordLooping(Map<String, String> out, String prefix, ToolkitThread toolkit) {
        boolean looping = toolkit.awaitLooping(WAIT_MILLIS);
        out.put(prefix + ".looping", Boolean.toString(looping));
        return looping;
    }

    private static void assertStarted(WinGlassChildJvm.Run run, String prefix) {
        assertEquals("true", run.value(prefix + ".created"),
                prefix + " made no toolkit window within " + WAIT_MILLIS + " ms: " + run.describe());
        assertNotEquals("0x0", run.value(prefix + ".hwnd"), run.describe());
    }

    /** {@code "<hwnd>,<thread id>"} as {@link #published()} writes it, for the toolkit thread {@code prefix}. */
    private static String publicationOf(WinGlassChildJvm.Run run, String prefix) {
        return run.value(prefix + ".hwnd") + "," + run.value(prefix + ".tid");
    }

    /** The published toolkit HWND and thread id as {@code "<hwnd>,<thread id>"}: {@code "0x0,0"} for none. */
    private static String published() {
        long[] publication = WinGlassNativeShim.publication();
        return hex(publication[0]) + "," + publication[1];
    }

    private static String counter(int which) {
        return Long.toString(WinGlassNativeShim.counter(which));
    }

    /**
     * A toolkit on a daemon thread of its own, named as the scenario names it. A pumping one runs
     * {@code gwin_run_loop} after {@code gwin_app_create}; an embedded one does not, and runs on its thread the steps
     * {@link #runStep} hands it, retrieving no message. Either stays alive until {@link #release()}, or for
     * {@link WinNativeToolkit#KEEP_ALIVE_MILLIS} at most.
     */
    private static final class ToolkitThread {

        private static final Runnable END = () -> {
        };

        private final Thread thread;
        private final boolean pump;
        private final CountDownLatch created = new CountDownLatch(1);
        private final CountDownLatch looping = new CountDownLatch(1);
        private final CountDownLatch loopReturned = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);
        private final BlockingQueue<Runnable> steps = new LinkedBlockingQueue<>();
        private volatile long hwnd;
        private volatile long threadId;
        private volatile long loopReturnSequence;

        private ToolkitThread(String name, boolean pump) {
            this.pump = pump;
            this.thread = new Thread(this::body, name);
            this.thread.setDaemon(true);
        }

        static ToolkitThread pumping(String name) {
            return start(new ToolkitThread(name, true));
        }

        static ToolkitThread embedded(String name) {
            return start(new ToolkitThread(name, false));
        }

        private static ToolkitThread start(ToolkitThread toolkit) {
            toolkit.thread.start();
            return toolkit;
        }

        private void body() {
            threadId = Integer.toUnsignedLong(WinGlassNativeShim.nativeThreadId());
            hwnd = WinGlassNativeShim.toolkitCreate();
            created.countDown();
            if (hwnd == 0) {
                return;
            }
            if (pump) {
                try {
                    WinGlassNativeShim.toolkitRunLoop(looping::countDown);
                } finally {
                    loopReturnSequence = WinGlassNativeShim.nextSequence();
                    loopReturned.countDown();
                }
                WinNativeToolkit.await(released, WinNativeToolkit.KEEP_ALIVE_MILLIS);
            } else {
                runSteps();
            }
        }

        private void runSteps() {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WinNativeToolkit.KEEP_ALIVE_MILLIS);
            while (true) {
                Runnable step;
                try {
                    step = steps.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (step == null || step == END) {
                    return;
                }
                step.run();
            }
        }

        /** Runs {@code step} on the toolkit thread of an embedded toolkit; whether it ran within {@code millis}. */
        boolean runStep(Runnable step, long millis) {
            CountDownLatch done = new CountDownLatch(1);
            steps.add(() -> {
                try {
                    step.run();
                } finally {
                    done.countDown();
                }
            });
            return WinNativeToolkit.await(done, millis);
        }

        boolean awaitCreated(long millis) {
            return WinNativeToolkit.await(created, millis);
        }

        /** Whether a pumping toolkit's {@code gwin_run_loop} ran its launchable within {@code millis}. */
        boolean awaitLooping(long millis) {
            return WinNativeToolkit.await(looping, millis);
        }

        boolean awaitLoopReturn(long millis) {
            return WinNativeToolkit.await(loopReturned, millis);
        }

        /** The {@link WinGlassNativeShim#nextSequence()} number drawn when {@code gwin_run_loop} returned, 0 before. */
        long loopReturnSequence() {
            return loopReturnSequence;
        }

        /** {@code gwin_invoke_later(runnable)} from the calling thread: its status. */
        int invokeLater(Runnable runnable) {
            return WinGlassNativeShim.toolkitInvokeLater(runnable);
        }

        long hwnd() {
            return hwnd;
        }

        /** The toolkit thread's {@code GetCurrentThreadId}, zero-extended as the publication reports it. */
        long threadId() {
            return threadId;
        }

        /** Lets the toolkit thread end. */
        void release() {
            released.countDown();
            steps.add(END);
        }
    }

    /**
     * A {@code gwin_invoke_and_wait} from a daemon thread of its own, made at once, whose runnable records that it
     * ran.
     */
    private static final class QueuedCall {

        private final CountDownLatch returned = new CountDownLatch(1);
        private final AtomicBoolean ran = new AtomicBoolean();
        private final AtomicLong status = new AtomicLong(Long.MIN_VALUE);

        private QueuedCall() {
        }

        static QueuedCall start(String name) {
            QueuedCall call = new QueuedCall();
            WinNativeToolkit.startThread(name, () -> {
                call.status.set(WinGlassNativeShim.toolkitInvokeAndWait(() -> call.ran.set(true)));
                call.returned.countDown();
            });
            return call;
        }

        boolean await(long millis) {
            return WinNativeToolkit.await(returned, millis);
        }

        boolean hasReturned() {
            return returned.getCount() == 0;
        }

        /** Records {@code <prefix>.status}, once the call has returned, and {@code <prefix>.ran}. */
        void record(Map<String, String> out, String prefix) {
            if (hasReturned()) {
                out.put(prefix + ".status", Long.toString(status.get()));
            }
            out.put(prefix + ".ran", Boolean.toString(ran.get()));
        }
    }
}
