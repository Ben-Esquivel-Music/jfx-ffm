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

#ifndef _GLASS_APPLICATION_
#define _GLASS_APPLICATION_

#include <atomic>

#include "BaseWnd.h"
#include "glass_win_api.h"
#include "glass_win_prefs.h"

class Action {
public:
    Action() : m_postedTarget(NULL), m_postedOlder(NULL), m_postedNewer(NULL) {}
    virtual void Do() = 0;
    virtual ~Action() {}

    /*
     * The entry of a heap action in the posted list of GlassApplication::ExecActionLater (GlassApplication.cpp),
     * intrusive so that linking allocates nothing and cannot fail: the toolkit window its WM_DO_ACTION_LATER was
     * posted to, and its neighbours. While the action is listed they are read and written only under that list's
     * lock; before it is linked and after it leaves the list only its one owner touches them.
     */
    HWND m_postedTarget;
    Action *m_postedOlder;
    Action *m_postedNewer;
};

#define ENTER_MAIN_THREAD_AND_RETURN(RetType) \
    class _MyAction : public Action {    \
        public: \
                RetType _retValue;  \
                virtual void Do() {   \
                    _retValue = _UserDo(); \
                }   \
                RetType _UserDo()

#define ENTER_MAIN_THREAD() \
    class _MyAction : public Action {    \
        public: \
                virtual void Do()

#define LEAVE_MAIN_THREAD   \
    } _action;

#define LEAVE_MAIN_THREAD_LATER   \
    };                                      \
    _MyAction * _pAction = new _MyAction(); \
    _MyAction & _action = *_pAction;

#define ARG(var) _action.var

#define PERFORM() GlassApplication::ExecAction(&_action)

#define PERFORM_AND_RETURN() (PERFORM(), _action._retValue)

#define PERFORM_LATER() GlassApplication::ExecActionLater(_pAction)

#define WM_DO_ACTION        (WM_USER+1)
#define WM_DO_ACTION_LATER  (WM_USER+2)
// A synchronous call from another thread, sent with SendNotifyMessage; WPARAM names a pending record that
// the toolkit window procedure looks up and ignores when it does not find it (GlassApplication.cpp).
#define WM_DO_ACTION_NOTIFY (WM_USER+3)
// Posted by the two WinRT sinks of the glass-win crate (prefs.rs); WPARAM carries their GWIN_PT_* bits, or 0 for the
// wake a sink posts after keeping the types of a failed post (post_preferences_changed in prefs.rs).
#define WM_PREFERENCES_CHANGED (WM_USER+4)
// Sent, never posted, by ArmPreferencesTimer from a sink on another thread when that wake was refused too; WPARAM
// and LPARAM are 0. The toolkit window procedure only arms its preferences timer: it never calls Java.
#define WM_PREFERENCES_ARM_TIMER (WM_USER+5)

/*
 * The opaque handle of the WinRT preferences of one GlassApplication (glass_win_prefs.h): created where the member
 * is initialised, destroyed where it is destroyed, after ~GlassApplication's body and before ~BaseWnd.
 */
class PreferencesHandle {
public:
    PreferencesHandle() : m_handle(glass_prefs_create()) {}
    ~PreferencesHandle() { glass_prefs_destroy(m_handle); }
    void* Get() const { return m_handle; }

private:
    PreferencesHandle(const PreferencesHandle&);
    PreferencesHandle& operator=(const PreferencesHandle&);

    void* const m_handle;
};

class GlassApplication : protected BaseWnd {
public:
    // gwin_app_create's constructor (glass_win_api.h): the toolkit window, with the WinRT preferences of the glass-win
    // crate (PreferencesHandle).
    GlassApplication();
    virtual ~GlassApplication();

