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

/*
 * glass_win_test.cpp - the shim-only test hooks of glass_win_api.h that belong to no single owner: the
 * counters and logs with their switch, the reads of GlassApplication's published toolkit window and
 * thread that STALE and gwin_test_publication use, the park gate, the private-message send and queue
 * peek, the decoy windows, the IME composition driver, and for the toolkit thread's end the thread handles,
 * WM_QUIT, the WM_CREATE gate, go, the fiber sequence and the class log. The preference-sink hooks that need
 * the delegates, gwin_test_prefs_capture and gwin_test_prefs_invoke, are in the glass-win crate (ffi.rs), which
 * places its probes through the three glass_prefs_test_* functions below. The probes production code carries
 * (glass_win_test.h) read only the flags written here, and nothing here runs unless a test calls a gwin_test_*
 * export.
 *
 * Compiled only into the test build of glass.dll (GLASS_WIN_TEST_HOOKS, US-068): in the release build
 * this translation unit is empty.
 */

#ifdef GLASS_WIN_TEST_HOOKS

#include "common.h"

#include "glass_win_api.h"
#include "glass_win_test.h"

#include "GlassApplication.h"
#include "ViewContainer.h"
#include "GlassView.h"

EXTERN_C IMAGE_DOS_HEADER __ImageBase;

volatile LONG g_gwinTestObserving = 0;
volatile LONG g_gwinTestParkThread = 0;
volatile LONG g_gwinTestCreateGateThread = 0;
__declspec(thread) void* g_gwinTestImeState = NULL;

namespace {

/* The private message range of a window class: WM_USER .. 0x7FFF. */
const UINT kPrivateFirst = WM_USER;
const UINT kPrivateLast = 0x7FFF;

volatile LONG64 s_counters[GWIN_TEST_COUNTER_COUNT];

/*
 * Each fixed log has its own lock over its count and entries: a writer claims and fills a slot holding it
 * exclusive, a reset holds it exclusive, a snapshot holds it shared. Nothing is called while one is held.
 */
const LONG kEventCapacity = 64;
SRWLOCK s_eventLock = SRWLOCK_INIT;                 // s_eventCount and s_events
LONG s_eventCount = 0;
int32_t s_events[kEventCapacity];

const LONG kDelegateCallCapacity = 256;
SRWLOCK s_delegateCallLock = SRWLOCK_INIT;          // s_delegateCallCount and s_delegateCalls
LONG s_delegateCallCount = 0;
int32_t s_delegateCalls[kDelegateCallCapacity][5];

const LONG kClassNameCapacity = 32;
SRWLOCK s_classNameLock = SRWLOCK_INIT;             // s_classNameCount and s_classNames
LONG s_classNameCount = 0;
wchar_t s_classNames[kClassNameCapacity][GWIN_TEST_CLASS_NAME_CHARS];

/* The publication GlassApplication keeps: what STALE compares with and gwin_test_publication reports. */
HWND PublishedHwnd()
{
    return GlassApplication::GetToolkitHWND();
}

DWORD PublishedThreadId()
{
    return GlassApplication::GetMainThreadId();
}

/*
 * Appends one entry to a fixed log, with its lock held exclusive until the entry is written: the count always
 * advances, only the first `capacity` are kept.
 */
LONG ClaimLogSlot(LONG* count, LONG capacity)
{
    const LONG slot = (*count)++;
    return slot < capacity ? slot : -1;
}

/*
 * Copies min(total, capacity) entries of `width` int32 / int64 out of a log and returns its total, both read
 * with the log's lock held shared.
 */
template <typename T, typename U>
LONG CopyLog(SRWLOCK* lock, const LONG* count, const U* log, LONG kept, int32_t width, T* out, int32_t capacity)
{
    ::AcquireSRWLockShared(lock);
    const LONG total = *count;
    const LONG n = total < kept ? total : kept;
    for (LONG i = 0; i < n && i < capacity; ++i) {
        for (int32_t k = 0; k < width; ++k) {
            out[i * width + k] = (T) log[i * width + k];
        }
    }
    ::ReleaseSRWLockShared(lock);
    return total;
}

/* Empties a fixed log, with its lock held exclusive. */
void ResetLog(SRWLOCK* lock, LONG* count)
{
    ::AcquireSRWLockExclusive(lock);
    *count = 0;
    ::ReleaseSRWLockExclusive(lock);
}

bool BadBuffer(const void* out, int32_t capacity)
{
    return capacity < 0 || (out == NULL && capacity > 0);
}

} // namespace

void GwinTestCountSlow(int32_t which)
{
    if (which >= 0 && which < GWIN_TEST_COUNTER_COUNT) {
        ::InterlockedIncrement64(&s_counters[which]);
    }
}

void GwinTestCountCallSlow(int32_t which, HWND target)
{
    GwinTestCountSlow(which);
    if (target != PublishedHwnd()) {
        GwinTestCountSlow(GWIN_TEST_COUNTER_STALE);
    }
}

void GwinTestLogEventSlow(int32_t code)
{
    ::AcquireSRWLockExclusive(&s_eventLock);
    const LONG slot = ClaimLogSlot(&s_eventCount, kEventCapacity);
    if (slot >= 0) {
        s_events[slot] = code;
    }
    ::ReleaseSRWLockExclusive(&s_eventLock);
}

void GwinTestRecordDelegateCallSlow(int32_t which)
{
    const DWORD tid = ::GetCurrentThreadId();
    const int32_t onToolkit = tid == PublishedThreadId() ? 1 : 0;
    APTTYPE type;
    APTTYPEQUALIFIER qualifier;
    int32_t aptType = -1;
    int32_t aptQualifier = -1;
    if (SUCCEEDED(::CoGetApartmentType(&type, &qualifier))) {
        aptType = (int32_t) type;
        aptQualifier = (int32_t) qualifier;
    }
    ::AcquireSRWLockExclusive(&s_delegateCallLock);
    const LONG slot = ClaimLogSlot(&s_delegateCallCount, kDelegateCallCapacity);
    if (slot >= 0) {
        s_delegateCalls[slot][0] = which;
        s_delegateCalls[slot][1] = (int32_t) tid;
        s_delegateCalls[slot][2] = onToolkit;
        s_delegateCalls[slot][3] = aptType;
        s_delegateCalls[slot][4] = aptQualifier;
    }
    ::ReleaseSRWLockExclusive(&s_delegateCallLock);
}

