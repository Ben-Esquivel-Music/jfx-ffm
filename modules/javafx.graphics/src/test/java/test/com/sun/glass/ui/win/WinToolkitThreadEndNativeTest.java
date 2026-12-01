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
import com.sun.glass.ui.win.WinGlassNativeShim.CapturedThread;
import com.sun.glass.ui.win.WinGlassNativeShim.FiberStep;
import com.sun.glass.ui.win.WinGlassNativeShim.GoAndRelease;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static test.com.sun.glass.ui.win.WinNativeToolkit.counters;
import static test.com.sun.glass.ui.win.WinNativeToolkit.hex;

/**
 * The end of the toolkit thread without {@code gwin_terminate_loop}: the embedded mode's thread, which created the
 * toolkit window and never runs {@code gwin_run_loop}, and a thread whose {@code gwin_run_loop} a {@code WM_QUIT}
 * ended. Each test runs in a {@link WinGlassChild} JVM; its toolkit threads are threads of their own
 * ({@link ToolkitThread}), and every check that follows a thread's end first waits on that thread's handle
 * ({@code gwin_test_thread_capture}, {@code gwin_test_thread_wait}), because a Java {@code join} can return before
 * the native thread has ended.
 * <ul>
 * <li>Once the toolkit thread has ended, from another thread {@code gwin_invoke_later} and
 * {@code gwin_invoke_and_wait} answer {@code GWIN_ERR_NO_TOOLKIT}, no post, notify or send is counted, and the
 * published HWND and thread id read 0 - for the embedded thread and for the thread whose loop {@code WM_QUIT}
 * ended.</li>
 * <li>A {@code gwin_invoke_and_wait} queued before the toolkit thread ends returns {@code GWIN_ERR_NO_TOOLKIT},
 * its runnable not run.</li>
 * <li>The end of a thread whose toolkit was terminated leaves the toolkit of another thread published.</li>
 * <li>A publication parked between its HWND store and its thread-id store holds the end of the thread named by the
 * earlier publication, and is the one published afterwards.</li>
 * <li>Neither {@code DeleteFiber} of a sibling fiber nor {@code ConvertFiberToThread} retires the publication; the
 * thread's end does.</li>
 * <li>The end of the toolkit thread waits for a poster parked in the shared side of the publication lock, and no
 * post goes to a window that is no longer published.</li>
 * <li>{@code System.exit} on the toolkit thread with a poster parked ends the process in time with its status.</li>
 * </ul>
 */
@EnabledOnOs(OS.WINDOWS)
public class WinToolkitThreadEndNativeTest {

    /** How long a scenario waits for any one step that should happen. */
    private static final int WAIT_MILLIS = 8_000;

    /** How long a scenario waits for a step that should not happen while a gate holds a thread. */
    private static final int HOLD_MILLIS = 2_000;

    /** How long {@code gwin_test_go_and_release} waits for the ending thread to reach {@code DllMain}. */
    private static final int ENTER_MILLIS = 5_000;

    /** How long a thread blocked in {@code gwin_test_go_wait} waits for go: the hook's maximum. */
    private static final int GO_WAIT_MILLIS = 30_000;

    /** How long a toolkit thread waits to be released, at most; it is a daemon and never holds the child up. */
    private static final long KEEP_ALIVE_MILLIS = 60_000;

    /** The status the exit scenario asks {@code System.exit} for: neither 0 nor the harness's failure status 2. */
    private static final int EXIT_STATUS = 23;

    /** The system property that names the values file of the exit scenario, which writes it itself. */
    private static final String EXIT_VALUES_PROPERTY = "win.glass.exitValues";

    /** How long the parent waits for the exit scenario's child: half the park gate's 120 s cap. */
    private static final long EXIT_CHILD_SECONDS = 60;

    /** How long the exit may take, from the {@code System.exit} call until the parent saw the process end. */
    private static final long EXIT_BOUND_MILLIS = 20_000;

    private static final Runnable NOTHING = () -> {
    };

    private static String noToolkit;
    private static String invalidArg;

    @BeforeAll
    static void requireNatives() {
        WinGlassNatives.require();
        noToolkit = Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_NO_TOOLKIT"));
        invalidArg = Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_INVALID_ARG"));
    }

    /*
     * The embedded mode's thread ends.
     */

