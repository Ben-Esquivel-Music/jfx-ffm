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
import com.sun.glass.ui.win.WinGlassNativeShim.DecoyHunt;
import com.sun.glass.ui.win.WinGlassNativeShim.MessageLog;
import com.sun.glass.ui.win.WinGlassNativeShim.PostedMessage;
import com.sun.glass.ui.win.WinGlassNativeShim.PrivateMessage;
import com.sun.glass.ui.win.WinGlassNativeShim.PumpedMessage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static test.com.sun.glass.ui.win.WinNativeToolkit.counters;
import static test.com.sun.glass.ui.win.WinNativeToolkit.hex;

/**
 * The toolkit window's publication and teardown, seen from the posts and sends that race it. Each test runs one
 * toolkit lifetime in a {@link WinGlassChild} JVM and reads the shim-only hooks: the park gate, which stops a poster
 * between its load of the toolkit HWND and its {@code PostMessage}; the counters of posts, sends, stale targets and
 * actions; the publication; the queue peek; and {@code gwin_test_send_action_notify}.
 * <ul>
 * <li>A parked {@code gwin_invoke_later} holds teardown: {@code gwin_terminate_loop} does not return while the
 * poster is parked and returns once it is released, and no call was aimed at a window that was no longer
 * published.</li>
 * <li>Disarming the gate ({@code gwin_test_park_arm(0)}) from another thread releases the parked poster: its
 * {@code gwin_invoke_later} returns, no thread is left parked, and the toolkit then ends normally.</li>
 * <li>Once the toolkit window is cleared, every {@code gwin_invoke_later} is refused, calls {@code PostMessage}
 * zero times and frees its action - also from the runnable that called {@code gwin_terminate_loop}, after that
 * call, while the toolkit object still exists.</li>
 * <li>A {@code gwin_invoke_and_wait} on the toolkit thread whose runnable ends the toolkit returns.</li>
 * <li>A {@code gwin_invoke_and_wait} from another thread that is queued when the toolkit ends returns, and answers
 * {@code GWIN_ERR_NO_TOOLKIT} exactly when its runnable did not run.</li>
 * <li>A {@code gwin_invoke_and_wait} from another thread whose runnable ends the toolkit answers {@code GWIN_OK}
 * after that runnable, and {@code gwin_run_loop}, which handled it as a sent message, returns with nothing posted to
 * the toolkit thread by the test after that runnable ended the toolkit, also when the toolkit thread's posted-message
 * queue is at its quota with messages posted to the toolkit window, which the destroy discards.</li>
 * <li>A {@code gwin_invoke_and_wait} from another thread whose runnable enters {@code gwin_enter_nested_event_loop},
 * and one from a third thread, handled inside that nested loop, whose runnable ends the toolkit: both answer
 * {@code GWIN_OK}, the nested loop returns and then {@code gwin_run_loop}, which handled the first call as a sent
 * message, with nothing posted to the toolkit thread by the test after the one runnable that ran in that loop's pump
 * before the first call, and a pump of the test's own that the toolkit thread runs afterwards retrieves no
 * {@code WM_TIMER} with no window.</li>
 * <li>An embedder's pump dispatches a runnable that enters {@code gwin_enter_nested_event_loop}, the only Glass pump
 * of the thread; inside it, the runnable of a {@code gwin_invoke_and_wait} pumps with a loop that is not Glass's
 * until the runnable of a second one, handled there, has ended the toolkit and that loop has retrieved the wake
 * timer's {@code WM_TIMER}: the nested loop returns all the same, and the embedder's pump retrieves no
 * {@code WM_TIMER} with no window afterwards.</li>
 * <li>An embedder's pump that goes on after a runnable it dispatched has destroyed the toolkit window
 * ({@link WinExternalPumpToolkit}) retrieves the {@code WM_TIMER} of the thread timer that window's
 * {@code WM_NCDESTROY} sets, window handle NULL, exactly once in a hold of two hundred timer periods: the timer's
 * procedure, which that pump dispatched with no Glass pump on the thread's stack, cancelled it.</li>
 * <li>The cross-thread invoke message with a {@code WPARAM} that is no pending call is ignored.</li>
 * </ul>
 */
@EnabledOnOs(OS.WINDOWS)
public class WinToolkitWindowGuardNativeTest {

    /** How long a scenario waits for any one step that should happen. */
    private static final long WAIT_MILLIS = 10_000;

    /**
     * How long a scenario waits for a step that should not happen: teardown while a poster is parked, or a
     * {@code WM_TIMER} of the wake timer in a pump that the timer should no longer reach.
     */
    private static final long HOLD_MILLIS = 2_000;

    /** A value that is neither 0 nor a pointer anything allocated: the header's {@code GWIN_TEST_HOOK_POINTER}. */
    private static final long NOT_A_PENDING_CALL = 0x0000_7FFE_1234_5678L;

    /** How many decoy windows the handle-reuse record creates at most: above the 65,536 reuses of one slot. */
    private static final long DECOY_CAP = 300_000;

    private static final int POSTERS = 4;
    private static final int POSTS_PER_POSTER = 25;

    /** {@code WM_NULL} of {@code winuser.h}: a message the toolkit window's procedure passes to DefWindowProc. */
    private static final int WM_NULL = 0x0000;

    /** {@code ERROR_NOT_ENOUGH_QUOTA} of {@code winerror.h}, what PostMessage fails with on a full queue, as text. */
    private static final String QUOTA_REFUSED = "1816";

    /** How many posts a fill makes at most: far above the default quota of a posted-message queue, 10,000. */
    private static final int FILL_CAP = 200_000;

    /**
     * How often the test wakes a pump while it is watched after the toolkit window was destroyed, so that the pump
     * retrieves a message and then waits on an empty queue until the next one.
     */
    private static final long TICK_MILLIS = 20;

    /**
     * How long after the retrieval before it a retrieval of the watched pump has to come to count as a wait, a time
     * in which the pump retrieved nothing, whether it waited on an empty queue or was held up: above the wake timer's
     * period of 10 ms ({@code USER_TIMER_MINIMUM}), so a timer that was not cancelled is due within it, with room for
     * the pump's own work between two retrievals, and below {@link #TICK_MILLIS}, so a pump that keeps up with the
     * ticks waits that long between nearly any two of them.
     */
    private static final long EMPTY_QUEUE_WAIT_MILLIS = 15;

    /**
     * How many such waits the hold needs to count: ten chances for a timer that was not cancelled against the one
     * {@code WM_TIMER} an embedder's pump is allowed, and about a tenth of the ticks of the hold, so a pump that a
     * loaded machine stalls for most of the hold still makes a valid run.
     */
    private static final int MIN_EMPTY_QUEUE_WAITS = 10;

    private static String noToolkit;
    private static String invalidArg;

    @BeforeAll
    static void requireNatives() {
        WinGlassNatives.require();
        noToolkit = Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_NO_TOOLKIT"));
        invalidArg = Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_INVALID_ARG"));
    }

    /*
     * A parked post holds teardown.
     */

