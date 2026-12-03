/*
 * Copyright (c) 2011, 2026, Oracle and/or its affiliates. All rights reserved.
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

#include "common.h"

#include "GlassApplication.h"
#include "GlassClipboard.h"
#include "GlassScreen.h"
#include "GlassWindow.h"
#include "glass_win_test.h"


/**********************************
 * GlassApplication
 **********************************/

static LPCTSTR szGlassToolkitWindow = TEXT("GlassToolkitWindowClass");

GlassApplication *GlassApplication::pInstance = NULL;
bool GlassApplication::sm_shouldLeaveNestedLoop = false;

std::atomic<HWND> GlassApplication::sm_toolkitHwnd(NULL);
std::atomic<DWORD> GlassApplication::sm_toolkitThreadId(0);
SRWLOCK GlassApplication::sm_publicationLock = SRWLOCK_INIT;

/*
 * The pending list of ExecAction's cross-thread path. A caller on another thread builds a record on its
 * own stack and links it here, inside the shared side of the publication lock, before it sends
 * WM_DO_ACTION_NOTIFY naming it; the record names the toolkit window it was sent to. That window's procedure
 * unlinks the record it is handed and runs it. RetirePublication, inside the exclusive side, detaches whatever
 * is left when it retires the publication, or only the records of the window being destroyed when that window
 * is no longer the published one - a toolkit a second gwin_app_create displaced - and completes them after the
 * release. Neither touches a record after SetEvent: the caller's frame may be gone by then. s_pendingLock
 * guards this list and the posted list below and nothing else, is held around one list operation, is taken
 * after the publication lock when both are held, and is never held across a call out of this library.
 */
