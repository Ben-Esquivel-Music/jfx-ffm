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
import com.sun.glass.ui.win.WinGlassNativeShim.MessageLog;
import com.sun.glass.ui.win.WinGlassNativeShim.PostedMessage;
import com.sun.glass.ui.win.WinGlassNativeShim.PrivateMessage;
import com.sun.glass.ui.win.WinGlassNativeShim.SentMessage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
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
 * Two rules of the Glass window procedures on Windows, each test in a {@link WinGlassChild} JVM of its own, because
 * code that breaks them takes the process down.
 * <p>
 * A window gives up its {@code BaseWndProp} property while its handle is still its own: in the frame of its
 * {@code WM_NCDESTROY}, not when the outermost of its messages returns, after which the system may have handed the
 * handle value to another window. The counters of the removals, and of those made outside a {@code WM_NCDESTROY}
 * frame, show it for a window closed from inside its own {@code WM_CLOSE}, whose object is deleted only once that
 * message returns; a window closed from a runnable, which is deleted inside its close, is the control.
 * <p>
 * The toolkit window runs only the actions Glass queued itself:
 * <ul>
 * <li>{@code WM_DO_ACTION} runs only the action that this thread's {@code gwin_invoke_and_wait} is sending. A
 * {@code WPARAM} of 0 or one no call is sending is ignored and never dereferenced, whether it is sent from another
 * thread, from the toolkit thread, or from the runnable of a toolkit-thread {@code gwin_invoke_and_wait} while that
 * call's own send is in flight; genuine toolkit-thread calls, one nested inside the other, each return
 * {@code GWIN_OK} and their runnables ran.</li>
 * <li>{@code WM_DO_ACTION_LATER} runs only an action found in the list of posted actions, for the window the message
 * reached, and takes it out of the list before it runs it. A {@code WPARAM} Glass never posted is ignored, also while
 * a genuine action is listed for that window, which is left listed and runs later on the toolkit thread. The genuine
 * {@code WPARAM} of a posted action, sent once more while that action runs, frees nothing inside that send, and sent
 * again after the action was freed it is ignored; sent to another toolkit window, it is ignored there and runs only
 * on its own.</li>
 * <li>A post that a full queue refuses takes its action out of the list of posted actions and deletes it at once,
 * and the rundown of the toolkit window finds nothing listed and deletes nothing again.</li>
 * <li>Destroying a toolkit window deletes the actions posted to it and never dispatched, the published toolkit's
 * window as well as a displaced one's, so every action allocated is freed; it deletes only that window's, so an
 * action queued for a displaced toolkit window that lives on still runs there after the published toolkit has
 * ended.</li>
 * </ul>
 * The forged messages go through {@code SendMessageTimeoutW}, whose nonzero answer says that the window procedure
 * handled them. Counters count only while observing, which each scenario turns on before the counted steps.
 */
@EnabledOnOs(OS.WINDOWS)
public class WinWindowProcedureHazardsNativeTest {

    /** How long a scenario waits for any one step that should happen. */
    private static final long WAIT_MILLIS = 10_000;

    /** How long the runnable that holds a toolkit thread waits for its release at most. */
    private static final long HOLD_LIMIT_MILLIS = 60_000;

    /**
     * A value that is neither 0 nor a pointer anything allocated: a non-canonical x64 address, which no mapping can
     * contain, so that any dereference of it faults.
     */
    private static final long NOT_QUEUED = 0x8000_0000_0000_1000L;

    /** {@code WM_NULL} of {@code winuser.h}: a message the toolkit window's procedure passes to DefWindowProc. */
    private static final int WM_NULL = 0x0000;

    /** {@code ERROR_NOT_ENOUGH_QUOTA} of {@code winerror.h}, what PostMessage fails with on a full queue, as text. */
    private static final String QUOTA_REFUSED = "1816";

    /** How many posts a fill makes at most: far above the default quota of a posted-message queue, 10,000. */
    private static final int FILL_CAP = 200_000;

    /** The forged {@code WPARAM}s, by the name their values are recorded under. */
    private static final Map<String, Long> FORGED = Map.of("zero", 0L, "pointer", NOT_QUEUED);

    /** The window id of the window closed from a runnable. */
    private static final long OUTSIDE_ID = 0x5EED_0101L;

    /** The window id of the window closed from inside its own {@code WM_CLOSE}. */
    private static final long INSIDE_ID = 0x5EED_0102L;

    private static String ok;

    @BeforeAll
    static void requireNatives() {
        WinGlassNatives.require();
        ok = Integer.toString(WinGlassNativeShim.constant("GWIN_OK"));
    }

    /*
     * The window property, removed in the WM_NCDESTROY frame.
     */

