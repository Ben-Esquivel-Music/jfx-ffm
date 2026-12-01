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
import com.sun.glass.ui.win.WinGlassNativeShim.ClassLog;
import com.sun.glass.ui.win.WinGlassNativeShim.LoggedClass;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static test.com.sun.glass.ui.win.WinNativeToolkit.counters;
import static test.com.sun.glass.ui.win.WinNativeToolkit.hex;

/**
 * {@code gwin_terminate_loop} unregisters the window classes of the toolkit window and of a Glass window closed before
 * it. Each test runs one toolkit lifetime in a {@link WinGlassChild} JVM that opens one {@code TITLED} window. Three
 * of them then, in one step on the toolkit thread, close it, check the control and call {@code gwin_terminate_loop}
 * with no pump in between, as {@code Application.terminate} does. {@code gwin_test_class_log} names the classes
 * {@code BaseWnd} registered while observing - turned on before the toolkit is created, and not again - and says
 * whether each is still registered.
 * <p>
 * The control, after the close and before the terminate: both classes are registered and the window existed. Where
 * the window object was deleted inside its close, its destructor has posted the unregistering action to the toolkit
 * window (one post and one action more since just before the close) and nothing has run it (no action freed), so it
 * is not what unregisters the classes afterwards. The three shapes:
 * <ul>
 * <li>the step is a runnable posted with {@code gwin_invoke_later}: a toolkit-window message is on the stack, and the
 * toolkit object outlives its {@code DestroyWindow};</li>
 * <li>the step runs on the toolkit thread outside any message and with no pump: the toolkit object is deleted inside
 * its {@code DestroyWindow};</li>
 * <li>the step is the window's own {@code WM_CLOSE}, through the window table's close slot: the window object is
 * deleted only when that message returns, after {@code gwin_terminate_loop}, so at the control no action has been
 * allocated yet, and the one its destructor allocates later is refused, never posted.</li>
 * </ul>
 * One more test takes the ordinary path, a window closed while the toolkit runs: the pump dispatches its destructor's
 * action, which unregisters the window's class while the toolkit window's stays registered until
 * {@code gwin_terminate_loop}.
 * <p>
 * The last test calls {@code gwin_terminate_loop} inside the window's destroy, from the window table's destroy slot
 * while {@code gwin_window_close} runs: the toolkit drains the recorded classes before the closing window records its
 * own, and nothing is published to run the unregistering action the window's destructor posts afterwards, so
 * {@code gwin_window_close} has to unregister that class itself before it returns.
 * <p>
 * Every count of posts leaves out the preference sinks' posts, which a WinRT event can add at any time. The
 * ordinary-path test puts one inside its counted close, by invoking a preference sink on the toolkit thread just
 * before it.
 */
@EnabledOnOs(OS.WINDOWS)
public class WinToolkitClassUnregisterNativeTest {

    /** How long a scenario waits for any one step that should happen. */
    private static final int WAIT_MILLIS = 8_000;

    /** The window id handed to {@code gwin_window_create}; only the close table of the third shape receives it. */
    private static final long WINDOW_ID = 0x5EED_0001L;

    private static final Pattern TOOLKIT_CLASS = Pattern.compile("GlassWndClass-GlassToolkitWindowClass-\\d+");
    private static final Pattern WINDOW_CLASS = Pattern.compile("GlassWndClass-GlassWindowClass-\\d+");

    @BeforeAll
    static void requireNatives() {
        WinGlassNatives.require();
    }