/* Copied by hand: nothing is called while the log's lock is held. */
void GwinTestRecordClassNameSlow(const wchar_t* name)
{
    ::AcquireSRWLockExclusive(&s_classNameLock);
    const LONG slot = ClaimLogSlot(&s_classNameCount, kClassNameCapacity);
    if (slot >= 0) {
        int32_t i = 0;
        for (; i < GWIN_TEST_CLASS_NAME_CHARS - 1 && name[i] != L'\0'; ++i) {
            s_classNames[slot][i] = name[i];
        }
        s_classNames[slot][i] = L'\0';
    }
    ::ReleaseSRWLockExclusive(&s_classNameLock);
}

/*
 * The probes of glass_win_test.h for the glass-win crate's preferences (glass_win_prefs.h): first thing in each
 * sink, the teardown events, the two deferral counters.
 */
extern "C" {

void glass_prefs_test_record_delegate_call(int32_t which) noexcept
{
    GwinTestRecordDelegateCall(which);
}

void glass_prefs_test_log_event(int32_t code) noexcept
{
    GwinTestLogEvent(code);
}

void glass_prefs_test_count(int32_t which) noexcept
{
    GwinTestCount(which);
}

} // extern "C"

/*
 * ---- the park gate ----
 */
namespace {

enum ParkState { PARK_IDLE = 0, PARK_ARMED = 1, PARK_PARKED = 2 };

volatile LONG s_parkState = PARK_IDLE;
HANDLE s_parkedEvent = NULL;    // manual reset: a thread is parked
HANDLE s_releaseEvent = NULL;   // manual reset: let it go
INIT_ONCE s_parkInit = INIT_ONCE_STATIC_INIT;

/* Created by the arming thread, never at the gate. */
BOOL CALLBACK InitParkEvents(PINIT_ONCE, PVOID, PVOID*)
{
    s_parkedEvent = ::CreateEventW(NULL, TRUE, FALSE, NULL);
    s_releaseEvent = ::CreateEventW(NULL, TRUE, FALSE, NULL);
    return s_parkedEvent != NULL && s_releaseEvent != NULL;
}

bool ParkEventsReady()
{
    return ::InitOnceExecuteOnce(&s_parkInit, InitParkEvents, NULL, NULL) != FALSE;
}

/* The safety cap of a parked thread that nobody releases. */
const DWORD kParkCapMs = 120000;

/* Times a parked thread went on at the cap since the last arm, for gwin_test_go_and_release. */
volatile LONG s_parkSelfReleases = 0;

/* gwin_test_park_arm(0) and gwin_test_go_and_release. */
void DisarmPark()
{
    // Releases unconditionally: a thread that claimed the gate may not have stored PARK_PARKED yet.
    ::InterlockedExchange(&g_gwinTestParkThread, 0);
    ::InterlockedCompareExchange(&s_parkState, PARK_IDLE, PARK_ARMED);
    ::SetEvent(s_releaseEvent);
}

} // namespace

/*
 * Waits on a kernel event and calls nothing that could need the loader lock. The compare-exchange claims the
 * gate; a disarm that lands after the claim, also before PARK_PARKED is stored, has set the manual-reset
 * release event, which stays set until the next arm, so the wait below returns at once.
 */
void GwinTestParkSlow()
{
    const LONG me = (LONG) ::GetCurrentThreadId();
    if (::InterlockedCompareExchange(&g_gwinTestParkThread, 0, me) != me) {
        return;   // disarmed, or armed for another thread, since GwinTestParkPoint read the gate
    }
    ::InterlockedExchange(&s_parkState, PARK_PARKED);
    ::SetEvent(s_parkedEvent);
    if (::WaitForSingleObject(s_releaseEvent, kParkCapMs) == WAIT_TIMEOUT) {
        ::InterlockedIncrement(&s_parkSelfReleases);
    }
    ::ResetEvent(s_parkedEvent);
    ::InterlockedExchange(&s_parkState, PARK_IDLE);
}

/*
 * ---- the decoy windows ----
 */
namespace {

const UINT kDecoyHunt = WM_APP + 1;   // thread messages to the decoy thread, outside the private range
const UINT kDecoyStop = WM_APP + 2;

struct DecoyHunt {
    HWND target;
    int64_t maxCreations;
    int64_t created;
    int64_t sameSlot;
    int32_t result;
    HANDLE done;
};

SRWLOCK s_decoyLock = SRWLOCK_INIT;   // serializes start / hunt / stop
HANDLE s_decoyThread = NULL;
DWORD s_decoyThreadId = 0;
ATOM s_decoyClass = 0;

/* The decoy-message log has its own lock: the decoy thread cannot take s_decoyLock, which stop holds as it joins. */
const LONG kDecoyMessageCapacity = 256;
SRWLOCK s_decoyMessageLock = SRWLOCK_INIT;          // s_decoyMessageCount and s_decoyMessages
LONG s_decoyMessageCount = 0;
int64_t s_decoyMessages[kDecoyMessageCapacity][3];

LRESULT CALLBACK DecoyWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam)
{
    if (msg >= kPrivateFirst && msg <= kPrivateLast) {
        ::AcquireSRWLockExclusive(&s_decoyMessageLock);
        const LONG slot = ClaimLogSlot(&s_decoyMessageCount, kDecoyMessageCapacity);
        if (slot >= 0) {
            s_decoyMessages[slot][0] = (int64_t) (intptr_t) hwnd;
            s_decoyMessages[slot][1] = (int64_t) msg;
            s_decoyMessages[slot][2] = (int64_t) wParam;
        }
        ::ReleaseSRWLockExclusive(&s_decoyMessageLock);
        return 0;   // wParam is never dereferenced
    }
    return ::DefWindowProcW(hwnd, msg, wParam, lParam);
}