    /*
     * The PUBLISHED toolkit window and thread, under the contract at sm_publicationLock: published in the
     * WM_CREATE arm, retired by RetirePublication from the WM_NCDESTROY arm or from DllMain when the toolkit
     * thread ends. Any thread may load them; a loaded HWND can be stale by the time it is used, so only
     * PostToToolkit, ExecActionLater, ExecAction and ArmPreferencesTimer, which use it inside the shared side,
     * may message it from another thread.
     */
    static HWND GetToolkitHWND() { return sm_toolkitHwnd.load(); }
    static DWORD GetMainThreadId() { return sm_toolkitThreadId.load(); }

    /*
     * The published toolkit's instance, set and cleared with the publication. Toolkit thread only; on the thread
     * of a toolkit that a second gwin_app_create displaced it is the newer toolkit's, which is why the loops ask
     * ThreadHasToolkitWindow instead.
     */
    static GlassApplication *GetInstance() { return pInstance; }

    /*
     * Whether the toolkit window the calling thread created last still exists: set in that window's
     * WM_CREATE arm, cleared in its WM_NCDESTROY arm, which also sets the loop wake timer, a thread timer, unless
     * one is running, so that the Glass pumps waiting in GetMessage, when the window is destroyed inside a sent
     * message, return and check again. A timer, not a post: a post is refused while the queue is at its quota,
     * and the destroy discards the messages posted to the window that filled it. One WM_TIMER wakes one
     * retrieval, so while a Glass pump (PumpScope) of the thread is on the stack the timer keeps coming every
     * period, whichever pump dispatches it, and the PumpScope of the outermost Glass pump cancels it when that
     * pump ends. With no Glass pump on the stack its procedure cancels it at the first WM_TIMER a pump
     * dispatches, so an embedder's pump retrieves it once; a thread that retrieves no message again keeps it
     * until the thread ends. A toolkit window created on the thread again also lets the procedure cancel it.
     * The condition of the pumps of gwin_run_loop and EnterNestedEventLoop, so a displaced toolkit's loops end
     * with its own window. A second toolkit window created on the same thread takes over; destroying the first
     * one then changes nothing here. Per thread, no lock; DllMain never reads it.
     */
    static bool ThreadHasToolkitWindow();

    /*
     * Counts one Glass pump of the calling thread - gwin_run_loop's and EnterNestedEventLoop's, nothing else -
     * for as long as it is on the stack, so that the loop wake timer (ThreadHasToolkitWindow) runs until no
     * Glass pump is left to wake. The destructor of the outermost one cancels a running wake timer. Per thread,
     * no lock.
     */
    class PumpScope {
    public:
        PumpScope();
        ~PumpScope();

    private:
        PumpScope(const PumpScope&);
        PumpScope& operator=(const PumpScope&);
    };

    /*
     * Runs action->Do() on the toolkit thread and returns once it has returned: true when it ran, false when
     * no toolkit window was published, the window was destroyed or the toolkit thread ended before the action
     * started, or, from another thread, CreateEventW failed for the event the caller waits on, so nothing was
     * queued, or Do() left by an exception, which keeps propagating on the toolkit thread. On the toolkit thread
     * itself this is SendMessage(WM_DO_ACTION), inline and without a lock; from any other thread the action
     * is queued with SendNotifyMessage(WM_DO_ACTION_NOTIFY) inside the shared side of the publication lock
     * and waited for outside it, and RetirePublication runs down what is still queued.
     * The WM_DO_ACTION arm runs only the action of the send of its own thread's ExecAction that is in flight,
     * once, so on the toolkit thread this also answers false when the window sent to belongs to another thread:
     * a toolkit created there between the thread-id compare and the pInstance read (see RetirePublication).
     */
    static bool ExecAction(Action *action);