    @Test
    @Timeout(120)
    public void terminateInAPostedRunnableUnregistersTheToolkitAndWindowClasses() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitClassUnregisterNativeTest.class, "postedRunnable");
        System.out.println("posted runnable: " + run.values());
        assertEquals("0", run.value("step.post"), run.describe());
        assertStepRan(run);
        assertControlWithPostedAction(run);
        assertClasses(run, "after", false);
        assertClasses(run, "outer", false);
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("1", run.value("user32Resolved"), run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void postedRunnable(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long window = createWindow(out, toolkit);
        if (window != 0) {
            CountDownLatch stepped = new CountDownLatch(1);
            out.put("step.post", Integer.toString(toolkit.invokeLater(() -> {
                closeCheckTerminate(out, window);
                stepped.countDown();
            })));
            out.put("step.ran", Boolean.toString(WinNativeToolkit.await(stepped, WAIT_MILLIS)));
        } else {
            toolkit.terminate();
        }
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        recordClassLog(out, "outer", WinGlassNativeShim.classLog());
        recordUser32Resolved(out);
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    @Test
    @Timeout(120)
    public void terminateOutsideAnyMessageUnregistersTheToolkitAndWindowClasses() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitClassUnregisterNativeTest.class, "directStep");
        System.out.println("direct step: " + run.values());
        assertNotEquals("0x0", run.value("toolkit.hwnd"), run.describe());
        assertStepRan(run);
        assertControlWithPostedAction(run);
        assertClasses(run, "after", false);
        assertClasses(run, "outer", false);
        assertEquals("1", run.value("toolkit.ended"), run.describe());
        assertEquals("1", run.value("user32Resolved"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The toolkit thread never pumps; the last class log is read once its handle says
     * it has ended.
     */
    static void directStep(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        CountDownLatch captured = new CountDownLatch(1);
        CountDownLatch stepped = new CountDownLatch(1);
        AtomicReference<CapturedThread> self = new AtomicReference<>();
        WinNativeToolkit.startThread("toolkit", () -> {
            self.set(WinGlassNativeShim.threadCapture());
            captured.countDown();
            long hwnd = WinGlassNativeShim.toolkitCreate();
            out.put("toolkit.hwnd", hex(hwnd));
            if (hwnd == 0) {
                return;
            }
            long window = WinGlassNativeShim.glassWindowCreate(WINDOW_ID);
            out.put("window.hwnd", hex(window));
            if (window != 0) {
                closeCheckTerminate(out, window);
                stepped.countDown();
            } else {
                WinGlassNativeShim.toolkitTerminateLoop();
            }
        });
        out.put("step.ran", Boolean.toString(WinNativeToolkit.await(stepped, 2L * WAIT_MILLIS)));
        if (WinNativeToolkit.await(captured, WAIT_MILLIS)) {
            out.put("toolkit.ended", Integer.toString(WinGlassNativeShim.threadWait(self.get().handle(), WAIT_MILLIS)));
        }
        recordClassLog(out, "outer", WinGlassNativeShim.classLog());
        recordUser32Resolved(out);
    }

    @Test
    @Timeout(120)
    public void terminateInsideTheWindowsOwnCloseUnregistersTheToolkitAndWindowClasses() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitClassUnregisterNativeTest.class,
                "closedInsideItsOwnClose");
        System.out.println("closed inside its own close: " + run.values());
        assertEquals("true", run.value("close.posted"), run.describe());
        assertStepRan(run);
        assertEquals(Long.toString(WINDOW_ID), run.value("close.windowId"), run.describe());
        assertEquals("WinNativeToolkit", run.value("close.thread"),
                "the close slot did not run on the toolkit thread: " + run.describe());
        assertEquals("[]", run.value("close.failures"), run.describe());
        assertClasses(run, "control", true);
        assertEquals("true", run.value("close.result"), run.describe());
        assertEquals("0", run.value("control.postDelta"),
                "something was posted before the window's own message returned: " + run.describe());
        assertEquals("0", run.value("control.allocDelta"), "the window object was deleted inside its own message, so"
                + " this is not the shape it was meant to be: " + run.describe());
        assertEquals("0", run.value("control.freeDelta"), run.describe());
        assertClasses(run, "after", false);
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("0", run.value("outer.postDelta"), "an action reached the toolkit window after the close, where"
                + " every one must have been refused: " + run.describe());
        assertEquals("2", run.value("outer.allocDelta"), "after the close exactly two unregistering actions are"
                + " allocated - the toolkit object's, deleted inside gwin_terminate_loop, and the window object's,"
                + " deleted when its own message returns - each refused because nothing is published: "
                + run.describe());
        assertEquals(run.value("outer.allocDelta"), run.value("outer.freeDelta"),
                "an action allocated after the close was not freed by its refused post: " + run.describe());
        assertClasses(run, "outer", false);
        assertEquals("1", run.value("user32Resolved"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The {@code WM_CLOSE} is posted and the toolkit thread's pump dispatches it, so
     * the window's message is the outermost on the stack and no toolkit-window message is below it.
     */
    static void closedInsideItsOwnClose(Map<String, String> out) {
        AtomicLong window = new AtomicLong();
        AtomicReference<long[]> beforeClose = new AtomicReference<>();
        CountDownLatch stepped = new CountDownLatch(1);
        WinGlassNativeShim.installWindowCloseTable(windowId -> {
            out.put("close.windowId", Long.toString(windowId));
            out.put("close.thread", Thread.currentThread().getName());
            beforeClose.set(closeCheckTerminate(out, window.get()));
            stepped.countDown();
        });
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        window.set(createWindow(out, toolkit));
        if (window.get() != 0) {
            out.put("close.posted", Boolean.toString(
                    WinGlassNativeShim.postMessage(window.get(), WinGlassNativeShim.WM_CLOSE).posted()));
            out.put("step.ran", Boolean.toString(WinNativeToolkit.await(stepped, WAIT_MILLIS)));
        } else {
            toolkit.terminate();
        }
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        long[] before = beforeClose.get();
        if (before != null) {
            recordDeltas(out, "outer", before, counters());
        }
        recordClassLog(out, "outer", WinGlassNativeShim.classLog());
        out.put("close.failures", WinGlassNativeShim.windowCloseFailures().toString());
        recordUser32Resolved(out);
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /*
     * The ordinary path: a window closed while the toolkit lives, whose posted action the pump dispatches.
     */

    @Test
    @Timeout(120)
    public void aWindowClosedWhileTheToolkitRunsHasItsClassUnregisteredByTheActionThePumpRuns() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitClassUnregisterNativeTest.class,
                "closedWhileTheToolkitRuns");
        System.out.println("closed while the toolkit runs: " + run.values());
        assertNotEquals("0x0", run.value("window.hwnd"), "no window was created: " + run.describe());
        assertEquals("0", run.value("close.post"), run.describe());
        assertEquals("true", run.value("close.ran"), run.describe());
        assertEquals("true", run.value("close.result"), run.describe());
        assertEquals("0", run.value("sink.status"),
                "no AutoHideScrollBarsChanged delegate was kept, or it failed: " + run.describe());
        assertTrue(Long.parseLong(run.value("close.preferencePostDelta")) >= 1,
                "the sink invoked just before the close posted nothing: " + run.describe());
        assertEquals("1", run.value("close.postDelta"), "the closed window's destructor did not post its"
                + " unregistering action, or the sink's preference post was counted with it: " + run.describe());
        assertEquals("1", run.value("close.allocDelta"), run.describe());
        assertEquals("0", run.value("close.freeDelta"), run.describe());
        assertEquals("0", run.value("pumped.post"), run.describe());
        assertEquals("true", run.value("pumped.ran"), run.describe());
        assertClasses(run, "pumped", true, false);
        assertEquals("2", run.value("pumped.postDelta"), "since just before the close, two posts apart from the"
                + " preference sinks': the destructor's unregistering action and this runnable: " + run.describe());
        assertEquals("2", run.value("pumped.allocDelta"),
                "since just before the close, two actions: the destructor's and this runnable's: " + run.describe());
        assertEquals("2", run.value("pumped.freeDelta"), "since just before the close, two actions freed: the closing"
                + " runnable's, once it returned, and the destructor's, once the pump had run it: " + run.describe());
        assertClasses(run, "after", false);
        assertEquals("0x0,0", run.value("after.published"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertClasses(run, "outer", false);
        assertEquals("1", run.value("user32Resolved"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. Three runnables in turn: one creates the window, one closes it - its destructor
     * posts the unregistering action to the toolkit window - and one, posted only after the destructor has posted
     * that action and so dispatched after it, reads the class log, then calls {@code gwin_terminate_loop}. Just
     * before the close the closing runnable invokes the {@code AutoHideScrollBarsChanged} sink, so that the counted
     * interval holds a preference post the post counts must leave out. No preferences table is installed, so the
     * pump hands the {@code WM_PREFERENCES_CHANGED} it dispatches to no upcall.
     */
    static void closedWhileTheToolkitRuns(Map<String, String> out) {
        WinGlassNativeShim.prefsCapture(true);
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long window = createWindow(out, toolkit);
        if (window == 0) {
            toolkit.terminate();
        } else {
            AtomicReference<long[]> beforeClose = new AtomicReference<>();
            CountDownLatch closed = new CountDownLatch(1);
            out.put("close.post", Integer.toString(toolkit.invokeLater(() -> {
                long[] before = counters();
                out.put("sink.status",
                        Integer.toString(WinGlassNativeShim.prefsInvoke(WinGlassNativeShim.DELEGATE_AUTO_HIDE)));
                out.put("close.result", Boolean.toString(WinGlassNativeShim.glassWindowClose(window)));
                recordDeltas(out, "close", before, counters());
                beforeClose.set(before);
                closed.countDown();
            })));
            boolean closeRan = WinNativeToolkit.await(closed, WAIT_MILLIS);
            out.put("close.ran", Boolean.toString(closeRan));
            if (closeRan) {
                CountDownLatch pumped = new CountDownLatch(1);
                out.put("pumped.post", Integer.toString(toolkit.invokeLater(() -> {
                    recordClassLog(out, "pumped", WinGlassNativeShim.classLog());
                    recordDeltas(out, "pumped", beforeClose.get(), counters());
                    WinGlassNativeShim.toolkitTerminateLoop();
                    recordClassLog(out, "after", WinGlassNativeShim.classLog());
                    long[] published = WinGlassNativeShim.publication();
                    out.put("after.published", hex(published[0]) + "," + published[1]);
                    pumped.countDown();
                })));
                out.put("pumped.ran", Boolean.toString(WinNativeToolkit.await(pumped, WAIT_MILLIS)));
            } else {
                toolkit.terminate();
            }
        }
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        recordClassLog(out, "outer", WinGlassNativeShim.classLog());
        recordUser32Resolved(out);
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /*
     * A terminate inside the window's destroy: the window records its class only after the toolkit has drained.
     */

    @Test
    @Timeout(120)
    public void terminateInsideTheWindowsDestroyCallbackLeavesNoClassRegisteredOnceTheCloseReturns() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitClassUnregisterNativeTest.class,
                "terminatedInsideTheDestroyCallback");
        System.out.println("terminated inside the destroy callback: " + run.values());
        assertNotEquals("0x0", run.value("window.hwnd"), "no window was created: " + run.describe());
        assertEquals("0", run.value("close.post"), run.describe());
        assertEquals("true", run.value("close.ran"), run.describe());
        assertEquals("1", run.value("destroy.calls"),
                "the destroy slot did not run exactly once inside gwin_window_close: " + run.describe());
        assertEquals(Long.toString(WINDOW_ID), run.value("destroy.windowId"), run.describe());
        assertEquals("WinNativeToolkit", run.value("destroy.thread"),
                "the destroy slot did not run on the toolkit thread: " + run.describe());
        assertEquals("[]", run.value("destroy.failures"), run.describe());
        assertEquals("0x0,0", run.value("slot.published"),
                "gwin_terminate_loop inside the destroy slot left the toolkit published: " + run.describe());
        assertClasses(run, "slot", false, true);
        assertEquals("true", run.value("close.result"), run.describe());
        assertClasses(run, "after", false);
        assertEquals("0x0,0", run.value("after.published"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertClasses(run, "outer", false);
        assertEquals("1", run.value("user32Resolved"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. A posted runnable closes the window with {@code gwin_window_close}; the window
     * table's destroy slot, inside that close, calls {@code gwin_terminate_loop} and reads the class log: the toolkit
     * window's class is unregistered there and the closing window's still registered, because the window records its
     * class only at its {@code WM_NCDESTROY}, after the toolkit has drained the recorded classes and when nothing is
     * published to run the unregistering action its destructor posts. The class log after the close says whether
     * {@code gwin_window_close} unregistered it itself.
     */
    static void terminatedInsideTheDestroyCallback(Map<String, String> out) {
        AtomicInteger destroyCalls = new AtomicInteger();
        WinGlassNativeShim.installWindowDestroyTable(windowId -> {
            destroyCalls.incrementAndGet();
            out.put("destroy.windowId", Long.toString(windowId));
            out.put("destroy.thread", Thread.currentThread().getName());
            WinGlassNativeShim.toolkitTerminateLoop();
            recordClassLog(out, "slot", WinGlassNativeShim.classLog());
            long[] published = WinGlassNativeShim.publication();
            out.put("slot.published", hex(published[0]) + "," + published[1]);
        });
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long window = createWindow(out, toolkit);
        if (window == 0) {
            toolkit.terminate();
        } else {
            CountDownLatch closed = new CountDownLatch(1);
            out.put("close.post", Integer.toString(toolkit.invokeLater(() -> {
                out.put("close.result", Boolean.toString(WinGlassNativeShim.glassWindowClose(window)));
                recordClassLog(out, "after", WinGlassNativeShim.classLog());
                long[] published = WinGlassNativeShim.publication();
                out.put("after.published", hex(published[0]) + "," + published[1]);
                closed.countDown();
            })));
            out.put("close.ran", Boolean.toString(WinNativeToolkit.await(closed, WAIT_MILLIS)));
        }
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        out.put("destroy.calls", Integer.toString(destroyCalls.get()));
        recordClassLog(out, "outer", WinGlassNativeShim.classLog());
        out.put("destroy.failures", WinGlassNativeShim.windowDestroyFailures().toString());
        recordUser32Resolved(out);
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /*
     * Helpers.
     */

    /** Creates the {@code TITLED} window on the toolkit thread, in a runnable of its own; its HWND, or 0. */
    private static long createWindow(Map<String, String> out, WinNativeToolkit toolkit) {
        AtomicLong window = new AtomicLong();
        CountDownLatch created = new CountDownLatch(1);
        out.put("create.post", Integer.toString(toolkit.invokeLater(() -> {
            window.set(WinGlassNativeShim.glassWindowCreate(WINDOW_ID));
            created.countDown();
        })));
        out.put("create.ran", Boolean.toString(WinNativeToolkit.await(created, WAIT_MILLIS)));
        out.put("window.hwnd", hex(window.get()));
        return window.get();
    }

    /**
     * The step, on the toolkit thread: closes the window, records the control - the class log and the counters
     * moved since just before the close - then calls {@code gwin_terminate_loop} and records the class log again.
     * The counters from just before the close.
     */
    private static long[] closeCheckTerminate(Map<String, String> out, long window) {
        long[] before = counters();
        out.put("close.result", Boolean.toString(WinGlassNativeShim.glassWindowClose(window)));
        long[] afterClose = counters();
        recordClassLog(out, "control", WinGlassNativeShim.classLog());
        recordDeltas(out, "control", before, afterClose);
        WinGlassNativeShim.toolkitTerminateLoop();
        recordClassLog(out, "after", WinGlassNativeShim.classLog());
        long[] published = WinGlassNativeShim.publication();
        out.put("after.published", hex(published[0]) + "," + published[1]);
        out.put("step.done", "true");
        return before;
    }

    /**
     * Posts to the toolkit window apart from the preference sinks' - which a WinRT event can add at any time - from
     * the one counter that counts only those, not as all posts minus the preference sinks':
     * {@link WinNativeToolkit#counters()} reads the counters one by one, and a difference of two counters read
     * separately is not a snapshot. Then the preference sinks' posts, as a diagnostic, and the actions allocated and
     * freed.
     */
    private static void recordDeltas(Map<String, String> out, String prefix, long[] before, long[] after) {
        out.put(prefix + ".postDelta", Long.toString(after[WinGlassNativeShim.COUNTER_NON_PREFS_POST]
                - before[WinGlassNativeShim.COUNTER_NON_PREFS_POST]));
        out.put(prefix + ".preferencePostDelta", Long.toString(after[WinGlassNativeShim.COUNTER_PREFS_POST]
                - before[WinGlassNativeShim.COUNTER_PREFS_POST]));
        out.put(prefix + ".allocDelta", Long.toString(after[WinGlassNativeShim.COUNTER_ACTION_ALLOC]
                - before[WinGlassNativeShim.COUNTER_ACTION_ALLOC]));
        out.put(prefix + ".freeDelta", Long.toString(after[WinGlassNativeShim.COUNTER_ACTION_FREE]
                - before[WinGlassNativeShim.COUNTER_ACTION_FREE]));
    }

    /** The {@code gwin_app_create} calls whose delay-load resolve of user32 answered {@code S_OK} while observing. */
    private static void recordUser32Resolved(Map<String, String> out) {
        long resolved = WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_USER32_RESOLVED);
        out.put("user32Resolved", Long.toString(resolved));
    }

    private static void recordClassLog(Map<String, String> out, String prefix, ClassLog log) {
        out.put(prefix + ".total", Integer.toString(log.total()));
        for (int i = 0; i < log.classes().size(); i++) {
            LoggedClass logged = log.classes().get(i);
            out.put(prefix + "." + i + ".name", logged.name());
            out.put(prefix + "." + i + ".registered", Boolean.toString(logged.registered()));
        }
    }

    private static void assertStepRan(WinGlassChildJvm.Run run) {
        assertNotEquals("0x0", run.value("window.hwnd"), "no window was created: " + run.describe());
        assertEquals("true", run.value("step.ran"), run.describe());
        assertEquals("true", run.value("step.done"), run.describe());
    }

    /**
     * The control of the two shapes whose window object is deleted inside its close: both classes registered, the
     * close succeeded, and its destructor's action posted and not run.
     */
    private static void assertControlWithPostedAction(WinGlassChildJvm.Run run) {
        assertClasses(run, "control", true);
        assertEquals("true", run.value("close.result"), run.describe());
        assertEquals("1", run.value("control.postDelta"),
                "the closed window's destructor did not post its unregistering action: " + run.describe());
        assertEquals("1", run.value("control.allocDelta"), run.describe());
        assertEquals("0", run.value("control.freeDelta"),
                "an action ran or was freed before gwin_terminate_loop, with no pump in between: " + run.describe());
        assertEquals("0x0,0", run.value("after.published"), run.describe());
    }

    /** {@link #assertClasses(WinGlassChildJvm.Run, String, boolean, boolean)} with both classes in one state. */
    private static void assertClasses(WinGlassChildJvm.Run run, String prefix, boolean registered) {
        assertClasses(run, prefix, registered, registered);
    }

    /**
     * The class log {@code prefix}: exactly two classes, the toolkit window's first and the window's second, by
     * name, each registered or not as asked.
     */
    private static void assertClasses(WinGlassChildJvm.Run run, String prefix, boolean toolkitRegistered,
                                      boolean windowRegistered) {
        assertEquals("2", run.value(prefix + ".total"),
                "not exactly the toolkit window's and the window's class were registered while observing: "
                        + run.describe());
        String toolkitClass = run.value(prefix + ".0.name");
        String windowClass = run.value(prefix + ".1.name");
        assertTrue(TOOLKIT_CLASS.matcher(toolkitClass).matches(),
                "the first class registered is not the toolkit window's: " + toolkitClass + "; " + run.describe());
        assertTrue(WINDOW_CLASS.matcher(windowClass).matches(),
                "the second class registered is not the Glass window's: " + windowClass + "; " + run.describe());
        assertEquals(Boolean.toString(toolkitRegistered), run.value(prefix + ".0.registered"),
                "(" + prefix + ") the toolkit window's class " + toolkitClass + " is not " + state(toolkitRegistered)
                        + ": " + run.describe());
        assertEquals(Boolean.toString(windowRegistered), run.value(prefix + ".1.registered"),
                "(" + prefix + ") the window's class " + windowClass + " is not " + state(windowRegistered) + ": "
                        + run.describe());
    }

    private static String state(boolean registered) {
        return registered ? "still registered" : "unregistered";
    }
}