namespace {

enum PendingState { PENDING_QUEUED = 0, PENDING_DONE = 1, PENDING_NOT_RUN = 2 };

struct PendingAction {
    Action *action;
    HWND target;           // the toolkit window its WM_DO_ACTION_NOTIFY was sent to
    HANDLE done;           // manual reset, set exactly once
    volatile LONG state;   // PendingState, written before done is set
    PendingAction *next;
};

SRWLOCK s_pendingLock = SRWLOCK_INIT;
PendingAction *s_pendingHead = NULL;

/*
 * The posted list of GlassApplication::ExecActionLater, through the links of Action: every heap action whose
 * WM_DO_ACTION_LATER was posted and that nobody has taken yet, oldest first. An action is linked inside the
 * shared side of the publication lock, before its PostMessage, and leaves the list when the WM_DO_ACTION_LATER
 * arm of its window takes it, when its refused post takes it back, or when RetirePublication detaches it with
 * its window. A message removed from the queue without a dispatch leaves its action listed until then.
 * Posted messages are retrieved in order, so the arm finds its action at the oldest end and a refused post at
 * the newest; a queue at its quota of posted messages does not make either walk the list.
 */
Action *s_postedOldest = NULL;
Action *s_postedNewest = NULL;

/*
 * The toolkit window this thread created last, until that window is destroyed: written only by the WM_CREATE
 * arm of a toolkit window and the WM_NCDESTROY arm of the window it names (GlassApplication::ThreadHasToolkitWindow).
 */
__declspec(thread) HWND s_threadToolkitWindow = NULL;

/*
 * The innermost SendMessage(WM_DO_ACTION) of this thread's GlassApplication::ExecAction that has not returned,
 * NULL when none: the action it carries and whether the WM_DO_ACTION arm has taken it. Only ActionSendScope
 * writes the pointer, so a nested ExecAction gets its own and the outer one is back when it returns; DllMain
 * never reads it.
 */
struct ActionSend {
    Action *action;
    bool taken;
};

__declspec(thread) ActionSend *s_threadActionSend = NULL;

/*
 * The Glass pumps of this thread on its stack - gwin_run_loop's and EnterNestedEventLoop's, each counted by a
 * GlassApplication::PumpScope - and the id of this thread's running loop wake timer, 0 when none (the
 * WM_NCDESTROY arm sets it). Both are read and written only on their own thread; DllMain reads neither.
 */
__declspec(thread) int s_threadGlassPumps = 0;
__declspec(thread) UINT_PTR s_threadLoopWakeTimer = 0;

void LinkPending(PendingAction *record)
{
    ::AcquireSRWLockExclusive(&s_pendingLock);
    record->next = s_pendingHead;
    s_pendingHead = record;
    ::ReleaseSRWLockExclusive(&s_pendingLock);
}

/*
 * Unlinks `candidate` when it is in the list with `target` as its window. Only records in the list are read, so
 * an unknown value is never dereferenced, and a window never takes a record queued for another window that
 * happens to sit at the same stack address.
 */
bool UnlinkPending(const void *candidate, HWND target)
{
    bool found = false;
    ::AcquireSRWLockExclusive(&s_pendingLock);
    for (PendingAction **link = &s_pendingHead; *link != NULL; link = &(*link)->next) {
        if (*link == candidate && (*link)->target == target) {
            *link = (*link)->next;
            found = true;
            break;
        }
    }
    ::ReleaseSRWLockExclusive(&s_pendingLock);
    return found;
}

PendingAction *DetachAllPending()
{
    ::AcquireSRWLockExclusive(&s_pendingLock);
    PendingAction *head = s_pendingHead;
    s_pendingHead = NULL;
    ::ReleaseSRWLockExclusive(&s_pendingLock);
    return head;
}

/* Unlinks every record whose target is `target` and returns them as one chain; the caller completes them. */
PendingAction *DetachPendingFor(HWND target)
{
    PendingAction *detached = NULL;
    ::AcquireSRWLockExclusive(&s_pendingLock);
    PendingAction **link = &s_pendingHead;
    while (*link != NULL) {
        PendingAction *record = *link;
        if (record->target == target) {
            *link = record->next;
            record->next = detached;
            detached = record;
        } else {
            link = &record->next;
        }
    }
    ::ReleaseSRWLockExclusive(&s_pendingLock);
    return detached;
}

/* Marks an unlinked record and releases its caller; the record is not touched afterwards. */
void CompletePending(PendingAction *record, LONG state)
{
    HANDLE done = record->done;
    ::InterlockedExchange(&record->state, state);
    ::SetEvent(done);
}

/*
 * Completes an unlinked record when it goes out of scope, with `state`: PENDING_NOT_RUN unless it was set to
 * PENDING_DONE after Do() returned, so a Do() that leaves by an exception still releases its caller.
 */
struct PendingCompletion {
    PendingAction *record;
    LONG state;
    ~PendingCompletion() { CompletePending(record, state); }
};

void LinkPosted(Action *action, HWND target)
{
    ::AcquireSRWLockExclusive(&s_pendingLock);
    action->m_postedTarget = target;
    action->m_postedOlder = s_postedNewest;
    action->m_postedNewer = NULL;
    if (s_postedNewest != NULL) {
        s_postedNewest->m_postedNewer = action;
    } else {
        s_postedOldest = action;
    }
    s_postedNewest = action;
    ::ReleaseSRWLockExclusive(&s_pendingLock);
}

/* Takes `node`, which is in the posted list, out of it. Caller holds s_pendingLock. */
void RemovePostedNode(Action *node)
{
    if (node->m_postedOlder != NULL) {
        node->m_postedOlder->m_postedNewer = node->m_postedNewer;
    } else {
        s_postedOldest = node->m_postedNewer;
    }
    if (node->m_postedNewer != NULL) {
        node->m_postedNewer->m_postedOlder = node->m_postedOlder;
    } else {
        s_postedNewest = node->m_postedOlder;
    }
    node->m_postedTarget = NULL;
    node->m_postedOlder = NULL;
    node->m_postedNewer = NULL;
    GwinTestCount(GWIN_TEST_COUNTER_POSTED_UNLINK);
}

/*
 * Unlinks `candidate` when it is in the posted list with `target` as its window, looking from the newest end when
 * `fromNewest` is true, else from the oldest. Only the list's own nodes are read and compared, so an unknown value
 * is never dereferenced, and a window never takes an action posted to another window. The caller then owns the
 * action.
 */
bool UnlinkPosted(const void *candidate, HWND target, bool fromNewest)
{
    bool found = false;
    ::AcquireSRWLockExclusive(&s_pendingLock);
    Action *node = fromNewest ? s_postedNewest : s_postedOldest;
    while (node != NULL) {
        if (node == candidate && node->m_postedTarget == target) {
            RemovePostedNode(node);
            found = true;
            break;
        }
        node = fromNewest ? node->m_postedOlder : node->m_postedNewer;
    }
    ::ReleaseSRWLockExclusive(&s_pendingLock);
    return found;
}

/*
 * Unlinks every action posted to `target` and returns them as one chain through m_postedNewer, which the caller
 * owns.
 */
Action *DetachPostedFor(HWND target)
{
    Action *detached = NULL;
    ::AcquireSRWLockExclusive(&s_pendingLock);
    Action *node = s_postedOldest;
    while (node != NULL) {
        Action *newer = node->m_postedNewer;
        if (node->m_postedTarget == target) {
            RemovePostedNode(node);
            node->m_postedNewer = detached;
            detached = node;
        }
        node = newer;
    }
    ::ReleaseSRWLockExclusive(&s_pendingLock);
    return detached;
}

/*
 * Names the send of one ExecAction as this thread's innermost (s_threadActionSend) for as long as it is in scope,
 * and puts back the one it replaced when it goes out of scope, also when Do() leaves by an exception.
 */
class ActionSendScope {
public:
    explicit ActionSendScope(Action *action) : m_outer(s_threadActionSend)
    {
        m_send.action = action;
        m_send.taken = false;
        s_threadActionSend = &m_send;
    }