    @Test
    @Timeout(120)
    public void aParkedInvokeLaterHoldsTeardownAndPostsOnlyToThePublishedWindow() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class, "parkedPost");
        System.out.println("parked post: " + run.values());
        assertEquals("true", run.value("published.matches"), run.describe());
        assertEquals("true", run.value("parked"), "the poster never reached the gate: " + run.describe());
        assertEquals("true", run.value("terminate.entered"),
                "the terminating runnable never started, so the hold proved nothing: " + run.describe());
        assertEquals("false", run.value("terminate.returnedWhileParked"),
                "gwin_terminate_loop returned while a poster was parked between its load and its PostMessage: "
                        + run.describe());
        assertEquals("true", run.value("terminate.returnedAfterRelease"), run.describe());
        assertEquals("0", run.value("counter.stale"),
                "a call was aimed at a window that was no longer the published toolkit window: " + run.describe());
        assertEquals("true", run.value("poster.ended"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The hold starts once the terminating runnable has started, so a toolkit thread
     * that reaches that runnable only after the release cannot make an unheld teardown look held. Also records what
     * the toolkit thread's queue holds after teardown.
     */
    static void parkedPost(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long hwnd = toolkit.hwnd();
        long[] published = WinGlassNativeShim.publication();
        out.put("toolkit.hwnd", hex(hwnd));
        out.put("published.matches", Boolean.toString(published[0] == hwnd
                && published[1] == toolkit.nativeThreadId()));
        WinGlassNativeShim.observe(true);

        AtomicBoolean parkedRan = new AtomicBoolean();
        Thread poster = WinNativeToolkit.startThread("poster", () -> {
            out.put("poster.arm", Integer.toString(WinGlassNativeShim.parkArm(true)));
            int status = WinGlassNativeShim.toolkitInvokeLater(() -> parkedRan.set(true));
            out.put("poster.status", Integer.toString(status));
        });
        out.put("parked", Boolean.toString(WinGlassNativeShim.parkWait((int) WAIT_MILLIS)));

        CountDownLatch terminateEntered = new CountDownLatch(1);
        CountDownLatch terminateReturned = new CountDownLatch(1);
        out.put("terminate.post", Integer.toString(toolkit.invokeLater(() -> {
            terminateEntered.countDown();
            WinGlassNativeShim.toolkitTerminateLoop();
            terminateReturned.countDown();
            recordPeek(out, hwnd);
        })));
        out.put("terminate.entered", Boolean.toString(WinNativeToolkit.await(terminateEntered, WAIT_MILLIS)));
        out.put("terminate.returnedWhileParked",
                Boolean.toString(WinNativeToolkit.await(terminateReturned, HOLD_MILLIS)));
        out.put("release", Integer.toString(WinGlassNativeShim.parkRelease()));
        out.put("terminate.returnedAfterRelease",
                Boolean.toString(WinNativeToolkit.await(terminateReturned, WAIT_MILLIS)));
        out.put("poster.ended", Boolean.toString(WinNativeToolkit.join(poster, WAIT_MILLIS)));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        out.put("parked.ran", Boolean.toString(parkedRan.get()));
        recordCounters(out, counters());
        long[] after = WinGlassNativeShim.publication();
        out.put("published.after", hex(after[0]) + "," + after[1]);
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /** The private messages left on the calling thread's queue, and how many carry the destroyed toolkit HWND. */
    private static void recordPeek(Map<String, String> out, long hwnd) {
        MessageLog peek = WinGlassNativeShim.peekPrivateMessages();
        out.put("peek.total", Integer.toString(peek.total()));
        out.put("peek.toDestroyedWindow",
                Long.toString(peek.messages().stream().filter(m -> m.hwnd() == hwnd).count()));
        out.put("peek.messages", describe(peek.messages()));
    }

    @Test
    @Timeout(120)
    public void disarmingTheGateReleasesAParkedInvokeLater() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class, "disarmedPost");
        System.out.println("disarmed post: " + run.values());
        assertEquals("0", run.value("poster.arm"), run.describe());
        assertEquals("true", run.value("parked"), "the poster never reached the gate: " + run.describe());
        assertEquals("0", run.value("disarm"), run.describe());
        assertEquals("true", run.value("poster.endedAfterDisarm"),
                "gwin_test_park_arm(0) did not release the parked poster within " + WAIT_MILLIS + " ms: "
                        + run.describe());
        assertEquals(invalidArg, run.value("release"),
                "a thread was still parked after the disarm, so gwin_test_park_release found one: " + run.describe());
        assertEquals("0", run.value("poster.status"), run.describe());
        assertEquals("true", run.value("parked.ran"), run.describe());
        assertEquals("0", run.value("terminate.post"), run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals("true", run.value("toolkit.ended"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The gate is released with {@code gwin_test_park_release} after the bounded
     * wait for the poster, so a disarm that left the poster parked holds neither the poster nor the teardown for
     * the gate's 120 s cap.
     */
    static void disarmedPost(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        WinGlassNativeShim.observe(true);
        CountDownLatch parkedRan = new CountDownLatch(1);
        Thread poster = WinNativeToolkit.startThread("poster", () -> {
            out.put("poster.arm", Integer.toString(WinGlassNativeShim.parkArm(true)));
            out.put("poster.status", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(parkedRan::countDown)));
        });
        out.put("parked", Boolean.toString(WinGlassNativeShim.parkWait((int) WAIT_MILLIS)));
        long disarmed = System.nanoTime();
        out.put("disarm", Integer.toString(WinGlassNativeShim.parkArm(false)));
        boolean ended = WinNativeToolkit.join(poster, WAIT_MILLIS);
        out.put("poster.endedAfterDisarm", Boolean.toString(ended));
        out.put("poster.millisAfterDisarm", Long.toString((System.nanoTime() - disarmed) / 1_000_000));
        out.put("release", Integer.toString(WinGlassNativeShim.parkRelease()));
        out.put("poster.ended", Boolean.toString(WinNativeToolkit.join(poster, WAIT_MILLIS)));
        out.put("parked.ran", Boolean.toString(WinNativeToolkit.await(parkedRan, WAIT_MILLIS)));
        out.put("terminate.post", Integer.toString(toolkit.terminate()));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        recordCounters(out, counters());
        out.put("toolkit.ended", Boolean.toString(toolkit.releaseAndAwaitEnd(WAIT_MILLIS)));
    }

    /*
     * Every post after the clear is refused.
     */

    @Test
    @Timeout(120)
    public void everyInvokeLaterAfterTheClearIsRefusedWithoutAPostAndFreesItsAction() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class, "postsAfterTheClear");
        assertEquals("true", run.value("inRunnable.ran"), run.describe());
        assertEquals("0x0,0", run.value("inRunnable.published"),
                "the toolkit window is still published after gwin_terminate_loop returned: " + run.describe());
        assertEquals(noToolkit, run.value("inRunnable.status"),
                "the terminating runnable's own post after gwin_terminate_loop: " + run.describe());
        assertEquals(noToolkit + "x" + POSTERS * POSTS_PER_POSTER, run.value("inRunnable.others"), run.describe());
        assertEquals("0", run.value("inRunnable.postDelta"),
                "PostMessage was called after the clear, from the terminating runnable or beside it: "
                        + run.describe());
        assertEquals(run.value("inRunnable.allocDelta"), run.value("inRunnable.freeDelta"),
                "an action refused after the clear was not freed: " + run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
        assertEquals(noToolkit + "x" + (POSTERS * POSTS_PER_POSTER + 1), run.value("afterLoop.statuses"),
                run.describe());
        assertEquals("0", run.value("afterLoop.postDelta"), run.describe());
        assertEquals(run.value("afterLoop.allocDelta"), run.value("afterLoop.freeDelta"), run.describe());
        assertEquals("0", run.value("refused.ran"), "a refused runnable ran: " + run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void postsAfterTheClear(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        WinGlassNativeShim.observe(true);
        AtomicInteger refusedRan = new AtomicInteger();
        out.put("terminate.post", Integer.toString(toolkit.invokeLater(() -> {
            WinGlassNativeShim.toolkitTerminateLoop();
            long[] before = counters();
            long[] published = WinGlassNativeShim.publication();
            out.put("inRunnable.published", hex(published[0]) + "," + published[1]);
            out.put("inRunnable.status",
                    Integer.toString(WinGlassNativeShim.toolkitInvokeLater(refusedRan::incrementAndGet)));
            // Other threads, while this runnable keeps the toolkit object alive.
            out.put("inRunnable.others", postFromThreads(refusedRan));
            long[] after = counters();
            recordDeltas(out, "inRunnable", before, after);
            out.put("inRunnable.ran", "true");
        })));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        long[] before = counters();
        List<Integer> statuses = new ArrayList<>();
        statuses.add(WinGlassNativeShim.toolkitInvokeLater(refusedRan::incrementAndGet));
        String others = postFromThreads(refusedRan);
        long[] after = counters();
        out.put("afterLoop.statuses", merge(histogram(statuses), others));
        recordDeltas(out, "afterLoop", before, after);
        out.put("refused.ran", Integer.toString(refusedRan.get()));
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /** {@value #POSTERS} threads post {@value #POSTS_PER_POSTER} runnables each; their statuses as a histogram. */
    private static String postFromThreads(AtomicInteger ran) {
        List<Integer> statuses = Collections.synchronizedList(new ArrayList<>());
        List<Thread> posters = new ArrayList<>();
        for (int i = 0; i < POSTERS; i++) {
            posters.add(WinNativeToolkit.startThread("poster-" + i, () -> {
                for (int j = 0; j < POSTS_PER_POSTER; j++) {
                    statuses.add(WinGlassNativeShim.toolkitInvokeLater(ran::incrementAndGet));
                }
            }));
        }
        for (Thread poster : posters) {
            WinNativeToolkit.join(poster, WAIT_MILLIS);
        }
        synchronized (statuses) {
            return histogram(statuses);
        }
    }

    /*
     * Synchronous calls that end the toolkit.
     */

    @Test
    @Timeout(120)
    public void anInvokeAndWaitOnTheToolkitThreadWhoseRunnableEndsTheToolkitReturns() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "toolkitThreadInvokeAndWaitThatTerminates");
        assertEquals("true", run.value("inner.returned"),
                "gwin_invoke_and_wait on the toolkit thread did not return after its runnable ended the toolkit: "
                        + run.describe());
        assertEquals("true", run.value("inner.ran"), run.describe());
        assertEquals("0", run.value("inner.status"), run.describe());
        assertEquals("1", run.value("inner.sendDelta"), "the inline path is one SendMessage: " + run.describe());
        assertEquals("0", run.value("inner.notifyDelta"), "the inline path queues nothing: " + run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void toolkitThreadInvokeAndWaitThatTerminates(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        WinGlassNativeShim.observe(true);
        CountDownLatch returned = new CountDownLatch(1);
        AtomicBoolean innerRan = new AtomicBoolean();
        out.put("outer.post", Integer.toString(toolkit.invokeLater(() -> {
            long[] before = counters();
            int status = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                WinGlassNativeShim.toolkitTerminateLoop();
                innerRan.set(true);
            });
            long[] after = counters();
            out.put("inner.status", Integer.toString(status));
            out.put("inner.sendDelta",
                    Long.toString(after[WinGlassNativeShim.COUNTER_SEND] - before[WinGlassNativeShim.COUNTER_SEND]));
            out.put("inner.notifyDelta", Long.toString(
                    after[WinGlassNativeShim.COUNTER_NOTIFY] - before[WinGlassNativeShim.COUNTER_NOTIFY]));
            returned.countDown();
        })));
        out.put("inner.returned", Boolean.toString(WinNativeToolkit.await(returned, WAIT_MILLIS)));
        out.put("inner.ran", Boolean.toString(innerRan.get()));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    @Test
    @Timeout(120)
    public void anInvokeAndWaitQueuedWhenTheToolkitEndsReturnsAndSaysWhetherItRan() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "sendQueuedAtTeardown");
        System.out.println("queued send at teardown: " + run.values());
        assertEquals("true", run.value("busy.sawPendingSend"),
                "B's call was never queued while the toolkit thread was busy: " + run.describe());
        assertEquals("true", run.value("b.returnedWhileToolkitThreadLives"),
                "gwin_invoke_and_wait from another thread did not return when the toolkit window was destroyed"
                        + " with its call queued: " + run.describe());
        boolean ran = Boolean.parseBoolean(run.value("w.ran"));
        assertEquals(ran ? "0" : noToolkit, run.value("b.status"),
                "the status must say whether the runnable ran (it " + (ran ? "did" : "did not") + "): "
                        + run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void sendQueuedAtTeardown(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        WinGlassNativeShim.observe(true);
        CountDownLatch busy = new CountDownLatch(1);
        AtomicBoolean ran = new AtomicBoolean();
        out.put("busy.post", Integer.toString(toolkit.invokeLater(() -> {
            busy.countDown();
            out.put("busy.sawPendingSend", Boolean.toString(
                    WinGlassChild.waitFor(WAIT_MILLIS, WinGlassNativeShim::sentMessagePending)));
            WinGlassNativeShim.toolkitTerminateLoop();
            out.put("busy.terminateReturned", "true");
        })));
        out.put("busy.started", Boolean.toString(WinNativeToolkit.await(busy, WAIT_MILLIS)));
        CountDownLatch bReturned = new CountDownLatch(1);
        WinNativeToolkit.startThread("B", () -> {
            out.put("b.status", Integer.toString(toolkit.invokeAndWait(() -> ran.set(true))));
            bReturned.countDown();
        });
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        out.put("b.returnedWhileToolkitThreadLives", Boolean.toString(WinNativeToolkit.await(bReturned, WAIT_MILLIS)));
        out.put("toolkit.threadEnded", Boolean.toString(toolkit.releaseAndAwaitEnd(WAIT_MILLIS)));
        out.put("b.returnedAfterToolkitThreadEnded", Boolean.toString(WinNativeToolkit.await(bReturned, WAIT_MILLIS)));
        out.put("w.ran", Boolean.toString(ran.get()));
        recordCounters(out, counters());
    }

    @Test
    @Timeout(120)
    public void anInvokeAndWaitFromAnotherThreadWhoseRunnableEndsTheToolkitAnswersOkAfterIt() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "crossThreadRunnableThatTerminates");
        assertEquals("true", run.value("b.returned"),
                "gwin_invoke_and_wait from another thread did not return after its runnable ended the toolkit: "
                        + run.describe());
        assertEquals("0", run.value("b.status"), run.describe());
        assertEquals("true", run.value("b.runnableDoneBeforeReturn"), run.describe());
        assertEquals("true", run.value("loop.returned"), "gwin_run_loop did not return within " + WAIT_MILLIS
                + " ms after a runnable it handled as a sent message ended the toolkit, with nothing posted to the"
                + " toolkit thread by the test: " + run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void crossThreadRunnableThatTerminates(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        WinGlassNativeShim.observe(true);
        AtomicBoolean done = new AtomicBoolean();
        CountDownLatch bReturned = new CountDownLatch(1);
        WinNativeToolkit.startThread("B", () -> {
            int status = toolkit.invokeAndWait(() -> {
                WinGlassNativeShim.toolkitTerminateLoop();
                done.set(true);
            });
            out.put("b.status", Integer.toString(status));
            out.put("b.runnableDoneBeforeReturn", Boolean.toString(done.get()));
            bReturned.countDown();
        });
        out.put("b.returned", Boolean.toString(WinNativeToolkit.await(bReturned, WAIT_MILLIS)));
        // Nothing here posts to the toolkit thread: the runnable destroyed the toolkit window inside a sent message,
        // after which GetMessage goes on waiting, and only the thread timer the window's WM_NCDESTROY sets gives it a
        // message to return.
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        recordCounters(out, counters());
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /**
     * The wake timer outlives a nested loop that retrieved it: X's {@code gwin_invoke_and_wait} enters the nested
     * loop from inside the {@code GetMessage} of {@code gwin_run_loop}, Y's ends the toolkit from inside the nested
     * loop's {@code GetMessage}, and once the nested loop has returned, the {@code GetMessage} of
     * {@code gwin_run_loop} below it still waits and needs a {@code WM_TIMER} of its own. Afterwards, with no Glass
     * pump left on the thread, a pump of the test's own retrieves none in {@value #HOLD_MILLIS} ms. The test posts one
     * runnable to the toolkit thread, before X starts, and nothing after it until the verdict on
     * {@code gwin_run_loop}. The run is invalid unless that runnable ran before X started, which shows that the thread
     * was inside the pump of {@code gwin_run_loop}, the only one on it that dispatches a posted message, Y's runnable
     * ran inside the nested loop and saw the toolkit window destroyed and no longer published, and the hold meets the
     * conditions of {@link #anEmbeddersPumpThatOutlivesTheToolkitWindowRetrievesTheWakeTimerOnce}.
     */
    @Test
    @Timeout(120)
    public void aNestedLoopEnteredAndTheToolkitEndedBySentInvocationsLetGwinRunLoopReturn() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "nestedLoopEnteredAndToolkitEndedBySends");
        System.out.println("nested loop and teardown by sent invocations: " + run.values());
        if (!"true".equals(run.values().get("runLoopPump.ran"))) {
            fail("INVALID RUN, not a pass: the runnable posted to the toolkit thread before X starts, which only the"
                    + " pump of gwin_run_loop dispatches, did not run within " + WAIT_MILLIS + " ms, so X was not"
                    + " started: " + run.describe());
        }
        assertEquals("0", run.value("runLoopPump.post"), run.describe());
        if (!"true".equals(run.value("x.entering"))) {
            fail("INVALID RUN, not a pass: X's runnable, which enters the nested loop, did not start within "
                    + WAIT_MILLIS + " ms: " + run.describe());
        }
        requireATeardownInside(run, "y.insideNested", "inside the nested loop X's runnable entered");
        assertEquals("true", run.value("y.returned"), "Y's gwin_invoke_and_wait did not return within " + WAIT_MILLIS
                + " ms after its runnable ended the toolkit: " + run.describe());
        assertEquals("0", run.value("y.status"), "Y's gwin_invoke_and_wait, whose runnable ran, did not answer"
                + " GWIN_OK: " + run.describe());
        assertEquals("true", run.value("nested.returned"), "the nested loop did not return within " + WAIT_MILLIS
                + " ms after Y's runnable ended the toolkit inside it: " + run.describe());
        assertEquals("true", run.value("x.returned"), "X's gwin_invoke_and_wait did not return within " + WAIT_MILLIS
                + " ms after its runnable's nested loop ended: " + run.describe());
        assertEquals("0", run.value("x.status"), "X's gwin_invoke_and_wait, whose runnable ran, did not answer"
                + " GWIN_OK: " + run.describe());
        assertEquals("true", run.value("loop.returned"), "gwin_run_loop, inside whose GetMessage X's sent invocation"
                + " ran the nested loop, did not return within " + WAIT_MILLIS + " ms after that nested loop had"
                + " returned, with nothing posted to the toolkit thread by the test after the one runnable that ran"
                + " before X started: " + run.describe());
        requireAValidHold(run, "the test's own pump on the toolkit thread", "gwin_run_loop returned");
        assertEquals("0", run.value("wake.timers"), "the pump the toolkit thread ran after gwin_run_loop had returned"
                + " retrieved a WM_TIMER with no window in the " + run.value("wake.observedMillis") + " ms after that"
                + " return, when no Glass pump of the thread was left for the wake timer to wake: " + run.describe());
        assertEquals("true", run.value("ownPump.ended"), run.describe());
        assertEquals("true", run.value("toolkit.ended"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. One runnable is posted to the toolkit thread, and X starts only once it has run:
     * only the pump of {@code gwin_run_loop} dispatches a posted message on that thread, so the thread is inside that
     * pump, which retrieves only with {@code GetMessage}, and X's sent message is handled inside that call rather than
     * before the pump, where the nested loop would be the only Glass pump of the thread. Nothing else is posted to the
     * toolkit thread before the verdict on {@code gwin_run_loop}. Between X's signal and the nested loop's
     * {@code GetMessage} the toolkit thread retrieves nothing, so Y's sent message is handled inside the nested one. A
     * loop that did not return is woken after the verdict so that the toolkit thread can end.
     */
    static void nestedLoopEnteredAndToolkitEndedBySends(Map<String, String> out) {
        OwnPump ownPump = new OwnPump();
        WinNativeToolkit toolkit = WinNativeToolkit.start(ownPump);
        long hwnd = toolkit.hwnd();
        int threadId = toolkit.nativeThreadId();
        out.put("toolkit.hwnd", hex(hwnd));
        CountDownLatch inRunLoopPump = new CountDownLatch(1);
        out.put("runLoopPump.post", Integer.toString(toolkit.invokeLater(inRunLoopPump::countDown)));
        boolean pumping = WinNativeToolkit.await(inRunLoopPump, WAIT_MILLIS);
        out.put("runLoopPump.ran", Boolean.toString(pumping));
        AtomicBoolean inNested = new AtomicBoolean();
        CountDownLatch xEntering = new CountDownLatch(1);
        CountDownLatch nestedReturned = new CountDownLatch(1);
        CountDownLatch xReturned = new CountDownLatch(1);
        if (pumping) {
            WinNativeToolkit.startThread("X", () -> {
                int status = toolkit.invokeAndWait(() -> {
                    out.put("x.thread", Thread.currentThread().getName());
                    inNested.set(true);
                    xEntering.countDown();
                    WinGlassNativeShim.toolkitEnterNestedEventLoop();
                    inNested.set(false);
                    nestedReturned.countDown();
                });
                out.put("x.status", Integer.toString(status));
                xReturned.countDown();
            });
        }
        boolean entering = pumping && WinNativeToolkit.await(xEntering, WAIT_MILLIS);
        out.put("x.entering", Boolean.toString(entering));
        if (entering) {
            CountDownLatch yReturned = new CountDownLatch(1);
            WinNativeToolkit.startThread("Y", () -> {
                int status = toolkit.invokeAndWait(() -> terminateAndRecord(out, hwnd, "y.insideNested", inNested));
                out.put("y.status", Integer.toString(status));
                yReturned.countDown();
            });
            out.put("y.returned", Boolean.toString(WinNativeToolkit.await(yReturned, WAIT_MILLIS)));
            out.put("nested.returned", Boolean.toString(WinNativeToolkit.await(nestedReturned, WAIT_MILLIS)));
            out.put("x.returned", Boolean.toString(WinNativeToolkit.await(xReturned, WAIT_MILLIS)));
        }
        long verdictStarted = System.nanoTime();
        boolean loopReturned = toolkit.awaitLoopReturn(WAIT_MILLIS);
        out.put("loop.returned", Boolean.toString(loopReturned));
        out.put("loop.waitMillis", Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - verdictStarted)));
        if (!loopReturned) {
            out.put("afterVerdict.wakes", Integer.toString(wakeUntil(threadId, () -> toolkit.awaitLoopReturn(0))));
        }
        if (loopReturned && WinNativeToolkit.await(ownPump.started, WAIT_MILLIS)) {
            holdThePump(out, threadId, ownPump::retrieved, ownPump.startNanos);
        }
        out.put("ownPump.ended", ownPump.stopAndAwaitEnd(threadId));
        out.put("toolkit.ended", Boolean.toString(toolkit.releaseAndAwaitEnd(WAIT_MILLIS)));
    }

    /**
     * The runnable that ends the toolkit inside a pump that {@code inside} says is running: records that, calls
     * {@code gwin_terminate_loop} and records whether the toolkit window still exists and what is published.
     */
    private static void terminateAndRecord(Map<String, String> out, long hwnd, String insideKey,
                                           AtomicBoolean inside) {
        out.put(insideKey, Boolean.toString(inside.get()));
        WinGlassNativeShim.toolkitTerminateLoop();
        out.put("terminate.window", Boolean.toString(WinGlassNativeShim.isWindow(hwnd)));
        long[] published = WinGlassNativeShim.publication();
        out.put("terminate.published", hex(published[0]) + "," + published[1]);
        out.put("y.thread", Thread.currentThread().getName());
        out.put("y.ran", "true");
    }

    /**
     * Fails the run as invalid unless Y's runnable ran {@code where}, as {@code insideKey} records, and saw the
     * toolkit window destroyed and no longer published.
     */
    private static void requireATeardownInside(WinGlassChildJvm.Run run, String insideKey, String where) {
        if (!"true".equals(run.values().get("y.ran"))) {
            fail("INVALID RUN, not a pass: Y's runnable, which ends the toolkit, did not run: " + run.describe());
        }
        if (!"true".equals(run.value(insideKey))) {
            fail("INVALID RUN, not a pass: Y's runnable did not run " + where + ": " + run.describe());
        }
        if (!"false".equals(run.value("terminate.window")) || !"0x0,0".equals(run.value("terminate.published"))) {
            fail("INVALID RUN, not a pass: Y's runnable did not see the toolkit window destroyed and no longer"
                    + " published after gwin_terminate_loop: " + run.describe());
        }
    }

    /**
     * The pump of the test's own that the toolkit thread of {@link #nestedLoopEnteredAndToolkitEndedBySends} runs
     * once {@code gwin_run_loop} has returned, as {@link WinExternalPumpToolkit}'s pump does: it retrieves and
     * dispatches with {@link WinGlassNativeShim#pumpOneMessage} and keeps the messages with no window, until
     * {@link #stopAndAwaitEnd}.
     */
    private static final class OwnPump implements Runnable {

        private final List<WinExternalPumpToolkit.ThreadMessage> retrieved = new CopyOnWriteArrayList<>();
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch ended = new CountDownLatch(1);
        private volatile boolean stop;
        private volatile long startNanos;

        @Override
        public void run() {
            startNanos = System.nanoTime();
            started.countDown();
            try {
                while (!stop) {
                    PumpedMessage message = WinGlassNativeShim.pumpOneMessage();
                    if (message.returned() <= 0) {
                        return;
                    }
                    if (message.hwnd() == 0) {
                        retrieved.add(new WinExternalPumpToolkit.ThreadMessage(System.nanoTime(), message.message(),
                                message.wparam()));
                    }
                }
            } finally {
                ended.countDown();
            }
        }

        List<WinExternalPumpToolkit.ThreadMessage> retrieved() {
            return List.copyOf(retrieved);
        }

        /**
         * Sets the stop flag and, if the pump started, wakes it until it ends: {@code "true"} when it ended within
         * {@value #WAIT_MILLIS} ms, {@code "false"} when not, {@code "not started"} when it had not started.
         */
        String stopAndAwaitEnd(int threadId) {
            stop = true;
            if (started.getCount() > 0) {
                return "not started";
            }
            wakeUntil(threadId, () -> ended.getCount() == 0);
            return Boolean.toString(WinNativeToolkit.await(ended, 0));
        }
    }

    /**
     * Wakes the thread {@code threadId} with a thread message every {@value #TICK_MILLIS} ms until {@code done}, for
     * {@value #WAIT_MILLIS} ms at most: for a thread whose pump waits after a verdict, so that the child can end. How
     * many wakes were posted.
     */
    private static int wakeUntil(int threadId, BooleanSupplier done) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MILLIS);
        int wakes = 0;
        while (!done.getAsBoolean() && System.nanoTime() < deadline) {
            if (WinGlassNativeShim.wakeThread(threadId)) {
                wakes++;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(TICK_MILLIS));
        }
        return wakes;
    }

    @Test
    @Timeout(120)
    public void anInvokeAndWaitFromAnotherThreadWhoseRunnableEndsTheToolkitWhileItsQueueIsFullLetsTheLoopReturn() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "crossThreadRunnableThatTerminatesWithAFullQueue");
        System.out.println("terminating runnable, full queue: " + run.values());
        assertEquals("0", run.value("blocker.post"), run.describe());
        assertEquals("true", run.value("blocker.started"), "the blocking runnable never started: " + run.describe());
        if (!QUOTA_REFUSED.equals(run.value("fill.lastError"))) {
            fail("INVALID RUN, not a pass: the fill posted " + run.value("fill.posted") + " messages to the toolkit"
                    + " window and none was refused with ERROR_NOT_ENOUGH_QUOTA (last error "
                    + run.value("fill.lastError") + "), so the toolkit thread's posted-message queue was not shown at"
                    + " its quota: " + run.describe());
        }
        if (!"true".equals(run.value("blocker.sawSend"))) {
            fail("INVALID RUN, not a pass: B's gwin_invoke_and_wait was never seen waiting in the toolkit thread's"
                    + " queue while the runnable blocked the toolkit thread: " + run.describe());
        }
        if (!"false".equals(run.value("atTerminate.posted"))
                || !QUOTA_REFUSED.equals(run.value("atTerminate.lastError"))) {
            fail("INVALID RUN, not a pass: the toolkit thread's posted-message queue was no longer at its quota when"
                    + " the runnable ended the toolkit: " + run.describe());
        }
        assertEquals("true", run.value("b.returned"),
                "gwin_invoke_and_wait from another thread did not return after its runnable ended the toolkit: "
                        + run.describe());
        assertEquals("0", run.value("b.status"), run.describe());
        assertEquals("true", run.value("b.runnableDoneBeforeReturn"), run.describe());
        assertEquals("true", run.value("loop.returned"), "gwin_run_loop did not return within " + WAIT_MILLIS
                + " ms after a runnable it handled as a sent message ended the toolkit while the toolkit thread's"
                + " posted-message queue was at its quota, with nothing posted to the toolkit thread by the test"
                + " after that runnable ended the toolkit: " + run.describe());
        assertEquals("false", run.value("afterLoop.window"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. A posted runnable blocks the toolkit thread while this thread fills its
     * posted-message queue with {@code WM_NULL} posted to the toolkit window until a post is refused, then B calls
     * {@code gwin_invoke_and_wait} with a runnable that ends the toolkit; once the blocking runnable has seen B's
     * message waiting, it returns. The toolkit thread handles B's sent message inside the {@code GetMessage} of
     * {@code gwin_run_loop} before it retrieves any posted one, so the toolkit window is destroyed with the queue at
     * its quota, which the runnable checks with one more post, and the destroy discards the messages posted to that
     * window. Nothing wakes the toolkit thread before the loop's return has been recorded; a wake after that only
     * lets a thread whose loop never returned end.
     */
    static void crossThreadRunnableThatTerminatesWithAFullQueue(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long hwnd = toolkit.hwnd();
        CountDownLatch blocking = new CountDownLatch(1);
        CountDownLatch filled = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);
        CountDownLatch unblock = new CountDownLatch(1);
        out.put("blocker.post", Integer.toString(toolkit.invokeLater(() -> {
            blocking.countDown();
            try {
                WinNativeToolkit.await(filled, WAIT_MILLIS);
                out.put("blocker.sawSend", Boolean.toString(
                        WinGlassChild.waitFor(WAIT_MILLIS, WinGlassNativeShim::sentMessagePending)));
            } finally {
                checked.countDown();
            }
            WinNativeToolkit.await(unblock, WAIT_MILLIS);
        })));
        AtomicBoolean done = new AtomicBoolean();
        CountDownLatch bReturned = new CountDownLatch(1);
        try {
            out.put("blocker.started", Boolean.toString(WinNativeToolkit.await(blocking, WAIT_MILLIS)));
            fill(out, hwnd);
            WinNativeToolkit.startThread("B", () -> {
                int status = toolkit.invokeAndWait(() -> {
                    PostedMessage oneMore = WinGlassNativeShim.postMessage(hwnd, WM_NULL);
                    out.put("atTerminate.posted", Boolean.toString(oneMore.posted()));
                    out.put("atTerminate.lastError", Integer.toString(oneMore.lastError()));
                    WinGlassNativeShim.toolkitTerminateLoop();
                    done.set(true);
                });
                out.put("b.status", Integer.toString(status));
                out.put("b.runnableDoneBeforeReturn", Boolean.toString(done.get()));
                bReturned.countDown();
            });
            filled.countDown();
            out.put("blocker.checked", Boolean.toString(WinNativeToolkit.await(checked, 2 * WAIT_MILLIS)));
        } finally {
            filled.countDown();
            unblock.countDown();
        }
        out.put("b.returned", Boolean.toString(WinNativeToolkit.await(bReturned, WAIT_MILLIS)));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        out.put("afterLoop.window", Boolean.toString(WinGlassNativeShim.isWindow(hwnd)));
        if (!toolkit.awaitLoopReturn(0)) {
            out.put("afterVerdict.wake", Boolean.toString(WinGlassNativeShim.wakeThread(toolkit.nativeThreadId())));
        }
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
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

    /*
     * An embedder's pump that outlives the toolkit window.
     */

    /**
     * With no Glass pump on the thread's stack the wake timer cancels itself: after the toolkit window was destroyed
     * inside a runnable that an embedder's pump dispatched, that pump, which goes on retrieving and dispatching,
     * retrieves a {@code WM_TIMER} with no window exactly once in {@value #HOLD_MILLIS} ms. Exactly, because that
     * pump is the only code on the toolkit thread that retrieves a posted or timer message after the destroy, so the
     * {@code WM_TIMER} it retrieved is the one whose procedure it dispatched; a procedure that did not cancel the
     * timer would give it one every period. The run is invalid unless the runnable saw the window destroyed and no
     * longer published, and the pump made at least {@value #MIN_EMPTY_QUEUE_WAITS} retrievals during the hold that
     * each came at least {@value #EMPTY_QUEUE_WAIT_MILLIS} ms after the retrieval before it, and one retrieval after
     * the hold.
     * <p>
     * That is enough without a maximum gap: a retrieval that much later than the one before means at least that long
     * passed in which the pump retrieved nothing, either waiting on an empty queue or held up by the machine. In that
     * time a timer that was not cancelled, with its period of 10 ms, came due, and it stays due until the pump's next
     * {@code GetMessage} that finds no posted message. Ten such waits stand against the one {@code WM_TIMER} allowed,
     * and a pump stalled for most of the hold still makes them.
     */
    @Test
    @Timeout(120)
    public void anEmbeddersPumpThatOutlivesTheToolkitWindowRetrievesTheWakeTimerOnce() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "embedderPumpOutlivesTheToolkitWindow");
        System.out.println("embedder's pump after the toolkit window: " + run.values());
        assertEquals("0", run.value("terminate.post"), run.describe());
        if (!"true".equals(run.value("terminate.ran")) || !"false".equals(run.value("terminate.window"))
                || !"0x0,0".equals(run.value("terminate.published"))) {
            fail("INVALID RUN, not a pass: the runnable the embedder's pump dispatched did not show the toolkit window"
                    + " destroyed and no longer published within " + WAIT_MILLIS + " ms: " + run.describe());
        }
        requireAValidHold(run, "the embedder's pump", "the destroy");
        assertEquals("1", run.value("wake.timers"), "the embedder's pump, which dispatched every message it"
                + " retrieved, did not retrieve the WM_TIMER with no window of the wake timer exactly once in the "
                + run.value("wake.observedMillis") + " ms after the toolkit window was destroyed: " + run.describe());
        assertEquals("true", run.value("pump.ended"), run.describe());
    }

    /**
     * Fails the run as invalid unless {@code pump} made at least {@value #MIN_EMPTY_QUEUE_WAITS} retrievals in the
     * {@value #HOLD_MILLIS} ms after {@code since} that each came at least {@value #EMPTY_QUEUE_WAIT_MILLIS} ms after
     * the retrieval before it, and one retrieval after the hold, as {@link #holdThePump} records them.
     */
    private static void requireAValidHold(WinGlassChildJvm.Run run, String pump, String since) {
        if (!"true".equals(run.value("pump.keptRetrieving"))) {
            fail("INVALID RUN, not a pass: required at least " + MIN_EMPTY_QUEUE_WAITS + " retrievals of " + pump
                    + " in the " + HOLD_MILLIS + " ms after " + since + " that each came at least "
                    + EMPTY_QUEUE_WAIT_MILLIS + " ms after the retrieval before it, and one retrieval after the hold;"
                    + " measured " + run.value("pump.waits") + " such retrievals, a retrieval after the hold: "
                    + run.value("pump.pastHold") + ", largest gap " + run.value("pump.maxGapMillis") + " ms: "
                    + run.describe());
        }
    }

    /**
     * Runs in {@link WinGlassChild}. The pump of a {@link WinExternalPumpToolkit} dispatches a runnable that ends the
     * toolkit with {@code gwin_terminate_loop} and goes on pumping. This thread wakes it with a thread message every
     * {@value #TICK_MILLIS} ms until {@value #HOLD_MILLIS} ms after the destroy and once more after that, waits
     * for the pump to retrieve a message after the hold, and then counts the {@code WM_TIMER} with no window among
     * what it retrieved since the destroy. A tick is a posted message and the wake timer's {@code WM_TIMER} is only
     * generated when none is queued, but the pump drains each tick at once, so a timer that stayed set would still
     * fire in nearly every period.
     */
    static void embedderPumpOutlivesTheToolkitWindow(Map<String, String> out) {
        WinExternalPumpToolkit toolkit = WinExternalPumpToolkit.start();
        long hwnd = toolkit.hwnd();
        out.put("toolkit.hwnd", hex(hwnd));
        AtomicLong destroyedNanos = new AtomicLong();
        CountDownLatch destroyed = new CountDownLatch(1);
        try {
            toolkit.releasePump();
            out.put("terminate.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                WinGlassNativeShim.toolkitTerminateLoop();
                destroyedNanos.set(System.nanoTime());
                out.put("terminate.window", Boolean.toString(WinGlassNativeShim.isWindow(hwnd)));
                long[] published = WinGlassNativeShim.publication();
                out.put("terminate.published", hex(published[0]) + "," + published[1]);
                destroyed.countDown();
            })));
            boolean ran = WinNativeToolkit.await(destroyed, WAIT_MILLIS);
            out.put("terminate.ran", Boolean.toString(ran));
            if (ran) {
                holdThePump(out, toolkit.nativeThreadId(), toolkit::threadMessages, destroyedNanos.get());
            }
        } finally {
            out.put("pump.ended", Boolean.toString(toolkit.stopAndAwaitEnd(WAIT_MILLIS)));
        }
        out.put("pump.pumped", Boolean.toString(toolkit.pumped()));
        out.put("pump.messages", Long.toString(toolkit.messages()));
        out.put("embedder.destroyed", Boolean.toString(toolkit.embedderDestroyed()));
    }

    /**
     * The wake timer outlives a pump that is not Glass's and retrieved it while a Glass pump waits below: an
     * embedder's pump dispatches a runnable that enters the nested loop, the only Glass pump of the thread; X's
     * {@code gwin_invoke_and_wait}, handled inside the nested loop's {@code GetMessage}, pumps with a loop of its own
     * ({@link WinGlassNativeShim#pumpOneMessage}); Y's, handled inside that loop, ends the toolkit, and that loop
     * retrieves the wake timer's {@code WM_TIMER} and dispatches it. The nested loop's {@code GetMessage} still waits
     * and needs a {@code WM_TIMER} of its own. Once the nested loop has returned, the embedder's pump, which goes on,
     * retrieves none in {@value #HOLD_MILLIS} ms. The run is invalid unless X's runnable ran inside the nested loop,
     * Y's ran inside X's loop and saw the toolkit window destroyed and no longer published, and the hold meets the
     * conditions of {@link #anEmbeddersPumpThatOutlivesTheToolkitWindowRetrievesTheWakeTimerOnce}.
     */
    @Test
    @Timeout(120)
    public void theNestedLoopReturnsAfterAPumpInsideItThatIsNotGlassRetrievedTheWakeTimer() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.run(WinToolkitWindowGuardNativeTest.class,
                "foreignPumpInsideTheNestedLoop");
        System.out.println("a pump that is not Glass's inside the nested loop: " + run.values());
        assertEquals("0", run.value("nested.post"), run.describe());
        if (!"true".equals(run.value("nested.entering"))) {
            fail("INVALID RUN, not a pass: the runnable the embedder's pump dispatched, which enters the nested loop,"
                    + " did not start within " + WAIT_MILLIS + " ms: " + run.describe());
        }
        if (!"true".equals(run.value("x.insideNested"))) {
            fail("INVALID RUN, not a pass: X's runnable, which pumps with a loop that is not Glass's, did not run"
                    + " inside the nested loop: " + run.describe());
        }
        requireATeardownInside(run, "y.insideXPump", "inside the loop of X's runnable");
        assertTrue(Integer.parseInt(run.value("x.pump.timers")) >= 1, "the loop of X's runnable did not retrieve a"
                + " WM_TIMER with no window within " + WAIT_MILLIS + " ms after Y's runnable ended the toolkit: "
                + run.describe());
        assertEquals("true", run.value("y.returned"), "Y's gwin_invoke_and_wait did not return within " + WAIT_MILLIS
                + " ms after its runnable ended the toolkit: " + run.describe());
        assertEquals("0", run.value("y.status"), "Y's gwin_invoke_and_wait, whose runnable ran, did not answer"
                + " GWIN_OK: " + run.describe());
        assertEquals("true", run.value("x.returned"), "X's gwin_invoke_and_wait did not return within " + WAIT_MILLIS
                + " ms after the loop of its runnable ended: " + run.describe());
        assertEquals("0", run.value("x.status"), "X's gwin_invoke_and_wait, whose runnable ran, did not answer"
                + " GWIN_OK: " + run.describe());
        assertEquals("true", run.value("nested.returned"), "the nested loop did not return within " + WAIT_MILLIS
                + " ms after a loop that is not Glass's, running inside it, had retrieved the wake timer's WM_TIMER,"
                + " with nothing posted to the toolkit thread by the test after the runnable that entered the nested"
                + " loop, which the embedder's pump had retrieved and was dispatching: " + run.describe());
        requireAValidHold(run, "the embedder's pump", "the nested loop returned");
        assertEquals("0", run.value("wake.timers"), "the embedder's pump retrieved a WM_TIMER with no window in the "
                + run.value("wake.observedMillis") + " ms after the nested loop had returned, when no Glass pump of"
                + " the thread was left for the wake timer to wake: " + run.describe());
        assertEquals("true", run.value("pump.ended"), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}. The one post to the toolkit thread before the verdict on the nested loop is the
     * runnable that enters it: the embedder's pump retrieves that post, and its dispatch enters the nested loop, so no
     * posted message is queued once the nested loop runs, and nothing is posted after it until the verdict. The
     * embedder's pump is inside that dispatch, so X's sent message is handled inside the nested loop's
     * {@code GetMessage}; between X's signal and its loop's first {@code GetMessage} the toolkit thread retrieves
     * nothing, so Y's sent message is handled inside that one. X's loop ends once the toolkit has been ended and it
     * has retrieved a {@code WM_TIMER} with no window, or as {@link #pumpUntilTheWakeTimer} says when it gives up. A
     * nested loop that did not return is woken after the verdict so that the toolkit thread can end.
     */
    static void foreignPumpInsideTheNestedLoop(Map<String, String> out) {
        WinExternalPumpToolkit toolkit = WinExternalPumpToolkit.start();
        long hwnd = toolkit.hwnd();
        int threadId = toolkit.nativeThreadId();
        out.put("toolkit.hwnd", hex(hwnd));
        AtomicBoolean inNested = new AtomicBoolean();
        AtomicBoolean inXPump = new AtomicBoolean();
        AtomicBoolean terminated = new AtomicBoolean();
        AtomicBoolean giveUp = new AtomicBoolean();
        AtomicLong nestedReturnedNanos = new AtomicLong();
        CountDownLatch nestedEntering = new CountDownLatch(1);
        CountDownLatch nestedReturned = new CountDownLatch(1);
        boolean entering = false;
        try {
            toolkit.releasePump();
            out.put("nested.post", Integer.toString(WinGlassNativeShim.toolkitInvokeLater(() -> {
                inNested.set(true);
                nestedEntering.countDown();
                WinGlassNativeShim.toolkitEnterNestedEventLoop();
                inNested.set(false);
                nestedReturnedNanos.set(System.nanoTime());
                nestedReturned.countDown();
            })));
            entering = WinNativeToolkit.await(nestedEntering, WAIT_MILLIS);
            out.put("nested.entering", Boolean.toString(entering));
            if (entering) {
                CountDownLatch xPumping = new CountDownLatch(1);
                CountDownLatch xReturned = new CountDownLatch(1);
                WinNativeToolkit.startThread("X", () -> {
                    int status = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                        out.put("x.insideNested", Boolean.toString(inNested.get()));
                        inXPump.set(true);
                        xPumping.countDown();
                        pumpUntilTheWakeTimer(out, terminated, giveUp);
                        inXPump.set(false);
                    });
                    out.put("x.status", Integer.toString(status));
                    xReturned.countDown();
                });
                out.put("x.pumping", Boolean.toString(WinNativeToolkit.await(xPumping, WAIT_MILLIS)));
                CountDownLatch yReturned = new CountDownLatch(1);
                WinNativeToolkit.startThread("Y", () -> {
                    int status = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                        terminateAndRecord(out, hwnd, "y.insideXPump", inXPump);
                        terminated.set(true);
                    });
                    out.put("y.status", Integer.toString(status));
                    yReturned.countDown();
                });
                out.put("y.returned", Boolean.toString(WinNativeToolkit.await(yReturned, WAIT_MILLIS)));
                out.put("x.returned", Boolean.toString(WinNativeToolkit.await(xReturned, WAIT_MILLIS)));
                long verdictStarted = System.nanoTime();
                boolean returned = WinNativeToolkit.await(nestedReturned, WAIT_MILLIS);
                out.put("nested.returned", Boolean.toString(returned));
                out.put("nested.waitMillis",
                        Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - verdictStarted)));
                if (returned) {
                    holdThePump(out, threadId, toolkit::threadMessages, nestedReturnedNanos.get());
                }
            }
        } finally {
            giveUp.set(true);
            if (entering && nestedReturned.getCount() > 0) {
                out.put("afterVerdict.wakes",
                        Integer.toString(wakeUntil(threadId, () -> nestedReturned.getCount() == 0)));
            }
            out.put("pump.ended", Boolean.toString(toolkit.stopAndAwaitEnd(WAIT_MILLIS)));
        }
        out.put("pump.messages", Long.toString(toolkit.messages()));
        out.put("embedder.destroyed", Boolean.toString(toolkit.embedderDestroyed()));
    }

    /**
     * The loop of X's runnable in {@link #foreignPumpInsideTheNestedLoop}: retrieves and dispatches with
     * {@link WinGlassNativeShim#pumpOneMessage} until it has retrieved a {@code WM_TIMER} with no window after
     * {@code terminated} was set. It also stops when, between two retrievals, it finds {@value #WAIT_MILLIS} ms passed
     * or {@code giveUp} set; a retrieval that waits on an empty queue is ended by the thread messages the scenario
     * posts once it gives up. Records how many messages and how many such {@code WM_TIMER}, before and after the
     * toolkit was ended, it retrieved, the timer id of the {@code WM_TIMER} that ended it ({@code none} when something
     * else did) and why it ended.
     */
    private static void pumpUntilTheWakeTimer(Map<String, String> out, AtomicBoolean terminated,
                                              AtomicBoolean giveUp) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MILLIS);
        int retrievals = 0;
        int timersBefore = 0;
        int timers = 0;
        String end = "timer";
        String timerId = "none";
        while (timers == 0) {
            if (giveUp.get() || System.nanoTime() > deadline) {
                end = giveUp.get() ? "gave up" : "deadline";
                break;
            }
            PumpedMessage message = WinGlassNativeShim.pumpOneMessage();
            if (message.returned() <= 0) {
                end = "GetMessage answered " + message.returned();
                break;
            }
            retrievals++;
            if (message.hwnd() == 0 && message.message() == WinGlassNativeShim.WM_TIMER) {
                if (terminated.get()) {
                    timers++;
                    timerId = hex(message.wparam());
                } else {
                    timersBefore++;
                }
            }
        }
        out.put("x.pump.retrievals", Integer.toString(retrievals));
        out.put("x.pump.timersBeforeTheEnd", Integer.toString(timersBefore));
        out.put("x.pump.timers", Integer.toString(timers));
        out.put("x.pump.timerId", timerId);
        out.put("x.pump.end", end);
    }

    /**
     * Wakes the thread {@code threadId} every {@value #TICK_MILLIS} ms until {@value #HOLD_MILLIS} ms after
     * {@code startNanos} and once more after that, waits until the pump whose messages with no window
     * {@code retrieved} lists has retrieved one after the hold, and records what it retrieved with no window after
     * {@code startNanos} - how many {@code WM_TIMER}, their timer ids, how many retrievals during the hold came at
     * least {@value #EMPTY_QUEUE_WAIT_MILLIS} ms after the retrieval before, the longest gap between retrievals up to
     * the first one after the hold - and whether the hold counts.
     */
    private static void holdThePump(Map<String, String> out, int threadId,
                                    Supplier<List<WinExternalPumpToolkit.ThreadMessage>> retrieved, long startNanos) {
        long holdEnd = startNanos + TimeUnit.MILLISECONDS.toNanos(HOLD_MILLIS);
        int ticks = 0;
        int refused = 0;
        while (System.nanoTime() < holdEnd) {
            if (WinGlassNativeShim.wakeThread(threadId)) {
                ticks++;
            } else {
                refused++;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(TICK_MILLIS));
        }
        out.put("hold.lastTickPosted", Boolean.toString(WinGlassNativeShim.wakeThread(threadId)));
        out.put("hold.ticks", Integer.toString(ticks));
        out.put("hold.ticksRefused", Integer.toString(refused));
        boolean pastHold = WinGlassChild.waitFor(WAIT_MILLIS,
                () -> retrieved.get().stream().anyMatch(m -> m.nanos() >= holdEnd));
        long observedUntil = System.nanoTime();
        List<WinExternalPumpToolkit.ThreadMessage> all = retrieved.get();
        List<WinExternalPumpToolkit.ThreadMessage> sinceStart = all.stream()
                .filter(m -> m.nanos() > startNanos)
                .toList();
        long waitNanos = TimeUnit.MILLISECONDS.toNanos(EMPTY_QUEUE_WAIT_MILLIS);
        long previous = startNanos;
        long maxGap = 0;
        int waits = 0;
        for (int i = 0; i < sinceStart.size(); i++) {
            long nanos = sinceStart.get(i).nanos();
            long gap = nanos - previous;
            maxGap = Math.max(maxGap, gap);
            if (nanos >= holdEnd) {
                break;
            }
            // The first one's gap starts at startNanos, which is no retrieval of this pump.
            if (i > 0 && gap >= waitNanos) {
                waits++;
            }
            previous = nanos;
        }
        long maxGapMillis = TimeUnit.NANOSECONDS.toMillis(maxGap);
        List<WinExternalPumpToolkit.ThreadMessage> timers = sinceStart.stream()
                .filter(m -> m.message() == WinGlassNativeShim.WM_TIMER)
                .toList();
        out.put("beforeStart.threadMessages", Integer.toString(all.size() - sinceStart.size()));
        out.put("pump.pastHold", Boolean.toString(pastHold));
        out.put("pump.sinceStart", Integer.toString(sinceStart.size()));
        out.put("pump.waits", Integer.toString(waits));
        out.put("pump.maxGapMillis", Long.toString(maxGapMillis));
        out.put("pump.keptRetrieving", Boolean.toString(pastHold && waits >= MIN_EMPTY_QUEUE_WAITS));
        out.put("wake.observedMillis", Long.toString(TimeUnit.NANOSECONDS.toMillis(observedUntil - startNanos)));
        out.put("wake.timers", Integer.toString(timers.size()));
        out.put("wake.timerIds", timers.stream().map(m -> hex(m.wparam())).distinct()
                .collect(Collectors.joining(",")));
        out.put("wake.firstTimerMillis", timers.isEmpty() ? "none"
                : Long.toString(TimeUnit.NANOSECONDS.toMillis(timers.get(0).nanos() - startNanos)));
    }

    /*
     * The cross-thread invoke message with a WPARAM that names no pending call.
     */

    @Test
    @Timeout(120)
    public void theCrossThreadInvokeMessageWithAnUnknownWparamIsIgnored() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinToolkitWindowGuardNativeTest.class, "unknownWparam",
                "unknownWparam", List.of(), WinGlassChildJvm.CHILD_SECONDS);
        assertTrue(run.clean(), "the toolkit window's procedure crashed on a WPARAM that is no pending call: "
                + run.describe());
        assertEquals("0", run.value("send.pointer"), run.describe());
        assertEquals("0", run.value("send.zero"), run.describe());
        assertEquals("0", run.value("send.onToolkitThread"), run.describe());
        assertEquals("true", run.value("after.ran"), "the toolkit stopped working: " + run.describe());
        assertEquals("true", run.value("loop.returned"), run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void unknownWparam(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        out.put("send.pointer", Integer.toString(WinGlassNativeShim.sendActionNotify(NOT_A_PENDING_CALL)));
        out.put("send.zero", Integer.toString(WinGlassNativeShim.sendActionNotify(0L)));
        CountDownLatch inline = new CountDownLatch(1);
        toolkit.invokeLater(() -> {
            out.put("send.onToolkitThread", Integer.toString(WinGlassNativeShim.sendActionNotify(NOT_A_PENDING_CALL)));
            inline.countDown();
        });
        WinNativeToolkit.await(inline, WAIT_MILLIS);
        CountDownLatch after = new CountDownLatch(1);
        out.put("after.post", Integer.toString(toolkit.invokeLater(after::countDown)));
        out.put("after.ran", Boolean.toString(WinNativeToolkit.await(after, WAIT_MILLIS)));
        out.put("terminate.post", Integer.toString(toolkit.terminate()));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /*
     * The handle-reuse record: opt-in, a record rather than a check, for a build whose poster does not hold teardown.
     */

    /**
     * Parks a poster, lets teardown finish if it can, hunts for the destroyed toolkit HWND with decoy windows,
     * releases the poster and reports where its {@code WM_DO_ACTION_LATER} went. Takes tens of seconds; run with
     * {@code -Dwin.glass.decoyRun=true}. It asserts only that the child ran; the values are the record.
     */
    @Test
    @Timeout(300)
    @EnabledIfSystemProperty(named = "win.glass.decoyRun", matches = "true")
    public void handleReuseRecord() {
        WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinToolkitWindowGuardNativeTest.class, "handleReuse",
                "handleReuse", List.of(), 240);
        System.out.println("handle reuse record: " + run.describe());
        assertTrue(run.clean(), run.describe());
    }

    /** Runs in {@link WinGlassChild}. */
    static void handleReuse(Map<String, String> out) {
        WinNativeToolkit toolkit = WinNativeToolkit.start();
        long hwnd = toolkit.hwnd();
        out.put("toolkit.hwnd", hex(hwnd));
        WinGlassNativeShim.observe(true);
        AtomicBoolean parkedRan = new AtomicBoolean();
        Thread poster = WinNativeToolkit.startThread("poster", () -> {
            WinGlassNativeShim.parkArm(true);
            int status = WinGlassNativeShim.toolkitInvokeLater(() -> parkedRan.set(true));
            out.put("poster.status", Integer.toString(status));
        });
        out.put("parked", Boolean.toString(WinGlassNativeShim.parkWait((int) WAIT_MILLIS)));
        out.put("terminate.post", Integer.toString(toolkit.terminate()));
        boolean tornDown = toolkit.awaitLoopReturn(WAIT_MILLIS);
        out.put("teardown.finishedWhileParked", Boolean.toString(tornDown));
        if (tornDown) {
            out.put("decoy.start", Integer.toString(WinGlassNativeShim.decoyStart()));
            long started = System.nanoTime();
            DecoyHunt hunt = WinGlassNativeShim.decoyHunt(hwnd, DECOY_CAP);
            out.put("decoy.huntMillis", Long.toString((System.nanoTime() - started) / 1_000_000));
            out.put("decoy.hunt", hunt.toString());
        }
        out.put("release", Integer.toString(WinGlassNativeShim.parkRelease()));
        out.put("poster.ended", Boolean.toString(WinNativeToolkit.join(poster, WAIT_MILLIS)));
        out.put("loop.returned", Boolean.toString(toolkit.awaitLoopReturn(WAIT_MILLIS)));
        if (tornDown) {
            WinGlassChild.waitFor(2_000, () -> WinGlassNativeShim.decoyMessages().total() > 0);
            MessageLog delivered = WinGlassNativeShim.decoyMessages();
            out.put("decoy.messages", describe(delivered.messages()));
            out.put("decoy.actionLaterToTheReusedHwnd", Long.toString(delivered.messages().stream()
                    .filter(m -> m.hwnd() == hwnd && m.message() == WinGlassNativeShim.WM_DO_ACTION_LATER).count()));
            out.put("decoy.stop", Integer.toString(WinGlassNativeShim.decoyStop()));
        }
        out.put("parked.ran", Boolean.toString(parkedRan.get()));
        recordCounters(out, counters());
        toolkit.releaseAndAwaitEnd(WAIT_MILLIS);
    }

    /*
     * Helpers.
     */

    private static void recordCounters(Map<String, String> out, long[] values) {
        out.put("counter.post", Long.toString(values[WinGlassNativeShim.COUNTER_POST]));
        out.put("counter.notify", Long.toString(values[WinGlassNativeShim.COUNTER_NOTIFY]));
        out.put("counter.send", Long.toString(values[WinGlassNativeShim.COUNTER_SEND]));
        out.put("counter.stale", Long.toString(values[WinGlassNativeShim.COUNTER_STALE]));
        out.put("counter.actionAlloc", Long.toString(values[WinGlassNativeShim.COUNTER_ACTION_ALLOC]));
        out.put("counter.actionFree", Long.toString(values[WinGlassNativeShim.COUNTER_ACTION_FREE]));
    }

    private static void recordDeltas(Map<String, String> out, String prefix, long[] before, long[] after) {
        out.put(prefix + ".postDelta", Long.toString(delta(before, after, WinGlassNativeShim.COUNTER_POST)));
        out.put(prefix + ".staleDelta", Long.toString(delta(before, after, WinGlassNativeShim.COUNTER_STALE)));
        out.put(prefix + ".allocDelta", Long.toString(delta(before, after, WinGlassNativeShim.COUNTER_ACTION_ALLOC)));
        out.put(prefix + ".freeDelta", Long.toString(delta(before, after, WinGlassNativeShim.COUNTER_ACTION_FREE)));
    }

    private static long delta(long[] before, long[] after, int counter) {
        return after[counter] - before[counter];
    }

    /** {@code "status x count"} pairs in status order, comma-separated: {@code "-2x100"}. */
    static String histogram(List<Integer> statuses) {
        Map<Integer, Long> counts = new TreeMap<>(statuses.stream()
                .collect(Collectors.groupingBy(s -> s, Collectors.counting())));
        return counts.entrySet().stream().map(e -> e.getKey() + "x" + e.getValue())
                .collect(Collectors.joining(","));
    }

    /** Two histograms of {@link #histogram} as one. */
    private static String merge(String first, String second) {
        Map<Integer, Long> counts = new TreeMap<>();
        for (String histogram : List.of(first, second)) {
            for (String pair : histogram.split(",")) {
                if (!pair.isEmpty()) {
                    int x = pair.lastIndexOf('x');
                    counts.merge(Integer.parseInt(pair.substring(0, x)), Long.parseLong(pair.substring(x + 1)),
                            Long::sum);
                }
            }
        }
        return counts.entrySet().stream().map(e -> e.getKey() + "x" + e.getValue())
                .collect(Collectors.joining(","));
    }

    private static String describe(List<PrivateMessage> messages) {
        return messages.stream()
                .map(m -> "{" + hex(m.hwnd()) + ", " + hex(m.message()) + ", " + hex(m.wparam()) + "}")
                .collect(Collectors.joining(" "));
    }
}