    @Test
    @Timeout(120)
    public void aWindowClosedInsideItsOwnMessageLosesItsPropertyInItsDestroyFrameOnly() {
        WinGlassChildJvm.Run run = runChild("closedInsideItsOwnMessage");
        assertNotEquals("0x0", run.value("outside.hwnd"), "no window was created: " + run.describe());
        assertNotEquals("0x0", run.value("inside.hwnd"), "no window was created: " + run.describe());
        assertEquals("true", run.value("outside.step.ran"), run.describe());
        assertEquals("true", run.value("outside.closed"), run.describe());
        assertEquals("1", run.value("outside.allocDelta"), "the window closed from a runnable was not deleted inside"
                + " its close, so the control does not have its shape: " + run.describe());
        assertEquals("1", run.value("outside.propRemoveDelta"), "closing a window from a runnable did not remove its"
                + " property exactly once, so the removal counter proves nothing: " + run.describe());
        assertEquals("0", run.value("outside.lateDelta"), run.describe());

        assertEquals("true", run.value("inside.posted"), run.describe());
        assertEquals("true", run.value("slot.ran"), "the close slot did not run within " + WAIT_MILLIS + " ms of the"
                + " posted WM_CLOSE: " + run.describe());
        assertEquals("1", run.value("slot.calls"), run.describe());
        assertEquals("WinNativeToolkit", run.value("slot.thread"), run.describe());
        assertEquals("[]", run.value("slot.failures"), run.describe());
        assertEquals("true", run.value("inside.closed"), run.describe());
        assertEquals("0", run.value("inside.allocDelta"), "the window object was deleted inside its own message, so"
                + " this is not the shape the test is about: " + run.describe());
        assertEquals("1", run.value("inside.propRemoveDelta"), "the window's property was not removed exactly once"
                + " while its WM_NCDESTROY ran inside its own WM_CLOSE: " + run.describe());
        assertEquals("0", run.value("inside.lateDelta"), run.describe());

        assertEquals("true", run.value("later.ran"), run.describe());
        assertEquals("1", run.value("later.propRemoveDelta"), "the property was removed again after the window's own"
                + " message returned: " + run.describe());
        assertEquals("0", run.value("later.lateDelta"), "the property was removed outside the window's WM_NCDESTROY"
                + " frame, when the handle value may name another window: " + run.describe());
        assertEquals("2", run.value("later.allocDelta"), "once the window's own message returned, two actions: the"
                + " one its deleted object's destructor posts and this runnable's own: " + run.describe());
        assertEquals(ok, run.value("terminate.post"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. First the control: a window closed from a runnable, a toolkit-window message.
     * Then a window that a posted {@code WM_CLOSE} closes from its close slot, so its own message is on the stack.
     */
    static void closedInsideItsOwnMessage(Map<String, String> out) {
        AtomicInteger slotCalls = new AtomicInteger();
        AtomicLong insideWindow = new AtomicLong();
        AtomicReference<long[]> beforeInside = new AtomicReference<>();
        CountDownLatch slotDone = new CountDownLatch(1);
        WinGlassNativeShim.installWindowCloseTable(windowId -> {
            if (windowId != INSIDE_ID || slotCalls.incrementAndGet() != 1) {
                return;
            }
            try {
                out.put("slot.thread", Thread.currentThread().getName());
                long[] before = counters();
                out.put("inside.closed", Boolean.toString(WinGlassNativeShim.glassWindowClose(insideWindow.get())));
                recordDeltas(out, "inside", before, counters());
                beforeInside.set(before);
            } finally {
                slotDone.countDown();
            }
        });
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        try {
            long outside = createWindow(out, toolkit, "outside", OUTSIDE_ID);
            if (outside != 0) {
                runOnToolkit(out, toolkit, "outside.step", () -> {
                    long[] before = counters();
                    out.put("outside.closed", Boolean.toString(WinGlassNativeShim.glassWindowClose(outside)));
                    recordDeltas(out, "outside", before, counters());
                });
            }
            insideWindow.set(createWindow(out, toolkit, "inside", INSIDE_ID));
            if (insideWindow.get() != 0) {
                out.put("inside.posted", Boolean.toString(
                        WinGlassNativeShim.postMessage(insideWindow.get(), WinGlassNativeShim.WM_CLOSE).posted()));
                boolean slotRan = WinNativeToolkit.await(slotDone, WAIT_MILLIS);
                out.put("slot.ran", Boolean.toString(slotRan));
                if (slotRan && beforeInside.get() != null) {
                    runOnToolkit(out, toolkit, "later",
                            () -> recordDeltas(out, "later", beforeInside.get(), counters()));
                }
            }
            out.put("terminate.post", Integer.toString(toolkit.terminate()));
        } finally {
            out.put("slot.calls", Integer.toString(slotCalls.get()));
            out.put("slot.failures", WinGlassNativeShim.windowCloseFailures().toString());
            finish(out, toolkit);
        }
    }

    /*
     * WM_DO_ACTION with a WPARAM that no call is sending.
     */

    @Test
    @Timeout(120)
    public void aSyncActionMessageWithAWparamNoCallIsSendingIsIgnored() {
        WinGlassChildJvm.Run run = runChild("forgedSyncAction");
        assertEquals("true", run.value("published.matches"), run.describe());
        assertForgedIgnored(run, "otherThread");
        assertEquals("true", run.value("toolkitThread.ran"), run.describe());
        assertForgedIgnored(run, "toolkitThread");
        assertEquals("true", run.value("inFlight.ran"), run.describe());
        assertEquals(ok, run.value("inFlight.status"), run.describe());
        assertForgedIgnored(run, "inFlight");

        assertEquals("true", run.value("control.ran"), run.describe());
        assertEquals("1", run.value("control.outerRuns"), "the runnable of a genuine toolkit-thread"
                + " gwin_invoke_and_wait did not run exactly once: " + run.describe());
        assertEquals("1", run.value("control.innerRuns"), "the runnable of a genuine toolkit-thread"
                + " gwin_invoke_and_wait nested inside another's did not run exactly once: " + run.describe());
        assertEquals(ok, run.value("control.innerStatus"), run.describe());
        assertEquals(ok, run.value("control.outerStatus"), run.describe());
        assertEquals(ok, run.value("terminate.post"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The {@code inFlight} sends come from the runnable of a toolkit-thread
     * {@code gwin_invoke_and_wait}, so this thread's own {@code WM_DO_ACTION} send is in flight while they arrive.
     */
    static void forgedSyncAction(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        try {
            long hwnd = recordPublished(out, toolkit);
            sendForged(out, "otherThread", hwnd, WinGlassNativeShim.WM_DO_ACTION);
            runOnToolkit(out, toolkit, "toolkitThread",
                    () -> sendForged(out, "toolkitThread", hwnd, WinGlassNativeShim.WM_DO_ACTION));
            runOnToolkit(out, toolkit, "inFlight", () -> {
                int status = WinGlassNativeShim.toolkitInvokeAndWait(
                        () -> sendForged(out, "inFlight", hwnd, WinGlassNativeShim.WM_DO_ACTION));
                out.put("inFlight.status", Integer.toString(status));
            });

            AtomicInteger outerRuns = new AtomicInteger();
            AtomicInteger innerRuns = new AtomicInteger();
            runOnToolkit(out, toolkit, "control", () -> {
                int outer = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                    outerRuns.incrementAndGet();
                    int inner = WinGlassNativeShim.toolkitInvokeAndWait(innerRuns::incrementAndGet);
                    out.put("control.innerStatus", Integer.toString(inner));
                });
                out.put("control.outerStatus", Integer.toString(outer));
            });
            out.put("control.outerRuns", Integer.toString(outerRuns.get()));
            out.put("control.innerRuns", Integer.toString(innerRuns.get()));
            out.put("terminate.post", Integer.toString(toolkit.terminate()));
        } finally {
            finish(out, toolkit);
        }
    }

    /*
     * WM_DO_ACTION_LATER with a WPARAM that Glass never posted.
     */

    @Test
    @Timeout(120)
    public void aPostedActionMessageWithAWparamGlassNeverPostedIsIgnored() {
        WinGlassChildJvm.Run run = runChild("forgedPostedAction");
        assertEquals("true", run.value("published.matches"), run.describe());
        assertForgedIgnored(run, "otherThread");
        assertEquals("true", run.value("toolkitThread.ran"), run.describe());
        assertForgedIgnored(run, "toolkitThread");

        assertEquals("true", run.value("listed.ran"), run.describe());
        assertEquals(ok, run.value("listed.yPost"), run.describe());
        assertForgedIgnored(run, "listed");
        assertEquals("0", run.value("listed.yRunsInside"), run.describe());
        assertEquals("true", run.value("listed.yRan"), "the action listed while the forged messages arrived did not"
                + " run within " + WAIT_MILLIS + " ms: " + run.describe());
        assertEquals("1", run.value("listed.yRuns"), run.describe());
        assertEquals("WinNativeToolkit", run.value("listed.yThread"), run.describe());

        assertEquals(ok, run.value("control.post"), run.describe());
        assertEquals("true", run.value("control.ran"), "a genuine gwin_invoke_later did not run within " + WAIT_MILLIS
                + " ms after the forged messages: " + run.describe());
        assertEquals("WinNativeToolkit", run.value("control.thread"), run.describe());
        assertEquals(ok, run.value("terminate.post"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The {@code listed} sends come from a posted runnable that has just queued
     * {@code y}, which cannot be dispatched before them: the pump that would dispatch it waits for that runnable.
     */
    static void forgedPostedAction(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        try {
            long hwnd = recordPublished(out, toolkit);
            sendForged(out, "otherThread", hwnd, WinGlassNativeShim.WM_DO_ACTION_LATER);
            runOnToolkit(out, toolkit, "toolkitThread",
                    () -> sendForged(out, "toolkitThread", hwnd, WinGlassNativeShim.WM_DO_ACTION_LATER));

            AtomicInteger yRuns = new AtomicInteger();
            CountDownLatch yRan = new CountDownLatch(1);
            runOnToolkit(out, toolkit, "listed", () -> {
                out.put("listed.yPost", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                    out.put("listed.yThread", Thread.currentThread().getName());
                    yRuns.incrementAndGet();
                    yRan.countDown();
                })));
                sendForged(out, "listed", hwnd, WinGlassNativeShim.WM_DO_ACTION_LATER);
                out.put("listed.yRunsInside", Integer.toString(yRuns.get()));
            });
            out.put("listed.yRan", Boolean.toString(WinNativeToolkit.await(yRan, WAIT_MILLIS)));
            out.put("listed.yRuns", Integer.toString(yRuns.get()));

            CountDownLatch genuine = new CountDownLatch(1);
            out.put("control.post", Integer.toString(toolkit.invokeLater(() -> {
                out.put("control.thread", Thread.currentThread().getName());
                genuine.countDown();
            })));
            out.put("control.ran", Boolean.toString(WinNativeToolkit.await(genuine, WAIT_MILLIS)));
            out.put("terminate.post", Integer.toString(toolkit.terminate()));
        } finally {
            finish(out, toolkit);
        }
    }

    /*
     * The rundown of the destroyed toolkit window.
     */

    @Test
    @Timeout(120)
    public void terminateDeletesTheActionPostedAndNeverDispatched() {
        WinGlassChildJvm.Run run = runChild("queuedAtTerminate");
        assertEquals("true", run.value("step.ran"), run.describe());
        assertEquals(ok, run.value("x.post"), run.describe());
        assertEquals("1", run.value("queued.allocDelta"), run.describe());
        assertEquals("1", run.value("queued.postDelta"), "the action was not posted to the toolkit window: "
                + run.describe());
        assertEquals("false", run.value("x.ranBeforeTerminate"), run.describe());
        assertEquals("0x0,0", run.value("terminated.published"), run.describe());
        assertEquals("1", run.value("terminated.allocDelta"), "something besides the queued action was allocated"
                + " between the post and the end of gwin_terminate_loop: " + run.describe());
        assertEquals(run.value("terminated.allocDelta"), run.value("terminated.freeDelta"), "the action posted to"
                + " the toolkit window and never dispatched was not deleted when that window was destroyed: "
                + run.describe());
        assertEquals("0", run.value("terminated.peek.toWindow"), "a message posted to the destroyed toolkit window"
                + " is still on its thread's queue: " + run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("false", run.value("x.ran"), run.describe());
        assertEquals(run.value("end.alloc"), run.value("end.free"),
                "not every action allocated was freed: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. One posted runnable queues {@code x} and ends the toolkit: {@code x} cannot be
     * dispatched before, because the pump that would dispatch it is waiting for this runnable to return.
     */
    static void queuedAtTerminate(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        AtomicBoolean xRan = new AtomicBoolean();
        try {
            long hwnd = toolkit.hwnd();
            runOnToolkit(out, toolkit, "step", () -> {
                long[] before = counters();
                out.put("x.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> xRan.set(true))));
                recordDeltas(out, "queued", before, counters());
                out.put("x.ranBeforeTerminate", Boolean.toString(xRan.get()));
                WinGlassNativeShim.toolkitTerminateLoop();
                recordDeltas(out, "terminated", before, counters());
                out.put("terminated.published", published());
                List<PrivateMessage> left = peek(out, "terminated.peek");
                out.put("terminated.peek.toWindow", Long.toString(left.stream().filter(m -> m.hwnd() == hwnd).count()));
            });
        } finally {
            finish(out, toolkit);
            out.put("x.ran", Boolean.toString(xRan.get()));
            recordTotals(out, "end");
        }
    }

    /*
     * A posted action is run at most once.
     */

    @Test
    @Timeout(120)
    public void aPostedActionRunsOnceAlthoughItsMessageIsSentAgainDuringAndAfterIt() {
        WinGlassChildJvm.Run run = runChild("postedActionSentAgain");
        assertEquals("true", run.value("r1.ran"), run.describe());
        assertEquals(ok, run.value("r2.post"), run.describe());
        assertEquals("1", run.value("peek.actionLater"), "the peek did not find exactly the one message of the"
                + " queued action: " + run.describe());
        assertEquals("true", run.value("peek.toToolkit"), run.describe());
        assertEquals(hex(WinGlassNativeShim.WM_DO_ACTION_LATER), run.value("peek.message"), run.describe());
        assertEquals("true", run.value("peek.wparamNonZero"), run.describe());

        assertNotEquals("0", run.value("first.returned"), run.describe());
        assertEquals("1", run.value("first.runs"), "the genuine WPARAM of a queued action, sent to its window, did not"
                + " run it exactly once: " + run.describe());
        assertEquals("WinNativeToolkit", run.value("r2.thread"), run.describe());
        assertNotEquals("0", run.value("duringR2.returned"), run.describe());
        assertEquals("1", run.value("duringR2.runs"), run.describe());
        assertEquals("0", run.value("duringR2.freeDelta"), "the action was taken a second time while it ran: "
                + run.describe());
        assertEquals("0", run.value("duringR2.allocDelta"), run.describe());
        assertEquals("1", run.value("first.freeDelta"), "the action was not freed once it had run: " + run.describe());
        assertNotEquals("0", run.value("second.returned"), run.describe());
        assertEquals("1", run.value("second.runs"), "the WPARAM of a freed action ran something: " + run.describe());
        assertEquals("1", run.value("second.freeDelta"), run.describe());
        assertEquals("0", run.value("second.allocDelta"), run.describe());

        assertEquals(ok, run.value("terminate.post"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("1", run.value("r2.runs"), run.describe());
        assertEquals(run.value("end.alloc"), run.value("end.free"),
                "not every action allocated was freed: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. R1 queues R2, takes R2's message off the queue and sends it to the toolkit window
     * itself, which runs R2 there and then; R2 sends it once more while it runs, and R1 sends it again after R2 has
     * returned and been freed. Nothing else allocates an action meanwhile, so the freed address is not reused. The
     * run count cannot show R2's action taken a second time inside R2's own send, because the runnable registry drops
     * a runnable before it runs it; the free counter around that send can.
     */
    static void postedActionSentAgain(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        AtomicInteger r2Runs = new AtomicInteger();
        try {
            long hwnd = toolkit.hwnd();
            AtomicLong wparam = new AtomicLong();
            runOnToolkit(out, toolkit, "r1", () -> {
                out.put("r2.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                    if (r2Runs.incrementAndGet() == 1) {
                        out.put("r2.thread", Thread.currentThread().getName());
                        long[] beforeResend = counters();
                        recordSent(out, "duringR2", WinGlassNativeShim.sendMessageTimeout(hwnd,
                                WinGlassNativeShim.WM_DO_ACTION_LATER, wparam.get(), (int) WAIT_MILLIS));
                        recordDeltas(out, "duringR2", beforeResend, counters());
                        out.put("duringR2.runs", Integer.toString(r2Runs.get()));
                    }
                })));
                List<PrivateMessage> queued = peek(out, "peek");
                out.put("peek.actionLater", Integer.toString(queued.size()));
                if (queued.size() != 1) {
                    return;
                }
                PrivateMessage message = queued.get(0);
                out.put("peek.toToolkit", Boolean.toString(message.hwnd() == hwnd));
                out.put("peek.message", hex(message.message()));
                out.put("peek.wparamNonZero", Boolean.toString(message.wparam() != 0));
                wparam.set(message.wparam());
                long[] before = counters();
                for (String send : List.of("first", "second")) {
                    recordSent(out, send, WinGlassNativeShim.sendMessageTimeout(hwnd,
                            WinGlassNativeShim.WM_DO_ACTION_LATER, wparam.get(), (int) WAIT_MILLIS));
                    out.put(send + ".runs", Integer.toString(r2Runs.get()));
                    recordDeltas(out, send, before, counters());
                }
            });
            out.put("terminate.post", Integer.toString(toolkit.terminate()));
        } finally {
            finish(out, toolkit);
            out.put("r2.runs", Integer.toString(r2Runs.get()));
            recordTotals(out, "end");
        }
    }

    /*
     * Two toolkit windows: the window is part of the match, and the rundown is per window.
     */

    @Test
    @Timeout(120)
    public void aPostedActionSentToAnotherToolkitWindowRunsOnlyOnItsOwn() {
        WinGlassChildJvm.Run run = runChild("postedActionSentToAnotherToolkit");
        assertTwoToolkits(run);
        assertEquals("true", run.value("step.ran"), run.describe());
        assertEquals("B", run.value("step.thread"), run.describe());
        assertEquals(ok, run.value("r.post"), run.describe());
        assertEquals("1", run.value("peek.actionLater"), "the peek did not find exactly the one message of the"
                + " queued action: " + run.describe());
        assertEquals("true", run.value("peek.toB"), "the action was not posted to B's window: " + run.describe());
        assertNotEquals("0", run.value("toA.returned"), "A's window did not handle the message within " + WAIT_MILLIS
                + " ms: " + run.describe());
        assertEquals("0", run.value("toA.runs"), "A's window ran an action posted to B's: " + run.describe());
        assertNotEquals("0", run.value("toB.returned"), run.describe());
        assertEquals("1", run.value("toB.runs"), "B's window did not run the action posted to it: " + run.describe());
        assertEquals("B", run.value("r.thread"), run.describe());
        assertEquals("true", run.value("a.loopReturned"), run.describe());
        assertEquals("true", run.value("b.loopReturned"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. Both toolkits pump, so A handles the message B's thread sends it; B, published,
     * queues the action, takes its message off its queue and sends it first to A's window, then to its own.
     */
    static void postedActionSentToAnotherToolkit(Map<String, String> out) {
        NamedToolkit a = NamedToolkit.pumping("A");
        NamedToolkit b = null;
        try {
            if (!recordStart(out, "a", a)) {
                return;
            }
            b = NamedToolkit.pumping("B");
            if (!recordStart(out, "b", b)) {
                return;
            }
            out.put("b.publishedAtStart", published());
            WinGlassNativeShim.observe(true);
            long aWindow = a.hwnd();
            long bWindow = b.hwnd();
            AtomicInteger runs = new AtomicInteger();
            CountDownLatch stepped = new CountDownLatch(1);
            out.put("step.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                try {
                    out.put("step.thread", Thread.currentThread().getName());
                    out.put("r.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                        runs.incrementAndGet();
                        out.put("r.thread", Thread.currentThread().getName());
                    })));
                    List<PrivateMessage> queued = peek(out, "peek");
                    out.put("peek.actionLater", Integer.toString(queued.size()));
                    if (queued.size() != 1) {
                        return;
                    }
                    out.put("peek.toB", Boolean.toString(queued.get(0).hwnd() == bWindow));
                    long wparam = queued.get(0).wparam();
                    recordSent(out, "toA", WinGlassNativeShim.sendMessageTimeout(aWindow,
                            WinGlassNativeShim.WM_DO_ACTION_LATER, wparam, (int) WAIT_MILLIS));
                    out.put("toA.runs", Integer.toString(runs.get()));
                    recordSent(out, "toB", WinGlassNativeShim.sendMessageTimeout(bWindow,
                            WinGlassNativeShim.WM_DO_ACTION_LATER, wparam, (int) WAIT_MILLIS));
                    out.put("toB.runs", Integer.toString(runs.get()));
                } finally {
                    stepped.countDown();
                }
            })));
            out.put("step.ran", Boolean.toString(WinNativeToolkit.await(stepped, WAIT_MILLIS)));
        } finally {
            endBoth(out, a, b);
        }
    }

    @Test
    @Timeout(120)
    public void anActionQueuedForADisplacedToolkitRunsAfterThePublishedToolkitEnded() {
        WinGlassChildJvm.Run run = runChild("queuedForADisplacedToolkit");
        assertStarted(run, "a");
        assertEquals("true", run.value("hold.entered"), "A never entered the runnable that holds it: "
                + run.describe());
        assertEquals(run.value("a.hwnd") + "," + run.value("a.tid"), run.value("x.published"), run.describe());
        assertEquals(ok, run.value("x.post"), run.describe());
        assertStarted(run, "b");
        if (!(run.value("b.hwnd") + "," + run.value("b.tid")).equals(run.value("b.published"))) {
            fail("INVALID RUN, not a pass: B's gwin_app_create did not publish B's window in place of A's: "
                    + run.describe());
        }
        assertEquals("true", run.value("b.terminateStep"), run.describe());
        assertEquals("0x0,0", run.value("bTerminated.published"), run.describe());
        assertEquals("0", run.value("bTerminated.xRuns"), "the action ran while A was held: " + run.describe());
        assertEquals(run.value("bTerminated.allocDelta"), run.value("bTerminated.freeDelta"), "ending B freed an"
                + " action it had not allocated, the one queued for A: " + run.describe());
        assertEquals("true", run.value("hold.released"), run.describe());
        assertEquals("true", run.value("x.ran"), "the action queued for the displaced toolkit A did not run within "
                + WAIT_MILLIS + " ms of A pumping again after B had ended: " + run.describe());
        assertEquals("1", run.value("x.runs"), run.describe());
        assertEquals("A", run.value("x.thread"), run.describe());

        assertEquals(ok, run.value("y.post"), run.describe());
        assertEquals("true", run.value("aDestroyed.destroyed"), run.describe());
        assertEquals("false", run.value("aDestroyed.window"), run.describe());
        assertEquals("0", run.value("aDestroyed.allocDelta"), run.describe());
        assertEquals("1", run.value("aDestroyed.freeDelta"), "destroying the displaced toolkit's window did not delete"
                + " the action queued for it and never dispatched: " + run.describe());
        assertEquals("true", run.value("a.loopReturned"), run.describe());
        assertEquals("0", run.value("y.runs"), run.describe());
        assertEquals(run.value("end.alloc"), run.value("end.free"),
                "not every action allocated was freed: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. A pumps and is held inside a runnable while {@code x} and {@code y} are queued
     * for it; B is created on a thread that does not pump and ends with {@code gwin_terminate_loop} in a step on that
     * thread. Then {@code x} runs on A and destroys A's window, which no longer is the published one, so {@code y}
     * is never dispatched and only that window's rundown can delete it.
     */
    static void queuedForADisplacedToolkit(Map<String, String> out) {
        NamedToolkit a = NamedToolkit.pumping("A");
        NamedToolkit b = null;
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger yRuns = new AtomicInteger();
        try {
            if (!recordStart(out, "a", a)) {
                return;
            }
            WinGlassNativeShim.observe(true);
            out.put("hold.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                held.countDown();
                out.put("hold.released", Boolean.toString(WinNativeToolkit.await(release, HOLD_LIMIT_MILLIS)));
            })));
            boolean entered = WinNativeToolkit.await(held, WAIT_MILLIS);
            out.put("hold.entered", Boolean.toString(entered));
            if (!entered) {
                return;
            }
            AtomicInteger xRuns = new AtomicInteger();
            CountDownLatch xRan = new CountDownLatch(1);
            long aWindow = a.hwnd();
            out.put("x.published", published());
            out.put("x.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                try {
                    xRuns.incrementAndGet();
                    out.put("x.thread", Thread.currentThread().getName());
                    long[] before = counters();
                    out.put("aDestroyed.destroyed", Boolean.toString(WinGlassNativeShim.destroyWindow(aWindow)));
                    recordDeltas(out, "aDestroyed", before, counters());
                    out.put("aDestroyed.window", Boolean.toString(WinGlassNativeShim.isWindow(aWindow)));
                } finally {
                    xRan.countDown();
                }
            })));
            out.put("y.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(yRuns::incrementAndGet)));
            b = NamedToolkit.embedded("B");
            if (!recordStart(out, "b", b)) {
                return;
            }
            out.put("b.published", published());
            long[] before = counters();
            out.put("b.terminateStep", Boolean.toString(b.runStep(WinGlassNativeShim::toolkitTerminateLoop,
                    WAIT_MILLIS)));
            recordDeltas(out, "bTerminated", before, counters());
            out.put("bTerminated.published", published());
            out.put("bTerminated.xRuns", Integer.toString(xRuns.get()));
            release.countDown();
            out.put("x.ran", Boolean.toString(WinNativeToolkit.await(xRan, WAIT_MILLIS)));
            out.put("x.runs", Integer.toString(xRuns.get()));
        } finally {
            release.countDown();
            endBoth(out, a, b);
            out.put("y.runs", Integer.toString(yRuns.get()));
            recordTotals(out, "end");
        }
    }