    ~ActionSendScope()
    {
        s_threadActionSend = m_outer;
    }

    bool Taken() const { return m_send.taken; }

private:
    ActionSendScope(const ActionSendScope&);
    ActionSendScope& operator=(const ActionSendScope&);

    ActionSend m_send;
    ActionSend *const m_outer;
};

/*
 * The caller's wait: until `done` is set, still handling the messages other threads send to this one, as
 * SendMessage does while it waits.
 */
void WaitHandlingSentMessages(HANDLE done)
{
    for (;;) {
        const DWORD r = ::MsgWaitForMultipleObjectsEx(1, &done, INFINITE, QS_SENDMESSAGE, MWMO_INPUTAVAILABLE);
        if (r == WAIT_OBJECT_0) {
            return;
        }
        if (r == WAIT_OBJECT_0 + 1) {
            MSG msg;
            ::PeekMessageW(&msg, NULL, 0, 0, PM_NOREMOVE | PM_QS_SENDMESSAGE);   // dispatches sent messages
            continue;
        }
        // The wait failed. The action may send to a window of this thread, so keep handling sent messages while
        // polling `done` (sleeping when the poll fails too), and never leave early: the record stays linked or
        // running until `done` is set.
        const DWORD pollMillis = 10;
        const DWORD polled = ::WaitForSingleObject(done, pollMillis);
        if (polled == WAIT_OBJECT_0) {
            return;
        }
        if (polled == WAIT_FAILED) {
            ::Sleep(pollMillis);
        }
        MSG msg;
        ::PeekMessageW(&msg, NULL, 0, 0, PM_NOREMOVE | PM_QS_SENDMESSAGE);
    }
}

/* The preferences timer of GlassApplication::ArmPreferencesTimer: the only timer set on the toolkit window. */
const UINT_PTR IDT_PREFERENCES_WAKE = 1;

/*
 * Arms the one-shot preferences timer on hWnd, the toolkit window; arming it again before it fires replaces it.
 * Toolkit thread only.
 */
void SetPreferencesTimer(HWND hWnd)
{
    if (::SetTimer(hWnd, IDT_PREFERENCES_WAKE, USER_TIMER_MINIMUM, NULL) != 0) {
        GwinTestCount(GWIN_TEST_COUNTER_PREFS_WAKE_TIMER);
    }
}

/*
 * The procedure of the loop wake timer, the thread timer the toolkit window's WM_NCDESTROY arm sets. Any pump of
 * the thread may dispatch it - a Glass pump, a modal loop of the system, an embedder's - so it reads the
 * thread-locals and at most cancels the timer: no Java, no lock, no instance, no allocation.
 * One WM_TIMER wakes one retrieval, and while a Glass pump of this thread is on the stack the retrieval below the
 * one that dispatched this may be that pump's GetMessage, so the timer is left running and comes due again one
 * period later; the PumpScope of the outermost Glass pump cancels it when that pump ends. With no Glass pump on
 * the stack (an embedder's pump: it retrieves the WM_TIMER once), or once the thread has a toolkit window again,
 * which its pumps follow instead, it is cancelled here.
 */
VOID CALLBACK CancelLoopWakeTimerUnlessAPumpWaits(HWND, UINT, UINT_PTR idEvent, DWORD)
{
    if (s_threadGlassPumps != 0 && s_threadToolkitWindow == NULL) {
        return;
    }
    ::KillTimer(NULL, idEvent);
    if (idEvent == s_threadLoopWakeTimer) {
        s_threadLoopWakeTimer = 0;
    }
}

} // namespace

/*
 * gwin_app_create's constructor (glass_win_api.h, ABI 5): the four statements of the former JNI
 * constructor GlassApplication(jobject), with the same WinRT activation, now glass_prefs_create of the glass-win
 * crate in m_platformSupport's initialisation.
 */
GlassApplication::GlassApplication() : BaseWnd(), m_platformSupport()
{
    m_clipboardId = 0;
    m_hNextClipboardView = NULL;
    m_mainThreadId = ::GetCurrentThreadId();

    Create(NULL, 0, 0, 400, 300, TEXT(""), 0, 0, NULL);
}

GlassApplication::~GlassApplication()
{
}

LPCTSTR GlassApplication::GetWindowClassNameSuffix()
{
    return szGlassToolkitWindow;
}