HWND CreateDecoy()
{
    return ::CreateWindowExW(0, MAKEINTATOM(s_decoyClass), L"", 0, 0, 0, 0, 0, HWND_MESSAGE, NULL,
                             reinterpret_cast<HINSTANCE>(&__ImageBase), NULL);
}

/* Decoys held to walk the free list down to the target's slot; well under the 10,000 USER objects a
 * process may own by default. */
const size_t kHoldCap = 5000;

/*
 * A HWND is a handle-table slot (low 16 bits) plus that slot's reuse count (high 16 bits), and a freed
 * slot is handed out again first. So: hold every decoy that lands in another slot, until one lands in
 * the target's; then destroy and re-create only that one, which advances its reuse count by one per
 * round, until the value is the target's or max_creations is spent. The held decoys are destroyed again
 * at the end; a decoy equal to the target is kept.
 */
void RunHunt(DecoyHunt* hunt, std::vector<HWND>& kept)
{
    const WORD slot = LOWORD((UINT_PTR) hunt->target);
    std::vector<HWND> held;
    hunt->result = 0;
    while (hunt->created < hunt->maxCreations) {
        HWND hwnd = CreateDecoy();
        if (hwnd == NULL) {
            break;
        }
        hunt->created += 1;
        if (hwnd == hunt->target) {
            kept.push_back(hwnd);
            hunt->result = 1;
            break;
        }
        if (LOWORD((UINT_PTR) hwnd) == slot) {
            hunt->sameSlot += 1;
            ::DestroyWindow(hwnd);
        } else if (held.size() < kHoldCap) {
            held.push_back(hwnd);
        } else {
            ::DestroyWindow(hwnd);
        }
    }
    for (size_t i = 0; i < held.size(); ++i) {
        ::DestroyWindow(held[i]);
    }
}

DWORD WINAPI DecoyThreadProc(LPVOID ready)
{
    std::vector<HWND> kept;
    MSG msg;
    ::PeekMessageW(&msg, NULL, 0, 0, PM_NOREMOVE);   // create this thread's queue before start returns
    ::SetEvent((HANDLE) ready);

    while (::GetMessageW(&msg, NULL, 0, 0) > 0) {
        if (msg.hwnd == NULL && msg.message == kDecoyHunt) {
            DecoyHunt* hunt = reinterpret_cast<DecoyHunt*>(msg.lParam);
            RunHunt(hunt, kept);
            ::SetEvent(hunt->done);
            continue;
        }
        if (msg.hwnd == NULL && msg.message == kDecoyStop) {
            break;
        }
        ::TranslateMessage(&msg);
        ::DispatchMessageW(&msg);
    }
    for (size_t i = 0; i < kept.size(); ++i) {
        ::DestroyWindow(kept[i]);
    }
    return 0;
}

bool DecoyRunning()
{
    return s_decoyThread != NULL;
}

} // namespace

/*
 * ---- gwin_test_ime_composition ----
 */
namespace {

/* The calling thread's state while gwin_test_ime_composition runs; g_gwinTestImeState points at it. */
struct ImeState {
    int32_t faultAt;          // the allocation attempt that throws; < 1 never
    int32_t attempts;
    int32_t faults;
    int32_t helperFailures;
    int32_t backstops;
};

/* The canned composition (glass_win_api.h, gwin_test_ime_composition). */
const wchar_t kResultStr[] = { L'X', L'Y' };
const DWORD kResultClause[] = { 0, 2 };
const wchar_t kCompStr[] = { L'a', L'b', L'c' };
const DWORD kCompClause[] = { 0, 1, 3 };
const BYTE kCompAttr[] = { ATTR_TARGET_CONVERTED, ATTR_INPUT, ATTR_INPUT };
const LONG kCursorPos = 1;

/* ImmGetCompositionStringW's contract for one block: the size in bytes for a size query, else a copy. */
LONG CopyCanned(const void* data, LONG size, LPVOID buf, DWORD len)
{
    if (buf == NULL || len == 0) {
        return size;
    }
    if (len < (DWORD) size) {
        return IMM_ERROR_GENERAL;
    }
    ::memcpy(buf, data, (size_t) size);
    return size;
}

/* ViewContainer::HandleViewInputMethodEvent is protected; this container lets the hook's procedure reach it. */
class TestImeContainer : public ViewContainer {
public:
    BOOL Route(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam)
    {
        return HandleViewInputMethodEvent(hwnd, msg, wParam, lParam);
    }
};

/* What the hook's own window procedure needs, reached through GWLP_USERDATA. */
struct ImeCall {
    TestImeContainer container;
    int32_t escaped;
};

/*
 * GlassWindow::WindowProc's IME arm, minus its IsEnabled() test. Production has nothing that catches
 * between WmImeComposition and user32; this procedure catches only at its own boundary, so an exception
 * that would have unwound into user32 is reported instead of being let in.
 */
LRESULT CALLBACK ImeTestWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam)
{
    if (msg == WM_IME_COMPOSITION) {
        ImeCall* call = reinterpret_cast<ImeCall*>(::GetWindowLongPtrW(hwnd, GWLP_USERDATA));
        if (call != NULL) {
            try {
                if (call->container.Route(hwnd, msg, wParam, lParam)) {
                    return 0;
                }
            } catch (...) {
                call->escaped = 1;
                return 0;
            }
        }
    }
    return ::DefWindowProcW(hwnd, msg, wParam, lParam);
}

ATOM ImeTestWindowClass()
{
    static const ATOM atom = []() -> ATOM {
        WNDCLASSEXW wc;
        ::ZeroMemory(&wc, sizeof(wc));
        wc.cbSize = sizeof(wc);
        wc.lpfnWndProc = ImeTestWndProc;
        wc.hInstance = reinterpret_cast<HINSTANCE>(&__ImageBase);
        wc.lpszClassName = L"GlassTestImeCompositionWindow";
        return ::RegisterClassExW(&wc);
    }();
    return atom;
}