    @Test
    @Timeout(120)
    public void anEmbeddedToolkitThreadThatEndsUndestroyedRetiresItsPublication() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class, "embeddedThreadEnds");
        System.out.println("embedded thread ends: " + run.values());
        assertStarted(run, "embedder");
        assertEquals(publicationOf(run, "embedder"), run.value("beforeEnd.published"), run.describe());
        assertEquals("true", run.value("beforeEnd.window"), run.describe());
        assertEquals("1", run.value("embedder.ended"),
                "the embedded toolkit thread did not end within " + WAIT_MILLIS + " ms: " + run.describe());
        assertEquals("1", run.value("afterEnd.dllMainRetire"),
                "DllMain did not find the ending thread published at its DLL_THREAD_DETACH: " + run.describe());
        assertEquals("false", run.value("afterEnd.window"), run.describe());
        assertPostEnd(run, "afterEnd");
    }

    /** Runs in {@link WinGlassChild}. */
    static void embeddedThreadEnds(Map<String, String> out) {
        CountDownLatch release = new CountDownLatch(1);
        ToolkitThread embedder = ToolkitThread.start("embedder", NOTHING,
                () -> WinNativeToolkit.await(release, KEEP_ALIVE_MILLIS));
        if (!recordStart(out, "embedder", embedder)) {
            return;
        }
        out.put("beforeEnd.published", published());
        out.put("beforeEnd.window", Boolean.toString(WinGlassNativeShim.isWindow(embedder.hwnd())));
        WinGlassNativeShim.observe(true);
        release.countDown();
        out.put("embedder.ended", Integer.toString(WinGlassNativeShim.threadWait(embedder.handle(), WAIT_MILLIS)));
        out.put("afterEnd.window", Boolean.toString(WinGlassNativeShim.isWindow(embedder.hwnd())));
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        recordPostEnd(out, "afterEnd");
    }

    @Test
    @Timeout(120)
    public void anInvokeAndWaitQueuedBeforeTheToolkitThreadEndsReturnsNoToolkitWithItsRunnableNotRun() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class, "queuedInvokeAndWait");
        System.out.println("queued invokeAndWait: " + run.values());
        assertStarted(run, "embedder");
        assertEquals("0", run.value("sink.status"),
                "no AutoHideScrollBarsChanged delegate was kept, or it failed: " + run.describe());
        if (!"true".equals(run.value("gate.ok"))) {
            fail("INVALID RUN, not a pass: the toolkit thread was to be released only once B's call was queued (the"
                    + " counter of queued cross-thread calls at exactly 1), which never held within " + WAIT_MILLIS
                    + " ms: " + run.describe());
        }
        assertTrue(Long.parseLong(run.value("gate.prefsPost")) >= 1, "the sink invoked inside the measured interval"
                + " posted nothing, so the gate was not shown to ignore preference activity: " + run.describe());
        if (!"true".equals(run.value("b.blockedAtRelease"))) {
            fail("INVALID RUN, not a pass: B's gwin_invoke_and_wait had already returned when the toolkit thread was"
                    + " released to end, so the run tested nothing: " + run.describe());
        }
        assertEquals("1", run.value("embedder.ended"), run.describe());
        assertEquals("true", run.value("b.returned"), "a gwin_invoke_and_wait queued before the toolkit thread ended"
                + " did not return within " + WAIT_MILLIS + " ms of its end: " + run.describe());
        assertEquals("false", run.value("runnable.ran"),
                "the queued runnable ran although its toolkit thread ended: " + run.describe());
        assertEquals(noToolkit, run.value("b.status"), run.describe());
        assertEquals("0x0,0", run.value("afterEnd.published"), run.describe());
        assertEquals("1", run.value("afterEnd.dllMainRetire"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The toolkit thread never retrieves a message, so B's call stays queued; the
     * thread is released to end only once the counter of queued cross-thread calls shows that call linked and its
     * message sent. Before B calls, this thread invokes the {@code AutoHideScrollBarsChanged} sink, so that the
     * measured interval holds a preference post, as a WinRT event can add one at any time; the gate must not count
     * it.
     */
    static void queuedInvokeAndWait(Map<String, String> out) {
        WinGlassNativeShim.prefsCapture(true);
        CountDownLatch release = new CountDownLatch(1);
        ToolkitThread embedder = ToolkitThread.start("embedder", NOTHING,
                () -> WinNativeToolkit.await(release, KEEP_ALIVE_MILLIS));
        if (!recordStart(out, "embedder", embedder)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        out.put("sink.status",
                Integer.toString(WinGlassNativeShim.prefsInvoke(WinGlassNativeShim.DELEGATE_AUTO_HIDE)));
        AtomicBoolean ran = new AtomicBoolean();
        AtomicBoolean bReturned = new AtomicBoolean();
        CountDownLatch bDone = new CountDownLatch(1);
        WinNativeToolkit.startThread("B", () -> {
            int status = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                System.err.println("the queued gwin_invoke_and_wait runnable runs on " + Thread.currentThread());
                ran.set(true);
            });
            out.put("b.status", Integer.toString(status));
            bReturned.set(true);
            bDone.countDown();
        });
        WinGlassChild.waitFor(WAIT_MILLIS,
                () -> WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_QUEUED) >= 1);
        long queued = WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_QUEUED);
        out.put("gate.queued", Long.toString(queued));
        out.put("gate.notify", counter(WinGlassNativeShim.COUNTER_NOTIFY));
        out.put("gate.prefsPost", counter(WinGlassNativeShim.COUNTER_PREFS_POST));
        out.put("gate.prefsRefused", counter(WinGlassNativeShim.COUNTER_PREFS_REFUSED));
        out.put("gate.ok", Boolean.toString(queued == 1));
        out.put("b.blockedAtRelease", Boolean.toString(!bReturned.get()));
        release.countDown();
        out.put("embedder.ended", Integer.toString(WinGlassNativeShim.threadWait(embedder.handle(), WAIT_MILLIS)));
        out.put("b.returned", Boolean.toString(WinNativeToolkit.await(bDone, WAIT_MILLIS)));
        out.put("runnable.ran", Boolean.toString(ran.get()));
        out.put("afterEnd.published", published());
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
    }

    /*
     * A WM_QUIT ends the run loop, then the thread.
     */

    @Test
    @Timeout(120)
    public void aQuitEndsTheRunLoopAndTheEndOfItsThreadRetiresThePublication() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class, "quitEndsTheLoop");
        System.out.println("quit ends the loop: " + run.values());
        assertStarted(run, "toolkit");
        assertEquals("0", run.value("quit.status"), run.describe());
        assertEquals("true", run.value("loop.returned"),
                "gwin_run_loop did not return after the WM_QUIT: " + run.describe());
        assertEquals(publicationOf(run, "toolkit"), run.value("afterLoop.published"),
                "the toolkit is no longer published once gwin_run_loop returned, before its thread ended, so the"
                        + " thread's end proves nothing: " + run.describe());
        assertEquals("1", run.value("toolkit.ended"), run.describe());
        assertEquals("1", run.value("afterEnd.dllMainRetire"), run.describe());
        assertEquals("false", run.value("afterEnd.window"), run.describe());
        assertPostEnd(run, "afterEnd");
    }

    /** Runs in {@link WinGlassChild}. */
    static void quitEndsTheLoop(Map<String, String> out) {
        CountDownLatch loopReturned = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ToolkitThread toolkit = ToolkitThread.start("toolkit", NOTHING, () -> {
            WinGlassNativeShim.toolkitRunLoop(null);
            loopReturned.countDown();
            WinNativeToolkit.await(release, KEEP_ALIVE_MILLIS);
        });
        if (!recordStart(out, "toolkit", toolkit)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        out.put("quit.status", Integer.toString(WinGlassNativeShim.postQuit()));
        out.put("loop.returned", Boolean.toString(WinNativeToolkit.await(loopReturned, WAIT_MILLIS)));
        out.put("afterLoop.published", published());
        release.countDown();
        out.put("toolkit.ended", Integer.toString(WinGlassNativeShim.threadWait(toolkit.handle(), WAIT_MILLIS)));
        out.put("afterEnd.window", Boolean.toString(WinGlassNativeShim.isWindow(toolkit.hwnd())));
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        recordPostEnd(out, "afterEnd");
    }

    /*
     * The end of a thread that is no longer the published one.
     */

    @Test
    @Timeout(120)
    public void theEndOfAThreadWhoseToolkitWasTerminatedLeavesAnotherToolkitPublished() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class, "endAfterTerminate");
        System.out.println("end after terminate: " + run.values());
        assertStarted(run, "a");
        assertEquals("true", run.value("a.terminated"), run.describe());
        assertEquals("0x0,0", run.value("a.publishedAfterTerminate"), run.describe());
        assertStarted(run, "b");
        String b = publicationOf(run, "b");
        assertEquals(b, run.value("beforeRelease.published"),
                "B was not published when A was released to end: " + run.describe());
        assertEquals("1", run.value("a.ended"), run.describe());
        assertEquals(b, run.value("afterEnd.published"),
                "the end of A, whose toolkit was already terminated, changed B's publication: " + run.describe());
        assertEquals("0", run.value("afterEnd.invokeLater"), run.describe());
        assertEquals("0", run.value("afterEnd.dllMainRetire"), run.describe());
        assertEquals("1", run.value("b.ended"), run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void endAfterTerminate(Map<String, String> out) {
        CountDownLatch aTerminated = new CountDownLatch(1);
        CountDownLatch aRelease = new CountDownLatch(1);
        ToolkitThread a = ToolkitThread.start("A", NOTHING, () -> {
            WinGlassNativeShim.toolkitTerminateLoop();
            aTerminated.countDown();
            WinNativeToolkit.await(aRelease, KEEP_ALIVE_MILLIS);
        });
        if (!recordStart(out, "a", a)) {
            return;
        }
        out.put("a.terminated", Boolean.toString(WinNativeToolkit.await(aTerminated, WAIT_MILLIS)));
        out.put("a.publishedAfterTerminate", published());
        CountDownLatch bRelease = new CountDownLatch(1);
        ToolkitThread b = ToolkitThread.start("B", NOTHING, () -> {
            WinNativeToolkit.await(bRelease, KEEP_ALIVE_MILLIS);
            WinGlassNativeShim.toolkitTerminateLoop();
        });
        if (!recordStart(out, "b", b)) {
            aRelease.countDown();
            return;
        }
        WinGlassNativeShim.observe(true);
        out.put("beforeRelease.published", published());
        aRelease.countDown();
        out.put("a.ended", Integer.toString(WinGlassNativeShim.threadWait(a.handle(), WAIT_MILLIS)));
        out.put("afterEnd.published", published());
        out.put("afterEnd.invokeLater", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        bRelease.countDown();
        out.put("b.ended", Integer.toString(WinGlassNativeShim.threadWait(b.handle(), WAIT_MILLIS)));
    }

    /*
     * A publication against a thread end: B parked at the WM_CREATE gate, A ends.
     */

    @Test
    @Timeout(120)
    public void aPublicationParkedBetweenItsStoresHoldsTheEndOfTheEarlierToolkitThreadAndStays() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class,
                "publicationAgainstAThreadEnd");
        System.out.println("publication against a thread end: " + run.values());
        assertWarmedUp(run);
        assertStarted(run, "a");
        assertEquals("0", run.value("b.arm"), run.describe());
        assertEquals("true", run.value("b.parked"), "B never reached the WM_CREATE gate: " + run.describe());
        assertEquals("true", run.value("b.created"), run.describe());
        assertNotEquals("0x0", run.value("b.hwnd"), run.describe());
        assertEquals(run.value("b.hwnd") + "," + run.value("a.tid"), run.value("parked.published"),
                "B was not parked between its HWND store and its thread-id store: " + run.describe());
        assertGoAndRelease(run, "A");
        assertEquals("0", run.value("createGate.selfReleases"),
                "the WM_CREATE gate released itself at its cap: " + run.describe());
        assertEquals("1", run.value("a.go"), run.describe());
        assertEquals("1", run.value("a.ended"), run.describe());
        assertEquals(publicationOf(run, "b"), run.value("afterRelease.published"),
                "the end of A changed the publication B made while A was ending: " + run.describe());
        assertEquals("0", run.value("afterRelease.invokeLater"), run.describe());
        assertEquals("1", run.value("afterRelease.dllMainRetire"), run.describe());
        assertEquals("2", run.value("afterRelease.user32Resolved"),
                "gwin_app_create's delay-load resolve did not answer S_OK once per toolkit: " + run.describe());
        assertEquals("1", run.value("b.ended"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. From B's parking to its release this thread calls only lock-free hooks and the
     * one downcall that sets A going, proves A inside {@code DllMain}, holds and releases: B holds the publication
     * lock exclusively, and A the loader lock.
     */
    static void publicationAgainstAThreadEnd(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        warmUp(out);
        ToolkitThread a = ToolkitThread.start("A", NOTHING,
                () -> out.put("a.go", Integer.toString(WinGlassNativeShim.goWait(GO_WAIT_MILLIS))));
        if (!recordStart(out, "a", a)) {
            return;
        }
        CountDownLatch bRelease = new CountDownLatch(1);
        ToolkitThread b = ToolkitThread.start("B",
                () -> out.put("b.arm", Integer.toString(WinGlassNativeShim.createGateArm(true))),
                () -> {
                    WinNativeToolkit.await(bRelease, KEEP_ALIVE_MILLIS);
                    WinGlassNativeShim.toolkitTerminateLoop();
                });
        try {
            out.put("b.captured", Boolean.toString(b.awaitCaptured(WAIT_MILLIS)));
            boolean parked = WinGlassNativeShim.createGateWait(WAIT_MILLIS);
            out.put("b.parked", Boolean.toString(parked));
            if (parked) {
                out.put("parked.published", published());
                recordGoAndRelease(out, WinGlassNativeShim.goAndRelease(a.handle(), WinGlassNativeShim.GATE_CREATE,
                        ENTER_MILLIS, HOLD_MILLIS, WAIT_MILLIS));
            }
        } finally {
            out.put("createGate.selfReleases", Integer.toString(WinGlassNativeShim.createGateArm(false)));
        }
        recordStart(out, "b", b);
        out.put("a.ended", Integer.toString(WinGlassNativeShim.threadWait(a.handle(), WAIT_MILLIS)));
        out.put("afterRelease.published", published());
        out.put("afterRelease.invokeLater", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
        out.put("afterRelease.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        out.put("afterRelease.user32Resolved", counter(WinGlassNativeShim.COUNTER_USER32_RESOLVED));
        bRelease.countDown();
        out.put("b.ended", Integer.toString(WinGlassNativeShim.threadWait(b.handle(), WAIT_MILLIS)));
    }

    /*
     * The fiber sequence.
     */

    @Test
    @Timeout(120)
    public void neitherFiberDeletionNorConversionRetiresThePublicationAndTheThreadEndDoes() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class, "fiberSequence");
        System.out.println("fiber sequence: " + run.values());
        assertEquals("0", run.value("clear.application"), run.describe());
        assertEquals("0", run.value("clear.preferences"), run.describe());
        assertEquals("1", run.value("deleted.result"), "the fiber thread never paused after DeleteFiber: "
                + run.describe());
        assertEquals("1", run.value("deleted.1"), "ConvertThreadToFiber failed: " + run.describe());
        assertEquals("1", run.value("deleted.3"), "CreateFiber failed: " + run.describe());
        String hwnd = hex(Long.parseLong(run.value("deleted.5")));
        assertNotEquals("0x0", hwnd, "gwin_app_create on the second fiber made no toolkit window: " + run.describe());
        String fiberPublication = hwnd + "," + run.value("fiber.tid");
        assertEquals(fiberPublication, run.value("deleted.published"),
                "DeleteFiber of the fiber that created the toolkit changed the publication: " + run.describe());
        assertEquals("0", run.value("deleted.invokeLater"), run.describe());
        assertEquals("0", run.value("deleted.dllMainRetire"), run.describe());
        assertEquals("1", run.value("converted.result"), run.describe());
        assertEquals("1", run.value("converted.6"), "ConvertFiberToThread failed: " + run.describe());
        assertEquals(fiberPublication, run.value("converted.published"),
                "ConvertFiberToThread changed the publication: " + run.describe());
        assertEquals("0", run.value("converted.invokeLater"), run.describe());
        assertEquals("0", run.value("converted.dllMainRetire"), run.describe());
        assertEquals("1", run.value("returning.result"), run.describe());
        assertEquals("0", run.value("returning.8"), "a pause of the fiber thread ended by itself: " + run.describe());
        assertEquals("1", run.value("fiber.ended"), run.describe());
        assertEquals("0x0,0", run.value("afterEnd.published"),
                "the end of the fiber thread did not retire its publication: " + run.describe());
        assertEquals(noToolkit, run.value("afterEnd.invokeLater"), run.describe());
        assertEquals("1", run.value("afterEnd.dllMainRetire"), run.describe());
        assertEquals("1", run.value("afterEnd.user32Resolved"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}, with the application and preferences callback tables cleared from the start:
     * the hook's thread is unknown to the JVM, and a DLL detach routine that pumped at its exit would run an upcall
     * there.
     */
    static void fiberSequence(Map<String, String> out) {
        out.put("clear.application", Integer.toString(WinGlassNativeShim.clearApplicationTable()));
        out.put("clear.preferences", Integer.toString(WinGlassNativeShim.clearPreferencesTable()));
        WinGlassNativeShim.observe(true);
        CapturedThread fiber = WinGlassNativeShim.fiberStart();
        out.put("fiber.tid", Long.toString(fiber.threadId()));
        recordFiberStep(out, "deleted", WinGlassNativeShim.fiberStep(1, WAIT_MILLIS));
        recordFiberPause(out, "deleted");
        recordFiberStep(out, "converted", WinGlassNativeShim.fiberStep(2, WAIT_MILLIS));
        recordFiberPause(out, "converted");
        recordFiberStep(out, "returning", WinGlassNativeShim.fiberStep(3, WAIT_MILLIS));
        out.put("fiber.ended", Integer.toString(WinGlassNativeShim.threadWait(fiber.handle(), WAIT_MILLIS)));
        out.put("afterEnd.published", published());
        out.put("afterEnd.invokeLater", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        out.put("afterEnd.user32Resolved", counter(WinGlassNativeShim.COUNTER_USER32_RESOLVED));
    }

    private static void recordFiberStep(Map<String, String> out, String prefix, FiberStep step) {
        out.put(prefix + ".result", Integer.toString(step.result()));
        for (int i = 0; i < step.answers().size(); i++) {
            out.put(prefix + "." + i, Long.toString(step.answers().get(i)));
        }
    }

    /** At a pause: the publication, a {@code gwin_invoke_later} from this Java thread, and the DllMain counter. */
    private static void recordFiberPause(Map<String, String> out, String prefix) {
        out.put(prefix + ".published", published());
        out.put(prefix + ".invokeLater", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
        out.put(prefix + ".dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
    }

    /*
     * A thread end under contention: a poster parked in the shared section.
     */

    @Test
    @Timeout(120)
    public void theToolkitThreadEndWaitsForAParkedPosterAndNoPostReachesAWindowNoLongerPublished() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitThreadEndNativeTest.class,
                "threadEndUnderContention");
        System.out.println("thread end under contention: " + run.values());
        assertWarmedUp(run);
        assertStarted(run, "toolkit");
        assertEquals("0", run.value("poster.arm"), run.describe());
        assertEquals("true", run.value("poster.parked"), "the poster never reached the gate: " + run.describe());
        assertEquals(publicationOf(run, "toolkit"), run.value("parked.published"), run.describe());
        assertGoAndRelease(run, "the toolkit thread");
        assertEquals("1", run.value("toolkit.go"), run.describe());
        assertEquals("true", run.value("poster.returned"), run.describe());
        String status = run.value("poster.status");
        assertTrue(status.equals("0") || status.equals(noToolkit),
                "the parked post neither went to the toolkit window nor was refused: " + run.describe());
        assertEquals("1", run.value("afterEnd.nonPreferencePost"), "the parked poster did not reach its PostMessage"
                + " (posts apart from the preference sinks'), so the stale count proves nothing: " + run.describe());
        assertEquals("0", run.value("afterEnd.stale"),
                "a post went to a window that was no longer the published toolkit window: " + run.describe());
        assertEquals("1", run.value("toolkit.ended"), run.describe());
        assertEquals("0x0,0", run.value("afterEnd.published"), run.describe());
        assertEquals("1", run.value("afterEnd.dllMainRetire"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. From the poster's parking to its release this thread calls only lock-free hooks
     * and the one downcall that sets the toolkit thread going, proves it inside {@code DllMain}, holds and releases.
     */
    static void threadEndUnderContention(Map<String, String> out) {
        warmUp(out);
        ToolkitThread toolkit = ToolkitThread.start("toolkit", NOTHING,
                () -> out.put("toolkit.go", Integer.toString(WinGlassNativeShim.goWait(GO_WAIT_MILLIS))));
        if (!recordStart(out, "toolkit", toolkit)) {
            return;
        }
        WinGlassNativeShim.observe(true);
        CountDownLatch posterDone = new CountDownLatch(1);
        WinNativeToolkit.startThread("poster", () -> {
            out.put("poster.arm", Integer.toString(WinGlassNativeShim.parkArm(true)));
            out.put("poster.status", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
            posterDone.countDown();
        });
        try {
            boolean parked = WinGlassNativeShim.parkWait(WAIT_MILLIS);
            out.put("poster.parked", Boolean.toString(parked));
            if (parked) {
                out.put("parked.published", published());
                recordGoAndRelease(out, WinGlassNativeShim.goAndRelease(toolkit.handle(), WinGlassNativeShim.GATE_PARK,
                        ENTER_MILLIS, HOLD_MILLIS, WAIT_MILLIS));
            }
        } finally {
            out.put("parkGate.disarmStatus", Integer.toString(WinGlassNativeShim.parkArm(false)));
        }
        out.put("poster.returned", Boolean.toString(WinNativeToolkit.await(posterDone, WAIT_MILLIS)));
        out.put("toolkit.ended", Integer.toString(WinGlassNativeShim.threadWait(toolkit.handle(), WAIT_MILLIS)));
        out.put("afterEnd.post", counter(WinGlassNativeShim.COUNTER_POST));
        out.put("afterEnd.preferencePost", counter(WinGlassNativeShim.COUNTER_PREFS_POST));
        out.put("afterEnd.nonPreferencePost", counter(WinGlassNativeShim.COUNTER_NON_PREFS_POST));
        out.put("afterEnd.stale", counter(WinGlassNativeShim.COUNTER_STALE));
        out.put("afterEnd.published", published());
        out.put("afterEnd.dllMainRetire", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
    }

    /*
     * Process exit: a smoke check, which no mutant proves.
     */

    @Test
    @Timeout(120)
    public void systemExitOnTheToolkitThreadWithAPosterParkedEndsTheProcessInTimeWithItsStatus() {
        String label = "exitOnToolkitThread";
        Path values = Path.of("target", "win-glass-child",
                WinToolkitThreadEndNativeTest.class.getSimpleName() + "." + label, "values.txt").toAbsolutePath();
        WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinToolkitThreadEndNativeTest.class, label, label,
                List.of("-D" + EXIT_VALUES_PROPERTY + "=" + values), EXIT_CHILD_SECONDS);
        long ended = System.currentTimeMillis();
        System.out.println("exit on the toolkit thread: " + run.describe());
        assertEquals(List.of(), run.errorFiles(), "the child left a fatal error log: " + run.describe());
        assertEquals(EXIT_STATUS, run.exitCode(),
                "the child did not exit with the status System.exit asked for: " + run.describe());
        assertStarted(run, "toolkit");
        assertEquals("0", run.value("poster.arm"), run.describe());
        assertEquals("true", run.value("poster.parked"),
                "the poster never reached the gate, so the exit was not made with a poster parked: " + run.describe());
        long exitMillis = ended - Long.parseLong(run.value("exit.calledAtMillis"));
        System.out.println("exit on the toolkit thread: the process ended " + exitMillis + " ms after System.exit");
        assertTrue(exitMillis < EXIT_BOUND_MILLIS, "the process ended " + exitMillis + " ms after System.exit, not"
                + " within " + EXIT_BOUND_MILLIS + " ms: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The toolkit thread writes the values file itself, then calls
     * {@code System.exit}: {@code WinGlassChild.main} writes it only when the scenario returns, which a working exit
     * prevents.
     */
    static void exitOnToolkitThread(Map<String, String> out) {
        Path values = Path.of(System.getProperty(EXIT_VALUES_PROPERTY));
        CountDownLatch exit = new CountDownLatch(1);
        ToolkitThread toolkit = ToolkitThread.start("toolkit", NOTHING, () -> {
            if (WinNativeToolkit.await(exit, KEEP_ALIVE_MILLIS)) {
                out.put("exit.calledAtMillis", Long.toString(System.currentTimeMillis()));
                try {
                    WinGlassChild.writeFinal(values, out);
                } catch (IOException e) {
                    e.printStackTrace();
                }
                System.exit(EXIT_STATUS);
            }
        });
        if (!recordStart(out, "toolkit", toolkit)) {
            return;
        }
        WinNativeToolkit.startThread("poster", () -> {
            out.put("poster.arm", Integer.toString(WinGlassNativeShim.parkArm(true)));
            out.put("poster.status", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(NOTHING)));
        });
        try {
            boolean parked = WinGlassNativeShim.parkWait(WAIT_MILLIS);
            out.put("poster.parked", Boolean.toString(parked));
            exit.countDown();
            // The exit ends this JVM while this thread waits; a scenario that returns ends it with status 0 instead.
            out.put("exit.toolkitThreadEnded",
                    Boolean.toString(WinNativeToolkit.join(toolkit.thread(), EXIT_BOUND_MILLIS)));
        } finally {
            out.put("parkGate.disarmStatus", Integer.toString(WinGlassNativeShim.parkArm(false)));
        }
    }

    /*
     * Helpers.
     */

    /**
     * A toolkit thread of its own, not a {@link WinNativeToolkit}: it captures its handle, runs
     * {@code beforeCreate}, creates the toolkit with {@code gwin_app_create} as the embedded mode does - no
     * {@code gwin_run_loop} unless {@code body} runs it - and then runs {@code body}, after which it returns and so
     * ends, with no {@code gwin_terminate_loop} unless {@code body} calls it.
     */
    private static final class ToolkitThread {

        private final Thread thread;
        private final CountDownLatch captured = new CountDownLatch(1);
        private final CountDownLatch created = new CountDownLatch(1);
        private volatile CapturedThread self;
        private volatile long hwnd;

        private ToolkitThread(String name, Runnable beforeCreate, Runnable body) {
            thread = new Thread(() -> {
                self = WinGlassNativeShim.threadCapture();
                captured.countDown();
                beforeCreate.run();
                hwnd = WinGlassNativeShim.toolkitCreate();
                created.countDown();
                body.run();
            }, name);
            thread.setDaemon(true);
        }

        static ToolkitThread start(String name, Runnable beforeCreate, Runnable body) {
            ToolkitThread toolkit = new ToolkitThread(name, beforeCreate, body);
            toolkit.thread.start();
            return toolkit;
        }

        boolean awaitCaptured(long millis) {
            return WinNativeToolkit.await(captured, millis);
        }

        boolean awaitCreated(long millis) {
            return WinNativeToolkit.await(created, millis);
        }

        Thread thread() {
            return thread;
        }

        long handle() {
            return self.handle();
        }

        long threadId() {
            return self.threadId();
        }

        long hwnd() {
            return hwnd;
        }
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

    /**
     * Invokes once every downcall the releasing thread makes between a gate parking and its release - the lock-free
     * reads, and {@code gwin_test_go_and_release} with a handle it refuses - and creates the events of both gates:
     * a handle that was bound but never invoked may still link on its first call.
     */
    private static void warmUp(Map<String, String> out) {
        out.put("warmUp.published", published());
        out.put("warmUp.counter", counter(WinGlassNativeShim.COUNTER_DLLMAIN_RETIRE));
        out.put("warmUp.threadWait", Integer.toString(WinGlassNativeShim.threadWait(0L, 0)));
        out.put("warmUp.parkWait", Boolean.toString(WinGlassNativeShim.parkWait(0)));
        out.put("warmUp.createGateWait", Boolean.toString(WinGlassNativeShim.createGateWait(0)));
        out.put("warmUp.goAndRelease", Integer.toString(
                WinGlassNativeShim.goAndRelease(0L, WinGlassNativeShim.GATE_PARK, 0, 0, 0).status()));
    }

    private static void recordGoAndRelease(Map<String, String> out, GoAndRelease result) {
        out.put("go.status", Integer.toString(result.status()));
        for (int i = 0; i < result.answers().size(); i++) {
            out.put("go." + i, Long.toString(result.answers().get(i)));
        }
    }

    /**
     * The post-end checks, from the calling thread: {@code gwin_invoke_later} and {@code gwin_invoke_and_wait}, the
     * post, notify and send counters around them, and the publication.
     */
    private static void recordPostEnd(Map<String, String> out, String prefix) {
        AtomicBoolean ran = new AtomicBoolean();
        long[] before = counters();
        out.put(prefix + ".invokeLater", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> ran.set(true))));
        out.put(prefix + ".invokeAndWait",
                Integer.toString(WinGlassNativeShim.toolkitInvokeAndWait(() -> ran.set(true))));
        long[] after = counters();
        out.put(prefix + ".postDelta", delta(before, after, WinGlassNativeShim.COUNTER_POST));
        out.put(prefix + ".notifyDelta", delta(before, after, WinGlassNativeShim.COUNTER_NOTIFY));
        out.put(prefix + ".sendDelta", delta(before, after, WinGlassNativeShim.COUNTER_SEND));
        out.put(prefix + ".published", published());
        out.put(prefix + ".ran", Boolean.toString(ran.get()));
    }

    private static void assertPostEnd(WinGlassChildJvm.Run run, String prefix) {
        assertEquals(noToolkit, run.value(prefix + ".invokeLater"),
                "gwin_invoke_later after the toolkit thread ended: " + run.describe());
        assertEquals(noToolkit, run.value(prefix + ".invokeAndWait"),
                "gwin_invoke_and_wait after the toolkit thread ended: " + run.describe());
        assertEquals("0", run.value(prefix + ".postDelta"),
                "PostMessage was called after the toolkit thread ended: " + run.describe());
        assertEquals("0", run.value(prefix + ".notifyDelta"),
                "SendNotifyMessage was called after the toolkit thread ended: " + run.describe());
        assertEquals("0", run.value(prefix + ".sendDelta"), run.describe());
        assertEquals("0x0,0", run.value(prefix + ".published"),
                "the toolkit is still published after its thread ended: " + run.describe());
        assertEquals("false", run.value(prefix + ".ran"), run.describe());
    }

    private static void assertStarted(WinGlassChildJvm.Run run, String prefix) {
        assertEquals("true", run.value(prefix + ".created"),
                prefix + " made no toolkit window within " + WAIT_MILLIS + " ms: " + run.describe());
        assertNotEquals("0x0", run.value(prefix + ".hwnd"), run.describe());
    }

    private static void assertWarmedUp(WinGlassChildJvm.Run run) {
        assertEquals(invalidArg, run.value("warmUp.threadWait"), run.describe());
        assertEquals(invalidArg, run.value("warmUp.goAndRelease"),
                "the warm-up call of gwin_test_go_and_release was not refused, so it did something: "
                        + run.describe());
    }

    /** The answers of {@code gwin_test_go_and_release} a hold under a gate must give for the {@code ending} thread. */
    private static void assertGoAndRelease(WinGlassChildJvm.Run run, String ending) {
        assertEquals("0", run.value("go.status"), run.describe());
        assertEquals("1", run.value("go.2"), "the DllMain counter did not move within " + ENTER_MILLIS
                + " ms of go, so " + ending + " was not inside DllMain before the release and the hold proved nothing: "
                + run.describe());
        assertEquals("0", run.value("go.4"), ending + " ended while the gate held a thread: " + run.describe());
        assertEquals("1", run.value("go.5"), "the gate held no thread when it was released, so the hold proved"
                + " nothing: " + run.describe());
        assertEquals("0", run.value("go.6"), "the gate released itself at its cap: " + run.describe());
        assertEquals("1", run.value("go.7"), ending + " did not end within " + WAIT_MILLIS
                + " ms of the gate's release: " + run.describe());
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

    private static String delta(long[] before, long[] after, int which) {
        return Long.toString(after[which] - before[which]);
    }
}