LRESULT GlassApplication::WindowProc(UINT msg, WPARAM wParam, LPARAM lParam)
{
    switch (msg) {
        case WM_DO_ACTION:
            // ExecAction on this thread. Only the action of this thread's innermost send in flight is run, and
            // only once: it is marked taken before Do(). Any other WPARAM - a message another thread or process
            // sent - is ignored and never dereferenced.
            {
                ActionSend *send = s_threadActionSend;
                if (wParam != 0 && send != NULL && !send->taken && (WPARAM)send->action == wParam) {
                    send->taken = true;
                    send->action->Do();
                }
            }
            return 0;
        case WM_DO_ACTION_LATER:
            // ExecActionLater. Only an action found in the posted list for this window is run; any other WPARAM
            // is ignored and never dereferenced. It is unlinked first, so this arm owns it: the rundown can no
            // longer delete it under its Do().
            if (UnlinkPosted((const void *)wParam, GetHWND(), false)) {
                Action *action = (Action *)wParam;
                action->Do();
                delete action;
                GwinTestCount(GWIN_TEST_COUNTER_ACTION_FREE);
                // A posted message, so whichever pump dispatched it - also one that is not ours - is
                // where the WM_PREFERENCES_CHANGED arm would run: deliver what a sink kept. Not for an ignored
                // message, which may be a sent one.
                glass_prefs_run_deferred();
            }
            return 0;
        case WM_DO_ACTION_NOTIFY:
            // ExecAction from another thread. Only a record found in the pending list is run; any other
            // WPARAM is ignored and never dereferenced. Do() runs with no lock held. The record is unlinked
            // first, so the rundown can no longer release its caller and only this arm can: `completion` does
            // when Do() returns and also when it leaves by an exception, which keeps propagating (the caller
            // then answers that the action did not run).
            if (UnlinkPending((const void *)wParam, GetHWND())) {
                PendingAction *record = (PendingAction *)wParam;
                PendingCompletion completion = { record, PENDING_NOT_RUN };
                record->action->Do();
                completion.state = PENDING_DONE;
            }
            return 0;
        case WM_CREATE:
            // Published under the exclusive side (the contract at sm_publicationLock), so a thread end that
            // compares its id under the guard finds either the earlier publication whole or this one whole. The
            // value replaced is NULL or, when gwin_app_create is called again, the toolkit window of the earlier
            // instance, whose WM_NCDESTROY has not run.
            // Preference types a sink kept under an earlier toolkit window are dropped before this one is
            // published (post_preferences_changed in the glass-win crate's prefs.rs).
            glass_prefs_discard_deferred();
            ::AcquireSRWLockExclusive(&sm_publicationLock);
            pInstance = this;
            sm_toolkitHwnd.store(GetHWND());
            GwinTestCreateGatePoint();
            sm_toolkitThreadId.store(m_mainThreadId);
            ::ReleaseSRWLockExclusive(&sm_publicationLock);
            s_threadToolkitWindow = GetHWND();
            STRACE(_T("GlassApplication: created."));
            break;
        case WM_DESTROY:
            //Alarm clipboard dispose if any.
            //Please, use RegisterClipboardViewerId(0) instead of UnregisterClipboardViewer.
            RegisterClipboardViewerId(0);
            return 0;
        case WM_NCDESTROY:
            // The handle still names this window while its procedure handles this message, so it cannot
            // go to another window before RetirePublication's exclusive section has ended. Every guarded post
            // or send that loaded it has finished by then and, when it is retired, every later one loads NULL.
            // A publication that still names this window is retired, with the preference types a sink kept for it
            // and every cross-thread call still queued; one that names a window created since is left alone, and
            // only the calls queued for this window are released. Either way the actions posted to this window
            // and not yet taken are deleted: the destroy discards their messages. None of these actions will run.
            // The loops of this thread end with this window (ThreadHasToolkitWindow). A window destroyed inside a
            // sent message leaves GetMessage waiting for a posted one, possibly in several Glass pumps nested on
            // this thread's stack, so the loop wake timer wakes them: its WM_TIMER is generated once nothing else
            // is queued, and while the thread has no toolkit window it keeps coming every period until the outermost
            // Glass pump has ended, whose PumpScope cancels it; with no Glass pump on the stack its procedure cancels
            // it at its first WM_TIMER (CancelLoopWakeTimerUnlessAPumpWaits). One running timer serves every pump, so
            // none is set while one runs. Not a posted message: a post is refused while the queue is at its quota, and
            // when messages posted to this window fill it, the destroy discards them and GetMessage waits on an empty
            // queue. A failed SetTimer keeps no id and leaves the loops to end at their next message. A window this
            // thread created since owns the loops instead, and nothing is cleared or set for this one.
            // This object is deleted in BaseWnd::StaticWindowProc.
            RetirePublication(GetHWND(), 0);
            if (s_threadToolkitWindow == GetHWND()) {
                s_threadToolkitWindow = NULL;
                if (s_threadLoopWakeTimer == 0) {
                    s_threadLoopWakeTimer = ::SetTimer(NULL, 0, USER_TIMER_MINIMUM,
                                                       CancelLoopWakeTimerUnlessAPumpWaits);
                }
            }
            STRACE(_T("GlassApplication: destroyed."));
            return 0;
        case WM_CHANGECBCHAIN:
            if ((HWND)wParam == m_hNextClipboardView) {
                m_hNextClipboardView = (HWND)lParam;
            } else if (NULL != m_hNextClipboardView) {
                ::SendMessage(m_hNextClipboardView, WM_CHANGECBCHAIN, wParam, lParam);
            }
            break;
        case WM_DRAWCLIPBOARD:
            {
                // The slot fires only for a peer that registered through gwin_clipboard_register_viewer.
                const GwinClipboardCallbacks* cb = GlassClipboardCallbacks();
                if (cb != NULL && 0 != m_clipboardId) {
                    cb->content_changed(m_clipboardId);
                }
            }
            if (NULL != m_hNextClipboardView) {
                ::SendMessage(m_hNextClipboardView, WM_DRAWCLIPBOARD, wParam, lParam);
            }
            break;
        case WM_SETTINGCHANGE:
            if (glass_prefs_setting_changed((uintptr_t)wParam, (intptr_t)lParam) != 0) {
                return 0;
            }

            if ((UINT)wParam != SPI_SETWORKAREA) {
                break;
            }
            // Fall through
        case WM_DISPLAYCHANGE:
            GlassScreen::HandleDisplayChange();
            break;
        case WM_PREFERENCES_CHANGED:
            // A WinRT sink posted from its own thread (post_preferences_changed in prefs.rs); handled
            // here like the arms below, so preferences_changed only ever runs on this thread. wParam 0 is
            // the wake that follows a failed post: it delivers the types the sink kept instead, and answers
            // what DefWindowProc answers for it without touching this instance afterwards.
            {
                const int types = (int)wParam & GWIN_PT_ALL;
                if (types == 0) {
                    glass_prefs_run_deferred();
                    return 0;
                }
                if (glass_prefs_update(types) != 0) {
                    return 0;
                }
            }
            break;
        case WM_PREFERENCES_ARM_TIMER:
            // Sent by ArmPreferencesTimer from another thread, so handled inside whatever message retrieval this
            // thread is in - also a SendMessage it waits in - where no kept type is delivered: a listener may end
            // the toolkit. It only arms the timer; the WM_TIMER a pump retrieves and dispatches delivers.
            SetPreferencesTimer(GetHWND());
            return 0;
        case WM_TIMER:
            // The one-shot preferences timer. WM_TIMER is retrieved only when no posted message is pending, so
            // it comes after the backlog that refused the wake, dispatched by whichever pump retrieved it:
            // deliver what a sink kept, as the wake arm does, without touching this instance afterwards.
            if (wParam == IDT_PREFERENCES_WAKE) {
                ::KillTimer(GetHWND(), IDT_PREFERENCES_WAKE);
                glass_prefs_run_deferred();
                return 0;
            }
            break;
        case WM_THEMECHANGED:
        case WM_SYSCOLORCHANGE:
        case WM_DWMCOLORIZATIONCOLORCHANGED:
            if (glass_prefs_update(GWIN_PT_SYSTEM_COLORS | GWIN_PT_UI_SETTINGS) != 0) {
                return 0;
            }
            break;
    }
    return ::DefWindowProc(GetHWND(), msg, wParam, lParam);
}