/* SendMessageW, reporting a C++ exception that came back out of it - after it crossed user32. */
int32_t SendCompositionCatching(HWND hwnd, LPARAM lParam)
{
    try {
        ::SendMessageW(hwnd, WM_IME_COMPOSITION, 0, lParam);
        return 0;
    } catch (...) {
        return 1;
    }
}

} // namespace

LONG GwinTestImeCannedComposition(DWORD index, LPVOID buf, DWORD len)
{
    switch (index) {
        case GCS_RESULTSTR:    return CopyCanned(kResultStr, (LONG) sizeof(kResultStr), buf, len);
        case GCS_RESULTCLAUSE: return CopyCanned(kResultClause, (LONG) sizeof(kResultClause), buf, len);
        case GCS_COMPSTR:      return CopyCanned(kCompStr, (LONG) sizeof(kCompStr), buf, len);
        case GCS_COMPCLAUSE:   return CopyCanned(kCompClause, (LONG) sizeof(kCompClause), buf, len);
        case GCS_COMPATTR:     return CopyCanned(kCompAttr, (LONG) sizeof(kCompAttr), buf, len);
        case GCS_CURSORPOS:    return kCursorPos;
        default:               return 0;
    }
}

void GwinTestImeAllocPointSlow()
{
    ImeState* state = static_cast<ImeState*>(g_gwinTestImeState);
    state->attempts += 1;
    if (state->attempts == state->faultAt) {
        state->faults += 1;
        throw std::bad_alloc();
    }
}

void GwinTestImeHelperFailureSlow()
{
    static_cast<ImeState*>(g_gwinTestImeState)->helperFailures += 1;
}

void GwinTestImeBackstopSlow()
{
    static_cast<ImeState*>(g_gwinTestImeState)->backstops += 1;
}

/*
 * ---- the toolkit thread's end: the WM_CREATE gate, go, the fiber sequence ----
 */
namespace {

/*
 * Bounds of the waits these hooks accept: a child JVM is killed after 90 s, so a test reports instead. The
 * WM_CREATE gate's cap outlasts gwin_test_go_and_release's enter and hold waits.
 */
const int32_t kMaxThreadWaitMs = 30000;
const int32_t kMaxGoWaitMs = 30000;
const int32_t kMaxEnterMs = 10000;
const int32_t kMaxHoldMs = 5000;
const int32_t kMaxReleaseWaitMs = 15000;
const int32_t kMaxFiberStepMs = 15000;
const DWORD kCreateGateCapMs = 20000;
const DWORD kFiberPauseCapMs = 20000;

const SIZE_T kFiberStackBytes = 1024 * 1024;

HANDLE s_goEvent = NULL;                // auto reset: one go releases one gwin_test_go_wait
HANDLE s_createParkedEvent = NULL;      // manual reset: a thread is parked at the WM_CREATE gate
HANDLE s_createReleaseEvent = NULL;     // manual reset: let it go
HANDLE s_fiberStageEvent = NULL;        // auto reset: the fiber thread reached a new stage
HANDLE s_fiberResumeEvent = NULL;       // auto reset: end the pause it is at
INIT_ONCE s_endInit = INIT_ONCE_STATIC_INIT;

/* Created by the first hook that needs them, never at the gate or in a pause. */
BOOL CALLBACK InitEndEvents(PINIT_ONCE, PVOID, PVOID*)
{
    s_goEvent = ::CreateEventW(NULL, FALSE, FALSE, NULL);
    s_createParkedEvent = ::CreateEventW(NULL, TRUE, FALSE, NULL);
    s_createReleaseEvent = ::CreateEventW(NULL, TRUE, FALSE, NULL);
    s_fiberStageEvent = ::CreateEventW(NULL, FALSE, FALSE, NULL);
    s_fiberResumeEvent = ::CreateEventW(NULL, FALSE, FALSE, NULL);
    return s_goEvent != NULL && s_createParkedEvent != NULL && s_createReleaseEvent != NULL
            && s_fiberStageEvent != NULL && s_fiberResumeEvent != NULL;
}

bool EndEventsReady()
{
    return ::InitOnceExecuteOnce(&s_endInit, InitEndEvents, NULL, NULL) != FALSE;
}

bool InRange(int32_t value, int32_t max)
{
    return value >= 0 && value <= max;
}

/* A Win32 failure as a status: the last error, never 0, which would read as GWIN_OK. */
int32_t LastErrorStatus()
{
    const DWORD error = ::GetLastError();
    return error != 0 ? (int32_t) error : (int32_t) ERROR_GEN_FAILURE;
}

/* 1 when `handle` was signaled within `millis`, 0 when the wait timed out, -1 when it failed. */
int64_t WaitResult(HANDLE handle, DWORD millis)
{
    const DWORD result = ::WaitForSingleObject(handle, millis);
    if (result == WAIT_OBJECT_0) {
        return 1;
    }
    return result == WAIT_TIMEOUT ? 0 : -1;
}

int64_t ReadCounter(int32_t which)
{
    return ::InterlockedCompareExchange64(&s_counters[which], 0, 0);
}

volatile LONG s_goWaiters = 0;

enum CreateGateState { CREATE_IDLE = 0, CREATE_ARMED = 1, CREATE_PARKED = 2 };

volatile LONG s_createState = CREATE_IDLE;
volatile LONG s_createSelfReleases = 0;   // times a parked thread went on at the cap since the last arm

/* gwin_test_create_gate_arm(0) and gwin_test_go_and_release; also releases a thread that has claimed the gate. */
void DisarmCreateGate()
{
    ::InterlockedExchange(&g_gwinTestCreateGateThread, 0);
    ::InterlockedCompareExchange(&s_createState, CREATE_IDLE, CREATE_ARMED);
    ::SetEvent(s_createReleaseEvent);
}

enum FiberStage { FIBER_STARTED = 0, FIBER_DELETED = 1, FIBER_CONVERTED = 2, FIBER_RETURNING = 3 };

/* gwin_test_fiber_step's out9[1..7], in that order. */
enum FiberResult {
    FIBER_TO_FIBER = 0,
    FIBER_TO_FIBER_ERROR = 1,
    FIBER_CREATE = 2,
    FIBER_CREATE_ERROR = 3,
    FIBER_APP = 4,
    FIBER_TO_THREAD = 5,
    FIBER_TO_THREAD_ERROR = 6,
    FIBER_RESULT_COUNT = 7
};

HANDLE s_fiberThread = NULL;
volatile LONG s_fiberStage = FIBER_STARTED;
volatile LONG s_fiberEndedPause = 0;      // the last pause gwin_test_fiber_step ended
volatile LONG s_fiberSelfReleases = 0;
volatile LONG64 s_fiberResults[FIBER_RESULT_COUNT];

void SetFiberResult(int index, int64_t value)
{
    ::InterlockedExchange64(&s_fiberResults[index], value);
}

/* A step's outcome at `index` (1 succeeded, 0 failed) and its Win32 error at index + 1; reads the error first. */
void SetFiberStep(int index, bool succeeded)
{
    const DWORD error = succeeded ? 0 : ::GetLastError();
    SetFiberResult(index, succeeded ? 1 : 0);
    SetFiberResult(index + 1, (int64_t) error);
}

void AdvanceFiber(LONG stage)
{
    ::InterlockedExchange(&s_fiberStage, stage);
    ::SetEvent(s_fiberStageEvent);
}

/* A plain kernel wait, which dispatches nothing. */
void PauseFiber(LONG stage)
{
    AdvanceFiber(stage);
    if (::WaitForSingleObject(s_fiberResumeEvent, kFiberPauseCapMs) == WAIT_TIMEOUT) {
        ::InterlockedIncrement(&s_fiberSelfReleases);
    }
}

/* Never resumed after it switches back: the first fiber deletes it. */
VOID CALLBACK SecondFiberProc(LPVOID first)
{
    SetFiberResult(FIBER_APP, (int64_t) (intptr_t) gwin_app_create());
    ::SwitchToFiber(first);
}

DWORD WINAPI FiberThreadProc(LPVOID)
{
    LPVOID first = ::ConvertThreadToFiber(NULL);
    SetFiberStep(FIBER_TO_FIBER, first != NULL);
    if (first == NULL) {
        AdvanceFiber(FIBER_RETURNING);
        return 0;
    }
    LPVOID second = ::CreateFiber(kFiberStackBytes, SecondFiberProc, first);
    SetFiberStep(FIBER_CREATE, second != NULL);
    if (second == NULL) {
        AdvanceFiber(FIBER_RETURNING);
        return 0;
    }
    ::SwitchToFiber(second);
    ::DeleteFiber(second);
    PauseFiber(FIBER_DELETED);
    SetFiberStep(FIBER_TO_THREAD, ::ConvertFiberToThread() != FALSE);
    PauseFiber(FIBER_CONVERTED);
    AdvanceFiber(FIBER_RETURNING);
    return 0;
}

} // namespace