    /*
     * A post that a full queue refuses.
     */

    @Test
    @Timeout(120)
    public void aPostThatAFullQueueRefusesDeletesItsActionOnce() {
        WinGlassChildJvm.Run run = runChild("refusedByAFullQueue");
        assertEquals("true", run.value("step.ran"), run.describe());
        if (!QUOTA_REFUSED.equals(run.value("fill.lastError"))) {
            fail("INVALID RUN, not a pass: the fill posted " + run.value("fill.posted") + " messages to the toolkit"
                    + " window and none was refused with ERROR_NOT_ENOUGH_QUOTA (last error "
                    + run.value("fill.lastError") + "), so the toolkit thread's posted-message queue was not shown at"
                    + " its quota: " + run.describe());
        }
        assertEquals(run.value("toolkit"), run.value("refused.published"), "the toolkit was no longer published, so"
                + " the refusal was not the quota's: " + run.describe());
        assertEquals(Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_NO_TOOLKIT")), run.value("z.post"),
                run.describe());
        assertEquals("1", run.value("refused.allocDelta"), run.describe());
        assertEquals("1", run.value("refused.freeDelta"), "the action of the refused post was not deleted at once: "
                + run.describe());
        assertEquals("1", run.value("refused.unlinkDelta"), "the refused post did not take its action out of the list"
                + " of posted actions, so the deleted action is still listed: " + run.describe());
        assertEquals("1", run.value("terminated.unlinkDelta"), "the rundown of the toolkit window took an action out"
                + " of the list of posted actions: " + run.describe());
        assertEquals("1", run.value("terminated.allocDelta"), run.describe());
        assertEquals("1", run.value("terminated.freeDelta"), "the rundown of the toolkit window deleted the action of"
                + " the refused post again: " + run.describe());
        assertEquals("0x0,0", run.value("terminated.published"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("false", run.value("z.ran"), run.describe());
        assertEquals(run.value("end.alloc"), run.value("end.free"),
                "not every action allocated was freed: " + run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. A posted runnable fills its own thread's posted-message queue, so that its
     * {@code gwin_invoke_later} of {@code z} is refused while the toolkit is still published and must take {@code z}
     * out of the list of posted actions, and then ends the toolkit, whose rundown must find nothing listed.
     */
    static void refusedByAFullQueue(Map<String, String> out) {
        WinGlassNativeShim.observe(true);
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        AtomicBoolean zRan = new AtomicBoolean();
        try {
            long hwnd = toolkit.hwnd();
            out.put("toolkit", hex(hwnd) + "," + Integer.toUnsignedLong(toolkit.nativeThreadId()));
            runOnToolkit(out, toolkit, "step", () -> {
                fill(out, hwnd);
                out.put("refused.published", published());
                long[] before = counters();
                out.put("z.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> zRan.set(true))));
                recordDeltas(out, "refused", before, counters());
                WinGlassNativeShim.toolkitTerminateLoop();
                recordDeltas(out, "terminated", before, counters());
                out.put("terminated.published", published());
            });
        } finally {
            finish(out, toolkit);
            out.put("z.ran", Boolean.toString(zRan.get()));
            recordTotals(out, "end");
        }
    }

    /*
     * Helpers.
     */

    /** Runs {@code scenario} in a child JVM, which must exit with status 0 and leave no fatal error log. */
    private static WinGlassChildJvm.Run runChild(String scenario) {
        WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinWindowProcedureHazardsNativeTest.class, scenario,
                scenario, List.of(), WinGlassChildJvm.CHILD_SECONDS);
        System.out.println(scenario + ": " + run.values());
        assertTrue(run.clean(), "the child JVM crashed or failed; a window procedure that dereferences a WPARAM Glass"
                + " did not queue, or frees an action twice, ends it this way: " + run.describe());
        return run;
    }

    /**
     * Posts {@code step} to the toolkit with {@code gwin_invoke_later} and waits for it; records {@code <key>.post}
     * and {@code <key>.ran}.
     */
    private static void runOnToolkit(Map<String, String> out, WinNativeToolkit toolkit, String key, Runnable step) {
        CountDownLatch done = new CountDownLatch(1);
        out.put(key + ".post", Integer.toString(toolkit.invokeLater(() -> {
            try {
                step.run();
            } finally {
                done.countDown();
            }
        })));
        out.put(key + ".ran", Boolean.toString(WinNativeToolkit.await(done, WAIT_MILLIS)));
    }

    /** Creates a {@code TITLED} window with {@code windowId} on the toolkit thread; its HWND, or 0. */
    private static long createWindow(Map<String, String> out, WinNativeToolkit toolkit, String prefix,
                                     long windowId) {
        AtomicLong window = new AtomicLong();
        runOnToolkit(out, toolkit, prefix + ".create",
                () -> window.set(WinGlassNativeShim.glassWindowCreate(windowId)));
        out.put(prefix + ".hwnd", hex(window.get()));
        return window.get();
    }

    /** Records whether the published toolkit is this one, and answers its HWND. */
    private static long recordPublished(Map<String, String> out, WinNativeToolkit toolkit) {
        long[] published = WinGlassNativeShim.publication();
        out.put("published.matches", Boolean.toString(published[0] == toolkit.hwnd()
                && published[1] == Integer.toUnsignedLong(toolkit.nativeThreadId())));
        return toolkit.hwnd();
    }

    /**
     * Sends {@code message} with each forged {@code WPARAM} to {@code hwnd} from the calling thread and records, under
     * {@code prefix}, what each send answered and how the action counters moved over all of them.
     */
    private static void sendForged(Map<String, String> out, String prefix, long hwnd, int message) {
        long[] before = counters();
        for (Map.Entry<String, Long> forged : FORGED.entrySet()) {
            recordSent(out, prefix + "." + forged.getKey(),
                    WinGlassNativeShim.sendMessageTimeout(hwnd, message, forged.getValue(), (int) WAIT_MILLIS));
        }
        recordDeltas(out, prefix, before, counters());
    }

    /** Posts {@code WM_NULL} to {@code hwnd} until a post is refused, {@value #FILL_CAP} times at most. */
    private static void fill(Map<String, String> out, long hwnd) {
        int posted = 0;
        PostedMessage last = null;
        while (posted < FILL_CAP) {
            last = WinGlassNativeShim.postMessage(hwnd, WM_NULL);
            if (!last.posted()) {
                break;
            }
            posted++;
        }
        out.put("fill.posted", Integer.toString(posted));
        out.put("fill.lastError", last == null || last.posted() ? "none" : Integer.toString(last.lastError()));
    }

    /** Each forged send was handled and answered 0, and no action was allocated or freed by them. */
    private static void assertForgedIgnored(WinGlassChildJvm.Run run, String prefix) {
        for (String forged : FORGED.keySet()) {
            String key = prefix + "." + forged;
            assertNotEquals("0", run.value(key + ".returned"), "(" + key + ") the toolkit window's procedure did not"
                    + " handle the forged message within " + WAIT_MILLIS + " ms: " + run.describe());
            assertEquals("0", run.value(key + ".result"), "(" + key + ") " + run.describe());
        }
        assertEquals("0", run.value(prefix + ".allocDelta"), run.describe());
        assertEquals("0", run.value(prefix + ".freeDelta"), "(" + prefix + ") a forged message freed an action: "
                + run.describe());
    }

    private static void recordSent(Map<String, String> out, String prefix, SentMessage sent) {
        out.put(prefix + ".returned", Long.toString(sent.returned()));
        out.put(prefix + ".result", Long.toString(sent.result()));
        out.put(prefix + ".lastError", Integer.toString(sent.lastError()));
    }

    /**
     * Removes the private messages posted to the calling thread's queue, records them under {@code prefix} and
     * answers those that are {@code WM_DO_ACTION_LATER}.
     */
    private static List<PrivateMessage> peek(Map<String, String> out, String prefix) {
        MessageLog log = WinGlassNativeShim.peekPrivateMessages();
        out.put(prefix + ".total", Integer.toString(log.total()));
        out.put(prefix + ".messages", log.messages().stream()
                .map(m -> "{" + hex(m.hwnd()) + ", " + hex(m.message()) + ", " + hex(m.wparam()) + "}")
                .collect(Collectors.joining(" ")));
        return log.messages().stream().filter(m -> m.message() == WinGlassNativeShim.WM_DO_ACTION_LATER).toList();
    }

    /**
     * The counters that moved between {@code before} and {@code after}: actions allocated and freed, posts apart from
     * the preference sinks', the property removals with the late ones among them, and the actions taken out of the
     * list of posted actions.
     */
    private static void recordDeltas(Map<String, String> out, String prefix, long[] before, long[] after) {
        out.put(prefix + ".allocDelta", delta(before, after, WinGlassNativeShim.COUNTER_ACTION_ALLOC));
        out.put(prefix + ".freeDelta", delta(before, after, WinGlassNativeShim.COUNTER_ACTION_FREE));
        out.put(prefix + ".postDelta", delta(before, after, WinGlassNativeShim.COUNTER_NON_PREFS_POST));
        out.put(prefix + ".propRemoveDelta", delta(before, after, WinGlassNativeShim.COUNTER_PROP_REMOVE));
        out.put(prefix + ".lateDelta", delta(before, after, WinGlassNativeShim.COUNTER_PROP_REMOVE_LATE));
        out.put(prefix + ".unlinkDelta", delta(before, after, WinGlassNativeShim.COUNTER_POSTED_UNLINK));
    }

    private static String delta(long[] before, long[] after, int counter) {
        return Long.toString(after[counter] - before[counter]);
    }

    /** The actions allocated and freed since observing began. */
    private static void recordTotals(Map<String, String> out, String prefix) {
        out.put(prefix + ".alloc", Long.toString(WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_ALLOC)));
        out.put(prefix + ".free", Long.toString(WinGlassNativeShim.counter(WinGlassNativeShim.COUNTER_ACTION_FREE)));
    }

    /** The published toolkit HWND and thread id as {@code "<hwnd>,<thread id>"}: {@code "0x0,0"} for none. */
    private static String published() {
        long[] publication = WinGlassNativeShim.publication();
        return hex(publication[0]) + "," + publication[1];
    }

    /** Records whether the toolkit's loop returned, then lets its thread end. */
    private static void finish(Map<String, String> out, WinNativeToolkit toolkit) {
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /**
     * Ends both toolkits of a two-toolkit scenario: A, displaced, by a posted {@code WM_CLOSE} unless its window is
     * already gone, then B, if it still has a window, by {@code gwin_terminate_loop} on its own thread; records
     * whether each pumping loop returned.
     */
    private static void endBoth(Map<String, String> out, NamedToolkit a, NamedToolkit b) {
        if (a.hwnd() != 0 && WinGlassNativeShim.isWindow(a.hwnd())) {
            out.put("a.close", Boolean.toString(
                    WinGlassNativeShim.postMessage(a.hwnd(), WinGlassNativeShim.WM_CLOSE).posted()));
        }
        out.put("a.loopReturned", Boolean.toString(a.awaitLoopReturn(WAIT_MILLIS)));
        if (b != null) {
            if (b.hwnd() != 0 && WinGlassNativeShim.isWindow(b.hwnd())) {
                out.put("b.end", Boolean.toString(b.runStep(WinGlassNativeShim::toolkitTerminateLoop, WAIT_MILLIS)));
            }
            if (b.pumps()) {
                out.put("b.loopReturned", Boolean.toString(b.awaitLoopReturn(WAIT_MILLIS)));
            }
            b.release();
        }
        a.release();
    }

    /**
     * Waits for {@code toolkit} to have created its window, and for a pumping one to run its loop; records
     * {@code <prefix>.created}, {@code .hwnd}, {@code .tid} and {@code .looping}; whether it got that far.
     */
    private static boolean recordStart(Map<String, String> out, String prefix, NamedToolkit toolkit) {
        boolean created = toolkit.awaitCreated(WAIT_MILLIS);
        out.put(prefix + ".created", Boolean.toString(created));
        if (!created || toolkit.hwnd() == 0) {
            return false;
        }
        out.put(prefix + ".hwnd", hex(toolkit.hwnd()));
        out.put(prefix + ".tid", Long.toString(toolkit.threadId()));
        if (!toolkit.pumps()) {
            return true;
        }
        boolean looping = toolkit.awaitLooping(WAIT_MILLIS);
        out.put(prefix + ".looping", Boolean.toString(looping));
        return looping;
    }

    private static void assertStarted(WinGlassChildJvm.Run run, String prefix) {
        assertEquals("true", run.value(prefix + ".created"),
                prefix + " made no toolkit window within " + WAIT_MILLIS + " ms: " + run.describe());
        assertNotEquals("0x0", run.value(prefix + ".hwnd"), run.describe());
    }

    /** Both toolkits pump, and B, not A, is the published toolkit. */
    private static void assertTwoToolkits(WinGlassChildJvm.Run run) {
        assertStarted(run, "a");
        assertEquals("true", run.value("a.looping"), run.describe());
        assertStarted(run, "b");
        assertEquals("true", run.value("b.looping"), run.describe());
        if (!(run.value("b.hwnd") + "," + run.value("b.tid")).equals(run.value("b.publishedAtStart"))) {
            fail("INVALID RUN, not a pass: B's gwin_app_create did not publish B's window in place of A's: "
                    + run.describe());
        }
        assertEquals(ok, run.value("step.post"), run.describe());
    }

    /**
     * A toolkit on a daemon thread of its own, named as the scenario names it, of which a process may hold two. A
     * pumping one runs {@code gwin_run_loop} after {@code gwin_app_create}; one that does not pump runs on its thread
     * the steps {@link #runStep} hands it. Either stays alive until {@link #release()}, or for
     * {@link WinNativeToolkit#KEEP_ALIVE_MILLIS} at most.
     */
    private static final class NamedToolkit {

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

        private NamedToolkit(String name, boolean pump) {
            this.pump = pump;
            this.thread = new Thread(this::body, name);
            this.thread.setDaemon(true);
        }

        static NamedToolkit pumping(String name) {
            NamedToolkit toolkit = new NamedToolkit(name, true);
            toolkit.thread.start();
            return toolkit;
        }

        static NamedToolkit embedded(String name) {
            NamedToolkit toolkit = new NamedToolkit(name, false);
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

        /**
         * Runs {@code step} on the thread of a toolkit that does not pump; whether it ran within {@code millis}.
         * A pumping toolkit gets it through {@code gwin_invoke_later} instead, which only the published one receives.
         */
        boolean runStep(Runnable step, long millis) {
            CountDownLatch done = new CountDownLatch(1);
            Runnable counted = () -> {
                try {
                    step.run();
                } finally {
                    done.countDown();
                }
            };
            if (pump) {
                WinGlassNativeShim.toolkitInvokeLater(counted);
            } else {
                steps.add(counted);
            }
            return WinNativeToolkit.await(done, millis);
        }

        boolean pumps() {
            return pump;
        }

        boolean awaitCreated(long millis) {
            return WinNativeToolkit.await(created, millis);
        }

        boolean awaitLooping(long millis) {
            return WinNativeToolkit.await(looping, millis);
        }

        boolean awaitLoopReturn(long millis) {
            return WinNativeToolkit.await(loopReturned, millis);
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
}