/*
 * The "alarm dispose" of whatever clipboard peer is registered: GwinClipboardCallbacks.dispose_peer
 * (glass_win_api.h) runs the peer's dispose body, which calls UnregisterClipboardViewer; if it did not (no
 * table, no-op slot, unknown id) the viewer is unregistered here so a re-registration never enters
 * the chain twice.
 */
void GlassApplication::DisposeRegisteredClipboard()
{
    if (0 != m_clipboardId) {
        const GwinClipboardCallbacks* cb = GlassClipboardCallbacks();
        if (cb != NULL) {
            cb->dispose_peer(m_clipboardId);
        }
        if (0 != m_clipboardId) {
            UnregisterClipboardViewer();
        }
    }
}

void GlassApplication::RegisterClipboardViewerId(int64_t clipboardId)
{
    DisposeRegisteredClipboard();
    if (0 != clipboardId) {
        m_clipboardId = clipboardId;
        m_hNextClipboardView = ::SetClipboardViewer(GetHWND()) ;
        STRACE(_T("RegisterClipboardViewerId"));
    }
}

/* static */
void GlassApplication::UnregisterClipboardViewer()
{
    if (NULL != m_hNextClipboardView) {
        ::ChangeClipboardChain(GetHWND(), m_hNextClipboardView);
        m_hNextClipboardView = NULL;
        STRACE(_T("UnregisterClipboardViewer"));
    }
    m_clipboardId = 0;
}