/*
 * The WM_CREATE gate, inside the exclusive side of the publication lock: it waits on a kernel event and calls
 * nothing that could need the loader lock. The claim and the unconditional release work as GwinTestParkSlow's.
 */
void GwinTestCreateGateSlow()
{
    const LONG me = (LONG) ::GetCurrentThreadId();
    if (::InterlockedCompareExchange(&g_gwinTestCreateGateThread, 0, me) != me) {
        return;   // disarmed, or armed for another thread, since GwinTestCreateGatePoint read the gate
    }
    ::InterlockedExchange(&s_createState, CREATE_PARKED);
    ::SetEvent(s_createParkedEvent);
    if (::WaitForSingleObject(s_createReleaseEvent, kCreateGateCapMs) == WAIT_TIMEOUT) {
        ::InterlockedIncrement(&s_createSelfReleases);
    }
    ::ResetEvent(s_createParkedEvent);
    ::InterlockedExchange(&s_createState, CREATE_IDLE);
}

extern "C" {

int32_t gwin_test_observe(int32_t on)
{
    ::InterlockedExchange(&g_gwinTestObserving, 0);
    if (on != 0) {
        for (int i = 0; i < GWIN_TEST_COUNTER_COUNT; ++i) {
            ::InterlockedExchange64(&s_counters[i], 0);
        }
        ResetLog(&s_eventLock, &s_eventCount);
        ResetLog(&s_delegateCallLock, &s_delegateCallCount);
        ResetLog(&s_classNameLock, &s_classNameCount);
        ::InterlockedExchange(&g_gwinTestObserving, 1);
    }
    return GWIN_OK;
}

int64_t gwin_test_counter(int32_t which)
{
    if (which < 0 || which >= GWIN_TEST_COUNTER_COUNT) {
        return -1;
    }
    return ::InterlockedCompareExchange64(&s_counters[which], 0, 0);
}

int32_t gwin_test_publication(int64_t* out2)
{
    if (out2 == NULL) {
        return GWIN_ERR_INVALID_ARG;
    }
    out2[0] = (int64_t) (intptr_t) PublishedHwnd();
    out2[1] = (int64_t) PublishedThreadId();
    return GWIN_OK;
}

int32_t gwin_test_event_log(int32_t* out, int32_t capacity)
{
    if (BadBuffer(out, capacity)) {
        return GWIN_ERR_INVALID_ARG;
    }
    const LONG total = CopyLog(&s_eventLock, &s_eventCount, s_events, kEventCapacity, 1, out, capacity);
    return (int32_t) total;
}

int32_t gwin_test_prefs_delegate_calls(int32_t* out5, int32_t capacity)
{
    if (BadBuffer(out5, capacity)) {
        return GWIN_ERR_INVALID_ARG;
    }
    const LONG total = CopyLog(&s_delegateCallLock, &s_delegateCallCount, &s_delegateCalls[0][0],
                               kDelegateCallCapacity, 5, out5, capacity);
    return (int32_t) total;
}

int32_t gwin_test_park_arm(int32_t on)
{
    if (!ParkEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    if (on != 0) {
        if (::InterlockedCompareExchange(&s_parkState, 0, 0) == PARK_PARKED) {
            return GWIN_ERR_INVALID_ARG;
        }
        ::ResetEvent(s_parkedEvent);
        ::ResetEvent(s_releaseEvent);
        ::InterlockedExchange(&s_parkSelfReleases, 0);
        ::InterlockedExchange(&s_parkState, PARK_ARMED);
        ::InterlockedExchange(&g_gwinTestParkThread, (LONG) ::GetCurrentThreadId());
    } else {
        DisarmPark();
    }
    return GWIN_OK;
}

int32_t gwin_test_park_wait(int32_t timeout_ms)
{
    if (!ParkEventsReady()) {
        return 0;
    }
    const DWORD wait = timeout_ms < 0 ? 0 : (DWORD) timeout_ms;
    return ::WaitForSingleObject(s_parkedEvent, wait) == WAIT_OBJECT_0 ? 1 : 0;
}

int32_t gwin_test_park_release(void)
{
    if (!ParkEventsReady() || ::InterlockedCompareExchange(&s_parkState, 0, 0) != PARK_PARKED) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::SetEvent(s_releaseEvent);
    return GWIN_OK;
}

int32_t gwin_test_send_action_notify(int64_t wparam)
{
    HWND hwnd = PublishedHwnd();
    if (hwnd == NULL) {
        return GWIN_ERR_NO_TOOLKIT;
    }
    ::SendMessageW(hwnd, WM_DO_ACTION_NOTIFY, (WPARAM) wparam, 0);
    return GWIN_OK;
}

int32_t gwin_test_peek_private_messages(int64_t* out3, int32_t capacity)
{
    if (BadBuffer(out3, capacity)) {
        return GWIN_ERR_INVALID_ARG;
    }
    int32_t found = 0;
    MSG msg;
    while (::PeekMessageW(&msg, NULL, kPrivateFirst, kPrivateLast, PM_REMOVE | PM_QS_POSTMESSAGE)) {
        if (found < capacity) {
            out3[found * 3 + 0] = (int64_t) (intptr_t) msg.hwnd;
            out3[found * 3 + 1] = (int64_t) msg.message;
            out3[found * 3 + 2] = (int64_t) msg.wParam;
        }
        found += 1;
    }
    return found;
}

int32_t gwin_test_decoy_start(void)
{
    ::AcquireSRWLockExclusive(&s_decoyLock);
    int32_t status = GWIN_OK;
    if (!DecoyRunning()) {
        if (s_decoyClass == 0) {
            WNDCLASSEXW wc;
            ::ZeroMemory(&wc, sizeof(wc));
            wc.cbSize = sizeof(wc);
            wc.lpfnWndProc = DecoyWndProc;
            wc.hInstance = reinterpret_cast<HINSTANCE>(&__ImageBase);
            wc.lpszClassName = L"GlassTestDecoyWindow";
            s_decoyClass = ::RegisterClassExW(&wc);
        }
        HANDLE ready = s_decoyClass != 0 ? ::CreateEventW(NULL, TRUE, FALSE, NULL) : NULL;
        if (ready == NULL) {
            status = (int32_t) ::GetLastError();
        } else {
            ResetLog(&s_decoyMessageLock, &s_decoyMessageCount);
            s_decoyThread = ::CreateThread(NULL, 0, DecoyThreadProc, ready, 0, &s_decoyThreadId);
            if (s_decoyThread == NULL) {
                status = (int32_t) ::GetLastError();
            } else {
                ::WaitForSingleObject(ready, INFINITE);
            }
            ::CloseHandle(ready);
        }
        if (status == GWIN_OK && !DecoyRunning()) {
            status = GWIN_ERR_INVALID_ARG;
        }
    }
    ::ReleaseSRWLockExclusive(&s_decoyLock);
    return status;
}

int32_t gwin_test_decoy_hunt(void* target, int64_t max_creations, int64_t* out2)
{
    if (out2 == NULL) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::AcquireSRWLockExclusive(&s_decoyLock);
    int32_t result = GWIN_ERR_INVALID_ARG;
    if (DecoyRunning()) {
        DecoyHunt hunt = { (HWND) target, max_creations, 0, 0, 0, ::CreateEventW(NULL, TRUE, FALSE, NULL) };
        if (hunt.done != NULL && ::PostThreadMessageW(s_decoyThreadId, kDecoyHunt, 0, (LPARAM) &hunt)) {
            ::WaitForSingleObject(hunt.done, INFINITE);
            out2[0] = hunt.created;
            out2[1] = hunt.sameSlot;
            result = hunt.result;
        }
        if (hunt.done != NULL) {
            ::CloseHandle(hunt.done);
        }
    }
    ::ReleaseSRWLockExclusive(&s_decoyLock);
    return result;
}

int32_t gwin_test_decoy_messages(int64_t* out3, int32_t capacity)
{
    if (BadBuffer(out3, capacity) || !DecoyRunning()) {
        return GWIN_ERR_INVALID_ARG;
    }
    const LONG total = CopyLog(&s_decoyMessageLock, &s_decoyMessageCount, &s_decoyMessages[0][0],
                               kDecoyMessageCapacity, 3, out3, capacity);
    return (int32_t) total;
}

int32_t gwin_test_decoy_stop(void)
{
    ::AcquireSRWLockExclusive(&s_decoyLock);
    if (DecoyRunning()) {
        ::PostThreadMessageW(s_decoyThreadId, kDecoyStop, 0, 0);
        ::WaitForSingleObject(s_decoyThread, INFINITE);
        ::CloseHandle(s_decoyThread);
        s_decoyThread = NULL;
        s_decoyThreadId = 0;
    }
    ::ReleaseSRWLockExclusive(&s_decoyLock);
    return GWIN_OK;
}

int32_t gwin_test_ime_composition(void* hwnd, int64_t view_id, int64_t lparam, int32_t fault_at, int32_t* out4)
{
    if (out4 == NULL) {
        return GWIN_ERR_INVALID_ARG;
    }

    ImeState state = { fault_at, 0, 0, 0, 0 };
    int32_t escaped = 0;

    if (hwnd != NULL) {
        g_gwinTestImeState = &state;
        escaped = SendCompositionCatching((HWND) hwnd, (LPARAM) lparam);
        g_gwinTestImeState = NULL;
    } else {
        const ATOM atom = ImeTestWindowClass();
        GlassView* view = new (std::nothrow) GlassView(view_id);
        if (atom == 0 || view == NULL) {
            delete view;
            return GWIN_ERR_INVALID_ARG;
        }
        ImeCall call;
        call.escaped = 0;
        call.container.SetGlassView(view);
        view->EnableInputMethodEvents(TRUE);

        HWND own = ::CreateWindowExW(0, MAKEINTATOM(atom), L"", WS_POPUP, 0, 0, 0, 0, NULL, NULL,
                                     reinterpret_cast<HINSTANCE>(&__ImageBase), NULL);
        if (own == NULL) {
            call.container.SetGlassView(NULL);
            delete view;
            return GWIN_ERR_INVALID_ARG;
        }
        ::SetWindowLongPtrW(own, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(&call));

        g_gwinTestImeState = &state;
        escaped = SendCompositionCatching(own, (LPARAM) lparam);
        g_gwinTestImeState = NULL;
        if (call.escaped != 0) {
            escaped = 1;
        }

        ::SetWindowLongPtrW(own, GWLP_USERDATA, 0);
        ::DestroyWindow(own);
        call.container.SetGlassView(NULL);
        delete view;
    }

    out4[0] = state.attempts;
    out4[1] = state.faults;
    out4[2] = state.helperFailures;
    out4[3] = state.backstops;
    return escaped;
}

int32_t gwin_test_thread_capture(int64_t* out2)
{
    if (out2 == NULL) {
        return GWIN_ERR_INVALID_ARG;
    }
    HANDLE self = NULL;
    if (!::DuplicateHandle(::GetCurrentProcess(), ::GetCurrentThread(), ::GetCurrentProcess(), &self, 0, FALSE,
                           DUPLICATE_SAME_ACCESS)) {
        return LastErrorStatus();
    }
    out2[0] = (int64_t) (intptr_t) self;
    out2[1] = (int64_t) ::GetCurrentThreadId();
    return GWIN_OK;
}

int32_t gwin_test_thread_wait(void* handle, int32_t timeout_ms)
{
    if (handle == NULL || !InRange(timeout_ms, kMaxThreadWaitMs)) {
        return GWIN_ERR_INVALID_ARG;
    }
    const int64_t result = WaitResult((HANDLE) handle, (DWORD) timeout_ms);
    return result < 0 ? GWIN_ERR_INVALID_ARG : (int32_t) result;
}

int32_t gwin_test_post_quit(void)
{
    const DWORD thread = PublishedThreadId();
    if (thread == 0) {
        return GWIN_ERR_NO_TOOLKIT;
    }
    if (!::PostThreadMessageW(thread, WM_QUIT, 0, 0)) {
        return LastErrorStatus();
    }
    return GWIN_OK;
}

int32_t gwin_test_create_gate_arm(int32_t on)
{
    if (!EndEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    if (on == 0) {
        const LONG selfReleases = ::InterlockedCompareExchange(&s_createSelfReleases, 0, 0);
        DisarmCreateGate();
        return (int32_t) selfReleases;
    }
    if (::InterlockedCompareExchange(&s_createState, 0, 0) == CREATE_PARKED) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::ResetEvent(s_createParkedEvent);
    ::ResetEvent(s_createReleaseEvent);
    ::InterlockedExchange(&s_createSelfReleases, 0);
    ::InterlockedExchange(&s_createState, CREATE_ARMED);
    ::InterlockedExchange(&g_gwinTestCreateGateThread, (LONG) ::GetCurrentThreadId());
    return GWIN_OK;
}

int32_t gwin_test_create_gate_wait(int32_t timeout_ms)
{
    if (!EndEventsReady()) {
        return 0;
    }
    const DWORD wait = timeout_ms < 0 ? 0 : (DWORD) timeout_ms;
    return ::WaitForSingleObject(s_createParkedEvent, wait) == WAIT_OBJECT_0 ? 1 : 0;
}

int32_t gwin_test_create_gate_release(void)
{
    if (!EndEventsReady() || ::InterlockedCompareExchange(&s_createState, 0, 0) != CREATE_PARKED) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::SetEvent(s_createReleaseEvent);
    return GWIN_OK;
}

int32_t gwin_test_go_wait(int32_t timeout_ms)
{
    if (!InRange(timeout_ms, kMaxGoWaitMs) || !EndEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::InterlockedIncrement(&s_goWaiters);
    const int64_t result = WaitResult(s_goEvent, (DWORD) timeout_ms);
    ::InterlockedDecrement(&s_goWaiters);
    return result < 0 ? GWIN_ERR_INVALID_ARG : (int32_t) result;
}

int32_t gwin_test_go_and_release(void* handle, int32_t gate, int32_t enter_ms, int32_t hold_ms,
                                 int32_t timeout_ms, int64_t* out10)
{
    if (handle == NULL || out10 == NULL || (gate != GWIN_TEST_GATE_PARK && gate != GWIN_TEST_GATE_CREATE)
            || !InRange(enter_ms, kMaxEnterMs) || !InRange(hold_ms, kMaxHoldMs)
            || !InRange(timeout_ms, kMaxReleaseWaitMs) || !EndEventsReady() || !ParkEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    HANDLE ending = (HANDLE) handle;

    const int64_t before = ReadCounter(GWIN_TEST_COUNTER_DLLMAIN_RETIRE);
    out10[0] = ::InterlockedCompareExchange(&s_goWaiters, 0, 0) > 0 ? 1 : 0;
    out10[1] = before;
    ::SetEvent(s_goEvent);

    const ULONGLONG enterStart = ::GetTickCount64();
    bool moved = ReadCounter(GWIN_TEST_COUNTER_DLLMAIN_RETIRE) != before;
    while (!moved && ::GetTickCount64() - enterStart < (ULONGLONG) enter_ms) {
        ::Sleep(1);
        moved = ReadCounter(GWIN_TEST_COUNTER_DLLMAIN_RETIRE) != before;
    }
    out10[2] = moved ? 1 : 0;
    out10[3] = (int64_t) (::GetTickCount64() - enterStart);

    out10[4] = WaitResult(ending, (DWORD) hold_ms);

    if (gate == GWIN_TEST_GATE_PARK) {
        out10[5] = ::InterlockedCompareExchange(&s_parkState, 0, 0) == PARK_PARKED ? 1 : 0;
        out10[6] = ::InterlockedCompareExchange(&s_parkSelfReleases, 0, 0);
        DisarmPark();
    } else {
        out10[5] = ::InterlockedCompareExchange(&s_createState, 0, 0) == CREATE_PARKED ? 1 : 0;
        out10[6] = ::InterlockedCompareExchange(&s_createSelfReleases, 0, 0);
        DisarmCreateGate();
    }

    const ULONGLONG releaseStart = ::GetTickCount64();
    out10[7] = WaitResult(ending, (DWORD) timeout_ms);
    out10[8] = (int64_t) (::GetTickCount64() - releaseStart);
    out10[9] = ReadCounter(GWIN_TEST_COUNTER_DLLMAIN_RETIRE);
    return GWIN_OK;
}

int32_t gwin_test_fiber_start(int64_t* out2)
{
    if (out2 == NULL || !EndEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    if (s_fiberThread != NULL && ::WaitForSingleObject(s_fiberThread, 0) != WAIT_OBJECT_0) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::InterlockedExchange(&s_fiberStage, FIBER_STARTED);
    ::InterlockedExchange(&s_fiberEndedPause, FIBER_STARTED);
    ::InterlockedExchange(&s_fiberSelfReleases, 0);
    for (int i = 0; i < FIBER_RESULT_COUNT; ++i) {
        const bool step = i == FIBER_TO_FIBER || i == FIBER_CREATE || i == FIBER_TO_THREAD;
        SetFiberResult(i, step ? -1 : 0);
    }
    ::ResetEvent(s_fiberStageEvent);
    ::ResetEvent(s_fiberResumeEvent);

    DWORD id = 0;
    HANDLE thread = ::CreateThread(NULL, 0, FiberThreadProc, NULL, 0, &id);
    if (thread == NULL) {
        return LastErrorStatus();
    }
    s_fiberThread = thread;
    out2[0] = (int64_t) (intptr_t) thread;
    out2[1] = (int64_t) id;
    return GWIN_OK;
}

int32_t gwin_test_fiber_step(int32_t stage, int32_t timeout_ms, int64_t* out9)
{
    if (out9 == NULL || stage < FIBER_DELETED || stage > FIBER_RETURNING || !InRange(timeout_ms, kMaxFiberStepMs)
            || s_fiberThread == NULL || !EndEventsReady()) {
        return GWIN_ERR_INVALID_ARG;
    }
    const ULONGLONG start = ::GetTickCount64();
    LONG now = ::InterlockedCompareExchange(&s_fiberStage, 0, 0);
    while (now < stage) {
        const bool atPause = now == FIBER_DELETED || now == FIBER_CONVERTED;
        if (atPause && ::InterlockedCompareExchange(&s_fiberEndedPause, 0, 0) < now) {
            ::InterlockedExchange(&s_fiberEndedPause, now);
            ::SetEvent(s_fiberResumeEvent);
        }
        const ULONGLONG waited = ::GetTickCount64() - start;
        if (waited >= (ULONGLONG) timeout_ms) {
            break;
        }
        ::WaitForSingleObject(s_fiberStageEvent, (DWORD) ((ULONGLONG) timeout_ms - waited));
        now = ::InterlockedCompareExchange(&s_fiberStage, 0, 0);
    }
    out9[0] = now;
    for (int i = 0; i < FIBER_RESULT_COUNT; ++i) {
        out9[1 + i] = ::InterlockedCompareExchange64(&s_fiberResults[i], 0, 0);
    }
    out9[8] = ::InterlockedCompareExchange(&s_fiberSelfReleases, 0, 0);
    return now >= stage ? 1 : 0;
}

int32_t gwin_test_class_log(uint16_t* names, int32_t* registered, int32_t capacity)
{
    if (BadBuffer(names, capacity) || BadBuffer(registered, capacity)) {
        return GWIN_ERR_INVALID_ARG;
    }
    ::AcquireSRWLockShared(&s_classNameLock);
    const LONG total = s_classNameCount;
    const LONG kept = total < kClassNameCapacity ? total : kClassNameCapacity;
    const LONG n = kept < capacity ? kept : capacity;
    for (LONG i = 0; i < n; ++i) {
        for (int32_t k = 0; k < GWIN_TEST_CLASS_NAME_CHARS; ++k) {
            names[i * GWIN_TEST_CLASS_NAME_CHARS + k] = (uint16_t) s_classNames[i][k];
        }
    }
    ::ReleaseSRWLockShared(&s_classNameLock);

    HINSTANCE module = ::GetModuleHandleW(NULL);
    for (LONG i = 0; i < n; ++i) {
        WNDCLASSEXW info;
        ::ZeroMemory(&info, sizeof(info));
        info.cbSize = sizeof(info);
        const wchar_t* name = reinterpret_cast<const wchar_t*>(names + i * GWIN_TEST_CLASS_NAME_CHARS);
        registered[i] = ::GetClassInfoExW(module, name, &info) ? 1 : 0;
    }
    return (int32_t) total;
}

} // extern "C"

#endif /* GLASS_WIN_TEST_HOOKS */
