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
import com.sun.glass.ui.win.WinGlassNativeShim.SentMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The release {@code glass.dll} carries no test hook (US-068). The javafx.graphics native build writes two builds of
 * the library: the release build to {@code target/native/bin}, which every other module, {@code tests/system} and a
 * packaged runtime load, and a test build with every {@code gwin_test_*} hook compiled in (CMake option
 * {@code GLASS_WIN_TEST_HOOKS}) to {@code target/native/test-bin}, which this module's surefire configuration puts
 * first on {@code java.library.path}, so that the other {@code Win*} test classes load it.
 * <p>
 * A child JVM ({@link WinGlassChild}) whose {@code java.library.path} is the release directory alone loads the
 * release build and proves two things: {@code WinGlassNative} initializes against it - the library loads, every
 * eager symbol binds and the ABI check passes, which it could not while the facade bound three of the hooks - and
 * none of the {@code gwin_test_*} names {@code glass_win_api.h} declares resolves in it. The positive control runs in
 * this JVM, which loaded the test build: every one of those names resolves there, so the lookup in the child would
 * have found them.
 * <p>
 * A second child on the release build ends a toolkit thread without {@code gwin_terminate_loop} while a
 * {@code gwin_invoke_and_wait} from another thread is queued for it, with production exports only: the release
 * build's {@code DllMain} must retire the thread's publication and release the call, as the thread-end tests of the
 * test build prove for that build. With no hook to count the queued call, the child proves the caller is inside the
 * library's wait for it: the caller owns a window, and a message sent to that window is answered while the call
 * waits, because that wait is the only place the caller retrieves messages, and it is entered only once the call is
 * queued.
 * <p>
 * Nothing is skipped: on Windows the release {@code glass.dll} must exist, because this module builds it, and a
 * missing one fails. {@code -Dwin.glass.releaseLibraryDir=<dir>} ({@link #RELEASE_DIR_PROPERTY}) points the children at
 * another directory; pointed at {@code target/native/test-bin} the release test has to fail, which is how it is shown
 * to be able to.
 */
@EnabledOnOs(OS.WINDOWS)
public class WinReleaseGlassLibraryTest {

    /** Where the child takes {@code glass.dll} from instead of {@link #RELEASE_DIR}. */
    static final String RELEASE_DIR_PROPERTY = "win.glass.releaseLibraryDir";

    /** The child's comma-separated list of the hook names it looks up. */
    static final String HOOK_NAMES_PROPERTY = "win.glass.testHookNames";

    /** The release build's directory, relative to the module directory, surefire's working directory. */
    private static final Path RELEASE_DIR = Path.of("target", "native", "bin");

    /** The test build's directory, relative to the module directory. */
    private static final Path TEST_DIR = Path.of("target", "native", "test-bin");

    /** The header that declares every {@code gwin_*} export, relative to the module directory. */
    private static final Path HEADER = Path.of("src", "main", "native-glass", "win", "glass_win_api.h");

    /** One exported declaration of a hook: {@code GLASS_WIN_EXPORT <type> gwin_test_<name>(}. */
    private static final Pattern HOOK_DECLARATION =
            Pattern.compile("GLASS_WIN_EXPORT\\s[^;(]*?\\b(gwin_test_\\w+)\\s*\\(");

    /**
     * The hooks the shim binds besides its twenty-eight {@link WinGlassNativeShim#TOOLKIT_HOOK_NAMES}, in the
     * header's order: with those, the 37 the header declares, 26 of them since ABI 7 took them out of the release
     * build. The header may declare more; it may not declare fewer, or the parse below has stopped finding them.
     */
    private static final List<String> TABLE_HOOK_NAMES = List.of("gwin_test_fire_callback",
            "gwin_test_fire_window_callback", "gwin_test_fire_screen_callback", "gwin_test_fire_clipboard_callback",
            "gwin_test_fire_dnd_callback", "gwin_test_string_block", "gwin_test_fire_accessible_callback",
            "gwin_test_fire_text_range_callback", "gwin_test_variant_offsets");

    private static final String GLASS_FILE = System.mapLibraryName("glass");

    /** How long the thread-end child waits for any one step that should happen. */
    private static final int WAIT_MILLIS = 8_000;

    /** {@code WM_GETTEXTLENGTH} of {@code winuser.h}. */
    private static final int WM_GETTEXTLENGTH = 0x000E;

    /** The text of the waiting caller's window, whose length is what {@code WM_GETTEXTLENGTH} answers. */
    private static final String B_WINDOW_TEXT = "answered inside the wait";

    /** The child of the release library's tests, launched by whichever of those needs it first. */
    private static WinGlassChildJvm.Run releaseRun;

    @Test
    public void theHeaderDeclaresEveryHookTheShimBinds() {
        List<String> declared = declaredHooks();
        List<String> known = new ArrayList<>(TABLE_HOOK_NAMES);
        known.addAll(WinGlassNativeShim.TOOLKIT_HOOK_NAMES);
        assertEquals(37, known.size());
        List<String> undeclared = known.stream().filter(name -> !declared.contains(name)).toList();
        assertEquals(List.of(), undeclared, "hooks the shim binds that " + HEADER + " no longer declares as"
                + " GLASS_WIN_EXPORT (declared: " + declared + ")");
    }

    /**
     * The positive control: this JVM loaded the test build, from {@link #TEST_DIR}, and every hook the header
     * declares resolves in it.
     */
    @Test
    public void theTestBuildExportsEveryHook() throws IOException {
        Path testGlass = TEST_DIR.resolve(GLASS_FILE).toAbsolutePath();
        assertTrue(Files.isRegularFile(testGlass), "no test build of glass.dll at " + testGlass + ": the"
                + " javafx.graphics native build writes it there with -DGLASS_WIN_TEST_HOOKS=ON, and every Win* class"
                + " that calls a gwin_test_* hook needs it");
        WinGlassNativeShim.loadLibrary();
        String loaded = WinGlassNativeShim.loadedModulePath(GLASS_FILE);
        assertTrue(loaded != null && Files.isSameFile(Path.of(loaded), testGlass), "this JVM loaded " + loaded
                + ", not the test build " + testGlass + ": target/native/test-bin must come before target/native/bin"
                + " on java.library.path (" + System.getProperty("java.library.path") + ")");
        List<String> missing = declaredHooks().stream()
                .filter(name -> !WinGlassNativeShim.resolves("glass!" + name)).toList();
        assertEquals(List.of(), missing, "hooks the test build " + loaded + " does not export");
    }

    /** The child loaded the release build and nothing else, and {@code WinGlassNative} initialized against it. */
    @Test
    public void theReleaseBuildInitializesTheFacade() throws IOException {
        Path releaseGlass = releaseDirectory().resolve(GLASS_FILE);
        WinGlassChildJvm.Run run = releaseRun();
        assertEquals(releaseDirectory().toString(), run.value("library.path"),
                "the child's java.library.path is not the release directory alone: " + run.describe());
        String loaded = run.value(WinGlassChild.LOADED_GLASS_PATH);
        assertTrue(Files.isSameFile(Path.of(loaded), releaseGlass),
                "the child loaded " + loaded + ", not " + releaseGlass + ": " + run.describe());
        String expected = Integer.toString(WinGlassNativeShim.expectedAbiVersion());
        assertEquals(expected, run.value("abi.expected"), run.describe());
        assertEquals(expected, run.value("abi.actual"), run.describe());
    }

    /** No {@code gwin_test_*} name resolves in the release build, and the facade bound none. */
    @Test
    public void theReleaseBuildExportsNoTestHook() {
        List<String> declared = declaredHooks();
        WinGlassChildJvm.Run run = releaseRun();
        assertEquals(Integer.toString(declared.size()), run.value("hooks.checked"), run.describe());
        assertEquals("", run.value("hooks.resolving"), "test hooks the release glass.dll exports, which only its"
                + " test build may: " + run.describe());
        assertEquals("", run.value("bound.hooks"), "test hooks WinGlassNative bound: " + run.describe());
    }

    /** Runs in {@link WinGlassChild}, with {@code java.library.path} set to the release directory alone. */
    static void releaseLibrary(Map<String, String> out) {
        out.put("library.path", System.getProperty("java.library.path"));
        String names = System.getProperty(HOOK_NAMES_PROPERTY, "");
        if (names.isEmpty()) {
            throw new IllegalStateException("no " + HOOK_NAMES_PROPERTY + " to look up");
        }
        WinGlassNativeShim.loadLibrary();
        out.put("abi.expected", Integer.toString(WinGlassNativeShim.expectedAbiVersion()));
        out.put("abi.actual", Integer.toString(WinGlassNativeShim.abiVersion()));
        List<String> hooks = List.of(names.split(","));
        out.put("hooks.checked", Integer.toString(hooks.size()));
        out.put("hooks.resolving", hooks.stream()
                .filter(name -> WinGlassNativeShim.resolves("glass!" + name)).collect(Collectors.joining(",")));
        out.put("bound.hooks", WinGlassNativeShim.boundSymbols().stream()
                .filter(symbol -> symbol.startsWith("glass!gwin_test_")).collect(Collectors.joining(",")));
    }

    /**
     * The release build retires a toolkit thread that ends without {@code gwin_terminate_loop}, as the test build's
     * thread-end tests prove it for the test build: a {@code gwin_invoke_and_wait} queued from another thread before
     * the toolkit thread ended returns {@code GWIN_ERR_NO_TOOLKIT}, its runnable not run. With no hook in this build
     * the child proves the call queued with system calls that do not depend on the library: a
     * {@code WM_GETTEXTLENGTH} sent to the caller's own window is answered while the caller is in the call, which
     * only the library's wait for a queued call does, and, more weakly, {@code GetQueueStatus} on the toolkit thread
     * sees a sent message waiting. It bounds the wait for the call's return: a call that is never released fails the
     * bound.
     */
    @Test
    @Timeout(120)
    public void theReleaseBuildReleasesACallQueuedBeforeTheToolkitThreadEnded() throws IOException {
        Path releaseGlass = releaseDirectory().resolve(GLASS_FILE);
        assertTrue(Files.isRegularFile(releaseGlass), "no release glass.dll at " + releaseGlass + ": the"
                + " javafx.graphics native build writes it there, so a missing one is a broken build");
        WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinReleaseGlassLibraryTest.class, "releaseThreadEnd",
                "releaseThreadEnd", List.of("-Djava.library.path=" + releaseDirectory()),
                WinGlassChildJvm.CHILD_SECONDS);
        System.out.println("release glass.dll, thread end: " + run.describe());
        assertEquals(List.of(), run.errorFiles(), "the child left a fatal error log: " + run.describe());
        assertEquals(releaseDirectory().toString(), run.value("library.path"),
                "the child's java.library.path is not the release directory alone: " + run.describe());
        String loaded = run.value(WinGlassChild.LOADED_GLASS_PATH);
        assertTrue(Files.isSameFile(Path.of(loaded), releaseGlass),
                "the child loaded " + loaded + ", not " + releaseGlass + ": " + run.describe());
        assertEquals("true", run.value("a.created"), run.describe());
        assertNotEquals("0x0", run.value("toolkit.hwnd"), "gwin_app_create made no toolkit window: "
                + run.describe());
        assertNotEquals("0x0", run.value("b.window"), "B created no window of its own: " + run.describe());
        assertEquals("true", run.value("b.calling"), run.describe());
        if (!"true".equals(run.value("b.inNativeWait"))) {
            fail("INVALID RUN, not a pass: B never answered the WM_GETTEXTLENGTH sent to its own window (answered "
                    + run.value("send.returned") + ", result " + run.value("send.result") + ", GetLastError "
                    + run.value("send.lastError") + "), so it was not inside the library's wait for its queued"
                    + " gwin_invoke_and_wait and the toolkit thread was not released: " + run.describe());
        }
        if (!"true".equals(run.value("a.sawPendingSend"))) {
            fail("INVALID RUN, not a pass: B's gwin_invoke_and_wait was never seen queued in the toolkit thread's"
                    + " message queue (GetQueueStatus) before the toolkit thread was released to end, so the run"
                    + " tested nothing: " + run.describe());
        }
        if (!"true".equals(run.value("b.blockedAtRelease"))) {
            fail("INVALID RUN, not a pass: B's gwin_invoke_and_wait had already returned when the toolkit thread was"
                    + " released to end, so the run tested nothing: " + run.describe());
        }
        assertEquals("true", run.value("a.ended"), run.describe());
        assertEquals("true", run.value("b.returned"), "a gwin_invoke_and_wait queued before the toolkit thread ended"
                + " did not return within " + WAIT_MILLIS + " ms of its end: the release glass.dll did not retire the"
                + " ended toolkit thread: " + run.describe());
        assertEquals(Integer.toString(WinGlassNativeShim.constant("GWIN_ERR_NO_TOOLKIT")), run.value("b.status"),
                run.describe());
        assertEquals("false", run.value("runnable.ran"),
                "the queued runnable ran although its toolkit thread ended: " + run.describe());
        assertEquals("true", run.value("b.windowDestroyed"), run.describe());
        assertEquals(0, run.exitCode(), run.describe());
    }

    /**
     * Runs in {@link WinGlassChild}, with {@code java.library.path} set to the release directory alone, so only the
     * production exports exist. A creates the toolkit, polls its queue status until a sent message waits in it and
     * then waits on a latch, retrieving no message at all, so B's call stays queued until A ends. B creates a
     * message-only window, says it is calling, calls {@code gwin_invoke_and_wait} and destroys its window once the
     * call has returned. This thread then sends that window {@code WM_GETTEXTLENGTH}: B answers it only from inside
     * the library's wait for its queued call, the one place B retrieves messages, so an answer proves the call
     * queued and B waiting, where B's latch alone does not - B counts it down before its downcall. A is released only
     * once both checks held. All three are daemons: a thread that is never released cannot hold the child.
     */
    static void releaseThreadEnd(Map<String, String> out) {
        out.put("library.path", System.getProperty("java.library.path"));
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch queued = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicLong hwnd = new AtomicLong();
        Thread a = WinNativeToolkit.startThread("A", () -> {
            hwnd.set(WinGlassNativeShim.toolkitCreate());
            created.countDown();
            if (hwnd.get() != 0) {
                out.put("a.sawPendingSend", Boolean.toString(
                        WinGlassChild.waitFor(WAIT_MILLIS, WinGlassNativeShim::sentMessagePending)));
                queued.countDown();
            }
            WinNativeToolkit.await(release, WinNativeToolkit.KEEP_ALIVE_MILLIS);
        });
        out.put("a.created", Boolean.toString(WinNativeToolkit.await(created, WAIT_MILLIS)));
        out.put("toolkit.hwnd", WinNativeToolkit.hex(hwnd.get()));
        if (hwnd.get() == 0) {
            release.countDown();
            return;
        }
        AtomicBoolean ran = new AtomicBoolean();
        AtomicBoolean bReturned = new AtomicBoolean();
        AtomicLong bWindow = new AtomicLong();
        CountDownLatch calling = new CountDownLatch(1);
        CountDownLatch bDone = new CountDownLatch(1);
        WinNativeToolkit.startThread("B", () -> {
            bWindow.set(WinGlassNativeShim.createMessageOnlyStatic(B_WINDOW_TEXT));
            out.put("b.window", WinNativeToolkit.hex(bWindow.get()));
            calling.countDown();
            if (bWindow.get() == 0) {
                return;
            }
            try {
                int status = WinGlassNativeShim.toolkitInvokeAndWait(() -> {
                    System.err.println("the queued gwin_invoke_and_wait runnable runs on " + Thread.currentThread());
                    ran.set(true);
                });
                out.put("b.status", Integer.toString(status));
                bReturned.set(true);
            } finally {
                out.put("b.windowDestroyed", Boolean.toString(WinGlassNativeShim.destroyWindow(bWindow.get())));
                bDone.countDown();
            }
        });
        out.put("b.calling", Boolean.toString(WinNativeToolkit.await(calling, WAIT_MILLIS)));
        if (bWindow.get() == 0) {
            return;
        }
        SentMessage sent = WinGlassNativeShim.sendMessageTimeout(bWindow.get(), WM_GETTEXTLENGTH, WAIT_MILLIS);
        out.put("send.returned", Long.toString(sent.returned()));
        out.put("send.result", Long.toString(sent.result()));
        out.put("send.lastError", Integer.toString(sent.lastError()));
        boolean inNativeWait = sent.returned() != 0 && sent.result() == B_WINDOW_TEXT.length();
        out.put("b.inNativeWait", Boolean.toString(inNativeWait));
        if (!inNativeWait || !WinNativeToolkit.await(queued, 2 * WAIT_MILLIS)) {
            // Without both reports the run proves nothing, so A is not released: the parent fails the run as invalid.
            return;
        }
        out.put("b.blockedAtRelease", Boolean.toString(!bReturned.get()));
        release.countDown();
        out.put("a.ended", Boolean.toString(WinNativeToolkit.join(a, WAIT_MILLIS)));
        out.put("b.returned", Boolean.toString(WinNativeToolkit.await(bDone, WAIT_MILLIS)));
        out.put("runnable.ran", Boolean.toString(ran.get()));
    }

    /**
     * Launches the child once, after checking that the release build exists: a missing one fails here, never skips,
     * because this module's native build writes it.
     */
    private static synchronized WinGlassChildJvm.Run releaseRun() {
        if (releaseRun == null) {
            Path releaseGlass = releaseDirectory().resolve(GLASS_FILE);
            assertTrue(Files.isRegularFile(releaseGlass), "no release glass.dll at " + releaseGlass + ": the"
                    + " javafx.graphics native build writes it there, so a missing one is a broken build (build the"
                    + " natives with \"mvn -pl modules/javafx.graphics -am test\", without -DskipNative=true)");
            List<String> options = List.of("-Djava.library.path=" + releaseDirectory(),
                    "-D" + HOOK_NAMES_PROPERTY + "=" + String.join(",", declaredHooks()));
            WinGlassChildJvm.Run run = WinGlassChildJvm.launch(WinReleaseGlassLibraryTest.class, "releaseLibrary",
                    "releaseLibrary", options, WinGlassChildJvm.CHILD_SECONDS);
            System.out.println("release glass.dll: " + run.describe());
            assertTrue(run.clean(), "the child that loads the release glass.dll failed: " + run.describe());
            releaseRun = run;
        }
        return releaseRun;
    }

    /** {@link #RELEASE_DIR}, or what {@link #RELEASE_DIR_PROPERTY} names, absolute. */
    private static Path releaseDirectory() {
        String override = System.getProperty(RELEASE_DIR_PROPERTY, "");
        return (override.isEmpty() ? RELEASE_DIR : Path.of(override)).toAbsolutePath().normalize();
    }

    /** Every {@code gwin_test_*} name {@link #HEADER} declares as {@code GLASS_WIN_EXPORT}, in its order, once each. */
    private static List<String> declaredHooks() {
        String header;
        try {
            header = Files.readString(HEADER, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + HEADER.toAbsolutePath(), e);
        }
        Set<String> names = new LinkedHashSet<>();
        Matcher matcher = HOOK_DECLARATION.matcher(header);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return List.copyOf(names);
    }
}