/* static */
bool GlassApplication::ExecAction(Action *action)
{
    const DWORD toolkitThread = sm_toolkitThreadId.load();
    if (toolkitThread == 0 || toolkitThread != ::GetCurrentThreadId()) {
        return ExecActionFromOtherThread(action);
    }

    // The toolkit thread, the only one that retires the publication naming it (its WM_NCDESTROY, its end):
    // nothing else retires it (a second gwin_app_create can still replace it; see RetirePublication). No guard
    // either - the action may end the toolkit, and WM_NCDESTROY would wait for a lock this thread holds.
    // SendMessage calls the window procedure inline, as it always did.
    if (pInstance == NULL) {
        return false;
    }
    HWND hWnd = pInstance->GetHWND();
    ActionSendScope send(action);
    GwinTestCountCall(GWIN_TEST_COUNTER_SEND, hWnd);
    ::SendMessage(hWnd, WM_DO_ACTION, (WPARAM)action, (LPARAM)0);
    return send.Taken();
}

/*
 * static
 *
 * ExecAction from any thread but the toolkit thread. A guard held across a cross-thread SendMessage would
 * deadlock - a toolkit thread waiting on the exclusive side handles no sent message, and the action itself
 * may end the toolkit - so the call is queued under the guard and waited for outside it:
 * SendNotifyMessage from another thread hands the message to the window procedure and returns at once,
 * and the toolkit thread handles it where it handled the SendMessage of before, ahead of posted messages.
 * Returns true when the action ran.
 */
bool GlassApplication::ExecActionFromOtherThread(Action *action)
{
    PendingAction record;
    record.action = action;
    record.target = NULL;
    record.state = PENDING_QUEUED;
    record.next = NULL;
    record.done = ::CreateEventW(NULL, TRUE, FALSE, NULL);
    if (record.done == NULL) {
        return false;   // nothing was queued
    }

    bool queued = false;
    ::AcquireSRWLockShared(&sm_publicationLock);
    HWND hWnd = sm_toolkitHwnd.load();
    if (hWnd != NULL) {
        record.target = hWnd;
        LinkPending(&record);
        GwinTestCountCall(GWIN_TEST_COUNTER_NOTIFY, hWnd);
        if (::SendNotifyMessage(hWnd, WM_DO_ACTION_NOTIFY, (WPARAM)&record, (LPARAM)0)) {
            queued = true;
            GwinTestCount(GWIN_TEST_COUNTER_ACTION_QUEUED);
        } else {
            UnlinkPending(&record, hWnd);   // still inside the section, so the rundown never sees it
        }
    }
    ::ReleaseSRWLockShared(&sm_publicationLock);

    bool ran = false;
    if (queued) {
        WaitHandlingSentMessages(record.done);
        ran = record.state == PENDING_DONE;
    }
    ::CloseHandle(record.done);
    return ran;
}

/*
 * static
 *
 * The list is detached inside the exclusive section: once the publication is clear no record can be linked
 * for this toolkit, and a rundown of the shared list after the release could refuse a record linked for a
 * toolkit published since. An unmatched window retirement detaches the records of that window in the same
 * section: its handle still names it during its WM_NCDESTROY, and no record can be linked for it any more,
 * because a sender loads the published HWND inside the shared side and this window is no longer published.
 * Every detached record has its message queued but not yet handled; a running record is not in the list, and
 * the WM_DO_ACTION_NOTIFY arm releases its caller when Do() returns or leaves by an exception.
 * The posted actions are detached per window, in the same section for the same reason: DestroyWindow discards the
 * messages posted to the window it destroys, so only that window's entries are dead, while a displaced toolkit
 * window that lives on still dispatches its own. A running action is not in the list either: its arm unlinked it.
 */
bool GlassApplication::RetirePublication(HWND window, DWORD threadId)
{
    bool matched = false;
    PendingAction *detached = NULL;
    Action *posted = NULL;
    ::AcquireSRWLockExclusive(&sm_publicationLock);
    if (window != NULL) {
        matched = sm_toolkitHwnd.load() == window;
    } else {
        matched = threadId != 0 && sm_toolkitThreadId.load() == threadId;
    }
    if (matched) {
        const HWND published = sm_toolkitHwnd.load();
        sm_toolkitHwnd.store(NULL);
        sm_toolkitThreadId.store(0);
        pInstance = NULL;
        if (window != NULL) {
            glass_prefs_discard_deferred();
        }
        detached = DetachAllPending();
        posted = DetachPostedFor(published);
    } else if (window != NULL) {
        detached = DetachPendingFor(window);
        posted = DetachPostedFor(window);
    }
    ::ReleaseSRWLockExclusive(&sm_publicationLock);

    while (detached != NULL) {
        PendingAction *next = detached->next;
        CompletePending(detached, PENDING_NOT_RUN);
        detached = next;
    }
    // DllMain holds the loader lock: the actions it detached leak, as the header states.
    if (window != NULL) {
        while (posted != NULL) {
            Action *next = posted->m_postedNewer;
            delete posted;
            GwinTestCount(GWIN_TEST_COUNTER_ACTION_FREE);
            posted = next;
        }
    }
    return matched;
}