    /*
     * The one teardown of the publication, safe to call twice: the WM_NCDESTROY arm passes its own window
     * (threadId 0), DllMain passes NULL and the ending thread's id. Inside the exclusive side of the publication
     * lock it compares the published HWND, or thread id, with the argument. On a match it clears the HWND, the
     * thread id and pInstance and detaches the whole pending list - the records still queued for a displaced
     * toolkit whose window lives on included - and the WM_NCDESTROY caller also drops the preference types a
     * sink kept (glass_prefs_discard_deferred). On a mismatch it leaves the publication and the kept types
     * alone, so the teardown of a toolkit that is no longer published leaves the one published since running;
     * the WM_NCDESTROY caller then detaches only the records queued for its own window, and the thread-end
     * caller detaches nothing. In the same section it detaches from the posted list (ExecActionLater) the
     * actions posted to the window being retired, matched or not - the WM_NCDESTROY caller's window, or on a
     * thread-end match the published HWND read before the clear - whose messages die with that window; the
     * actions posted to any other toolkit window stay listed, and run when their messages are dispatched.
     * After the release it completes every detached record as not run, and the WM_NCDESTROY caller deletes
     * every detached action. Returns whether it matched.
     * DllMain calls it holding the loader lock, after the thread's FLS callbacks and glass.dll's own TLS
     * callbacks have run, so this path uses only the two atomics, pInstance, GetCurrentThreadId, the two SRW
     * locks, InterlockedExchange and SetEvent: no user32, no library load, no Java, no glass-win crate, no CRT,
     * no STRACE or ASSERT, no throw.
     * There the GlassApplication object and what it owns leak, and so do the detached actions (deleting one is
     * a virtual call that frees through the CRT); only the pointer is cleared and the list entries detached.
     * Not covered:
     *   - TerminateThread on the toolkit thread: no DLL_THREAD_DETACH arrives, the publication stays;
     *   - a shared holder that never releases: the thread end then waits for ever, holding the loader lock;
     *   - a toolkit displaced by a second gwin_app_create whose thread ends without destroying its window: its
     *     pending records wait for the rundown of the toolkit published then, and its posted actions stay
     *     listed and leak;
     *   - a displaced toolkit's thread still reads the shared pInstance unguarded (ExecAction's toolkit-thread
     *     path, ArmPreferencesTimer, GetPreferencesHandle);
     *   - on the thread-end path the ended thread's Glass windows and views leak with their Java registry
     *     entries, and their classes stay registered;
     *   - on the WM_QUIT path the publication stays live from gwin_run_loop's return until the thread has ended.
     */
    static bool RetirePublication(HWND window, DWORD threadId);

    /*
     * The guarded post: inside the shared side of the publication lock, load the published HWND and, when
     * it is not NULL, PostMessage to it. Returns whether the message was posted. When `published` is not
     * NULL it receives whether a toolkit window was published, so a false return tells "no toolkit" (the
     * window was never created or is torn down) from a PostMessage that failed with the window published -
     * the toolkit thread's posted-message queue is at its quota. With ExecActionLater the only way this
     * library posts to the toolkit window; nothing relies on PostMessage failing for a dead handle. It refuses
     * WM_DO_ACTION_LATER, whose arm runs only an action ExecActionLater listed, as if no toolkit window were
     * published. Any thread.
     */
    static bool PostToToolkit(UINT msg, WPARAM wParam, LPARAM lParam, bool *published = NULL);

    /*
     * The one post of a heap action: WM_DO_ACTION_LATER, posted in its own copy of PostToToolkit's guarded post
     * (not a call to it), with the action linked in the posted list, for that window, before the PostMessage. The
     * arm runs and deletes only an action it unlinks from that list for its own window, so a WM_DO_ACTION_LATER
     * that Glass did not post is ignored. Returns whether the action was posted; when it was not, the action is
     * deleted here, unless the WM_DO_ACTION_LATER arm took it from the list first, which only a message Glass did
     * not post can do. Whoever unlinks an action deletes it. Any thread.
     */
    static bool ExecActionLater(Action *action);