/* static */
bool GlassApplication::PostToToolkit(UINT msg, WPARAM wParam, LPARAM lParam, bool *published)
{
    if (msg == WM_DO_ACTION_LATER) {
        // Its arm runs only an action linked in the posted list, which only ExecActionLater links.
        if (published != NULL) {
            *published = false;
        }
        return false;
    }
    // The shared section holds the load and one PostMessage, which runs no window procedure and no user
    // code on this thread, so its holder can never reach WM_NCDESTROY inside it.
    bool posted = false;
    ::AcquireSRWLockShared(&sm_publicationLock);
    HWND hWnd = sm_toolkitHwnd.load();
    if (published != NULL) {
        *published = hWnd != NULL;
    }
    if (hWnd != NULL) {
        GwinTestParkPoint();
        GwinTestCountCall(GWIN_TEST_COUNTER_POST, hWnd);
        if (msg == WM_PREFERENCES_CHANGED) {
            GwinTestCount(GWIN_TEST_COUNTER_PREFS_POST);
        } else {
            GwinTestCount(GWIN_TEST_COUNTER_NON_PREFS_POST);
        }
        posted = ::PostMessage(hWnd, msg, wParam, lParam) != FALSE;
    } else if (msg == WM_PREFERENCES_CHANGED) {
        GwinTestCount(GWIN_TEST_COUNTER_PREFS_REFUSED);
    }
    ::ReleaseSRWLockShared(&sm_publicationLock);
    return posted;
}

/* static */
bool GlassApplication::ExecActionLater(Action *action)
{
    GwinTestCount(GWIN_TEST_COUNTER_ACTION_ALLOC);
    // A copy of PostToToolkit's section with the link and its undo in it: the rundown, which takes the exclusive side,
    // never sees an action linked for a window whose post is still undecided. s_pendingLock is held only inside
    // the list operations, never at the park point or across PostMessage.
    bool posted = false;
    bool owned = true;
    ::AcquireSRWLockShared(&sm_publicationLock);
    HWND hWnd = sm_toolkitHwnd.load();
    if (hWnd != NULL) {
        GwinTestParkPoint();
        GwinTestCountCall(GWIN_TEST_COUNTER_POST, hWnd);
        GwinTestCount(GWIN_TEST_COUNTER_NON_PREFS_POST);
        LinkPosted(action, hWnd);
        posted = ::PostMessage(hWnd, WM_DO_ACTION_LATER, (WPARAM)action, (LPARAM)0) != FALSE;
        if (!posted) {
            owned = UnlinkPosted(action, hWnd, true);
        }
    }
    ::ReleaseSRWLockShared(&sm_publicationLock);

    if (!posted && owned) {
        delete action;
        GwinTestCount(GWIN_TEST_COUNTER_ACTION_FREE);
    }
    return posted;
}

/*
 * static
 *
 * Kept preference types are delivered only where a retrieved message is dispatched, never inside a sink or at
 * a sent-message point, and SetTimer works only on the window's own thread: hence a timer, armed on the toolkit
 * thread. When SendNotifyMessage or SetTimer fails, the kept types wait for the next point that delivers them.
 */
void GlassApplication::ArmPreferencesTimer()
{
    if (sm_toolkitThreadId.load() == ::GetCurrentThreadId()) {
        // A sink the OS invoked on the toolkit thread, the only one that retires the publication naming it:
        // nothing else retires it (a second gwin_app_create can still replace it; see RetirePublication), so no
        // guard. Never SendNotifyMessage on this thread: it would run the window procedure inline, inside the
        // shared section that WM_NCDESTROY takes exclusively.
        if (pInstance != NULL) {
            SetPreferencesTimer(pInstance->GetHWND());
        }
        return;
    }

    // From another thread SendNotifyMessage returns at once and runs nothing on this thread, and a sent
    // message does not count against the posted-message quota that refused the wake.
    ::AcquireSRWLockShared(&sm_publicationLock);
    HWND hWnd = sm_toolkitHwnd.load();
    if (hWnd != NULL) {
        GwinTestCountCall(GWIN_TEST_COUNTER_NOTIFY, hWnd);
        ::SendNotifyMessage(hWnd, WM_PREFERENCES_ARM_TIMER, (WPARAM)0, (LPARAM)0);
    }
    ::ReleaseSRWLockShared(&sm_publicationLock);
}

/*
 * ---- glass_win_prefs.h: what the toolkit core does for the glass-win crate's preferences ----
 *
 * The crate's two sinks call the first two, on whatever thread the OS invokes them: a thread of its own or the
 * toolkit thread (gwin_test_prefs_invoke invokes them on its caller's thread). The third is called by the queries
 * gwin_prefs_query_ui_settings / gwin_prefs_query_network, on the thread that calls them (glass_win_api.h asks for
 * the toolkit thread), and by glass_prefs_run_deferred on the toolkit thread; the fourth by glass_prefs_create when
 * RoInitialize fails. Each is noexcept and calls nothing that throws.
 */
extern "C" {

int32_t glass_prefs_post(int32_t types, int32_t* published) noexcept
{
    bool isPublished = false;
    const bool posted = GlassApplication::PostToToolkit(WM_PREFERENCES_CHANGED, (WPARAM)types, (LPARAM)0,
                                                        &isPublished);
    *published = isPublished ? 1 : 0;
    return posted ? 1 : 0;
}

void glass_prefs_arm_timer(void) noexcept
{
    GlassApplication::ArmPreferencesTimer();
}

void* glass_prefs_live_handle(void) noexcept
{
    return GlassApplication::GetPreferencesHandle();
}

void glass_prefs_stderr(const char* text) noexcept
{
    ::fputs(text, stderr);
}

} // extern "C"

/*
 * static
 *
 * The pump itself, with no JVM in it: glass_win_api.h's gwin_enter_nested_event_loop forwards here.
 * The loop's return value is not this library's business: it never left Java, and WinApplication
 * holds it itself and stores it before calling gwin_leave_nested_event_loop. After each dispatch it
 * delivers the preference types a sink kept, as gwin_run_loop's pump does. Like that pump it ends with this
 * thread's toolkit window, not with the published one, which can be another thread's, and it is a counted Glass
 * pump (PumpScope): the loop wake timer keeps running while the thread has no toolkit window and it, or a Glass pump
 * below it, is on the stack.
 */
void GlassApplication::EnterNestedEventLoop()
{
    sm_shouldLeaveNestedLoop = false;

    {
        PumpScope pump;
        MSG msg;
        while (GlassApplication::ThreadHasToolkitWindow()
                && !sm_shouldLeaveNestedLoop
                && ::GetMessage(&msg, NULL, 0, 0) > 0)
        {
            ::TranslateMessage(&msg);
            ::DispatchMessage(&msg);
            glass_prefs_run_deferred();
        }
    }

    sm_shouldLeaveNestedLoop = false;
}

/* static */
bool GlassApplication::ThreadHasToolkitWindow()
{
    return s_threadToolkitWindow != NULL;
}

GlassApplication::PumpScope::PumpScope()
{
    ++s_threadGlassPumps;
}

GlassApplication::PumpScope::~PumpScope()
{
    if (--s_threadGlassPumps == 0 && s_threadLoopWakeTimer != 0) {
        ::KillTimer(NULL, s_threadLoopWakeTimer);
        s_threadLoopWakeTimer = 0;
    }
}

/* static */
void GlassApplication::LeaveNestedEventLoop()
{
    sm_shouldLeaveNestedLoop = true;
}

ULONG GlassApplication::s_accessibilityCount = 0;

/* static */
ULONG GlassApplication::IncrementAccessibility()
{
    return InterlockedIncrement(&GlassApplication::s_accessibilityCount);
}

/* static */
ULONG GlassApplication::DecrementAccessibility()
{
    return InterlockedDecrement(&GlassApplication::s_accessibilityCount);
}

/* static */
ULONG GlassApplication::GetAccessibilityCount()
{
    return GlassApplication::s_accessibilityCount;
}

/*
 * glass.dll's DllMain, which the CRT's entry point calls for every reason. Only DLL_THREAD_DETACH is acted on: it
 * comes on the exiting thread at every clean thread end, also for a thread that predates the load, and not at
 * TerminateThread, process exit or FreeLibrary. When the ending thread is the published toolkit thread - the
 * SWT-embedded thread, or one whose gwin_run_loop a WM_QUIT ended - the system frees the toolkit window without
 * WM_NCDESTROY (the window was measured to still exist during the notification), so the publication is retired
 * here. The notification comes for every thread of the process, so the common path is one lock-free compare.
 * DisableThreadLibraryCalls is never called: it does nothing for a DLL with static TLS, as this one is, and this
 * definition keeps the CRT's default DllMain, which called it, out of the link.
 */
extern "C" BOOL WINAPI DllMain(HINSTANCE, DWORD reason, LPVOID)
{
    if (reason != DLL_THREAD_DETACH) {
        return TRUE;
    }
    const DWORD self = ::GetCurrentThreadId();
    if (GlassApplication::GetMainThreadId() != self) {
        return TRUE;
    }
    GwinTestCount(GWIN_TEST_COUNTER_DLLMAIN_RETIRE);
    GlassApplication::RetirePublication(NULL, self);
    return TRUE;
}