    /*
     * What a preferences sink does when the wake it posts is refused too, with the toolkit window published
     * (post_preferences_changed in the glass-win crate's prefs.rs): arms the one-shot preferences timer on the
     * toolkit window, whose WM_TIMER arm delivers the kept types (glass_prefs_run_deferred). SetTimer works only on
     * the window's own thread.
     * On the toolkit thread it is called here, with no guard, as ExecAction's inline path; from any other
     * thread WM_PREFERENCES_ARM_TIMER is sent with SendNotifyMessage inside the shared side of the publication
     * lock, and the toolkit thread arms the timer at its next message retrieval, in any pump, ahead of the
     * posted backlog. Never calls Java, never waits. Any thread.
     */
    static void ArmPreferencesTimer();
    /*
     * The registration behind gwin_clipboard_register_viewer (glass_win_api.h): remembers
     * clipboardId as the target of GwinClipboardCallbacks.content_changed. Disposes whatever was
     * registered before; 0 only disposes (the WM_DESTROY path).
     */
    void RegisterClipboardViewerId(int64_t clipboardId);
    void UnregisterClipboardViewer();

    /*
     * The live preferences handle, or NULL before Application.run() creates the toolkit window and after
     * it is destroyed: what glass_prefs_live_handle answers. glass_win_api.h's gwin_prefs_query_ui_settings /
     * gwin_prefs_query_network reach the WinRT objects through this; NULL means "no WinRT keys" (both report
     * available == 0), not "no preference keys": WinPreferences.collect still returns the user32 keys it reads
     * itself (Windows.SysColor.*, Windows.SPI.*).
     */
    static void* GetPreferencesHandle() {
        return pInstance ? pInstance->m_platformSupport.Get() : NULL;
    }

    /*
     * The nested event loop, JVM-free: glass_win_api.h's gwin_enter_nested_event_loop /
     * gwin_leave_nested_event_loop are one-line forwarders to these. The loop's return value never
     * left Java in the first place; WinApplication holds it itself. Toolkit thread only.
     */
    static void EnterNestedEventLoop();
    static void LeaveNestedEventLoop();

    static ULONG IncrementAccessibility();
    static ULONG DecrementAccessibility();
    static ULONG GetAccessibilityCount();

protected:
    virtual LRESULT WindowProc(UINT msg, WPARAM wParam, LPARAM lParam);
    virtual LPCTSTR GetWindowClassNameSuffix();

private:
    int64_t m_clipboardId;   // the registered clipboard peer's id; 0 when none is registered
    void DisposeRegisteredClipboard();
    static GlassApplication *pInstance;
    HWND    m_hNextClipboardView;
    DWORD m_mainThreadId;
    PreferencesHandle m_platformSupport;

    // These are static because the GlassApplication instance may be
    // destroyed while the nested loop is spinning
    static bool sm_shouldLeaveNestedLoop;

    static ULONG s_accessibilityCount;

    /*
     * The publication (see GetToolkitHWND) and the contract of its lock, stated here only.
     * Exclusive to publish - the WM_CREATE arm stores pInstance, the HWND, then the thread id - and to retire:
     * RetirePublication, from the WM_NCDESTROY arm and from DllMain. Shared across one load, the link or
     * unlink of the pending list or the posted list, and one PostMessage or SendNotifyMessage to the toolkit
     * window (PostToToolkit, ExecActionLater, ExecActionFromOtherThread, ArmPreferencesTimer). Never acquired
     * recursively. Order: this lock, then s_pendingLock (GlassApplication.cpp), which guards both lists.
     * A thread in DllMain may wait here while it holds the loader lock. So no holder of either side, and no
     * holder of s_pendingLock, may do anything that can wait for the loader lock: no library load, no first call
     * through a delay-load thunk (gwin_app_create resolves user32's before the first publication), no thread
     * start or join, no Java, no STRACE. Allowed: glass_prefs_discard_deferred, one atomic swap in the glass-win
     * crate, and in the test build the gates of glass_win_test.h, which wait on a kernel event.
     * Not resolved up front: a calling thread's first win32k call, which makes it a GUI thread, can still happen
     * inside the shared side; that it does not wait for the loader lock is measured, not documented.
     */
    static std::atomic<HWND> sm_toolkitHwnd;
    static std::atomic<DWORD> sm_toolkitThreadId;
    static SRWLOCK sm_publicationLock;

    static bool ExecActionFromOtherThread(Action *action);
};


#endif //_GLASS_APPLICATION_
