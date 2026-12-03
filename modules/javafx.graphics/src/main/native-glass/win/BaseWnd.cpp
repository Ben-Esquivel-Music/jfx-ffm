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

#include "BaseWnd.h"
#include "GlassApplication.h"
#include "glass_win_test.h"


//NOTE: it's not thread-safe
unsigned int BaseWnd::sm_classNameCounter = 0;

static LPCTSTR szBaseWndProp = TEXT("BaseWndProp");

/*
 * The class atoms of destroyed windows (BaseWnd::UnregisterRetiredClasses). The record runs under a window
 * procedure, so a node is allocated with new (std::nothrow), outside both locks; an atom that gets no node stays
 * unrecorded.
 * s_classAtomLock guards only the list and is held around one list operation. The record at WM_NCDESTROY takes only
 * this lock, so it never waits for an unregister.
 * s_classDrainLock, exclusive, is held by whoever takes recorded nodes out of the list to unregister them - the drain
 * and the action ~BaseWnd posts - until each is deleted or linked back. A recorded node is outside the list only
 * while its taker holds it, so a holder sees every atom that is recorded and not yet unregistered. Order:
 * s_classDrainLock, then s_classAtomLock. Under it run only the list operations, UnregisterClass, GetLastError and
 * delete: nothing prints, allocates or waits on a test gate. UnregisterClass fails while a window of the class exists,
 * and its page names no message or callback (learn.microsoft.com, "UnregisterClassW function (winuser.h)"); a message
 * from another thread is delivered only in message retrieval code ("SendMessageW function"), which it is not. So
 * neither holder can run inside the other on one thread, and the lock need not be recursive. Neither lock is taken with
 * the publication lock held or from DllMain.
 */
namespace {

struct ClassAtomNode {
    ATOM atom;
    ClassAtomNode *next;
};

SRWLOCK s_classAtomLock = SRWLOCK_INIT;
SRWLOCK s_classDrainLock = SRWLOCK_INIT;
ClassAtomNode *s_classAtomHead = NULL;

void LinkClassAtom(ClassAtomNode *node)
{
    ::AcquireSRWLockExclusive(&s_classAtomLock);
    node->next = s_classAtomHead;
    s_classAtomHead = node;
    ::ReleaseSRWLockExclusive(&s_classAtomLock);
}

bool RecordClassAtom(ATOM atom)
{
    if (atom == 0) {
        return false;
    }
    ClassAtomNode *node = new (std::nothrow) ClassAtomNode;
    if (node == NULL) {
        return false;
    }
    node->atom = atom;
    LinkClassAtom(node);
    return true;
}

/* Unlinks the node of `atom` when it is in the list; the caller then owns it. */
ClassAtomNode *ClaimClassAtom(ATOM atom)
{
    ClassAtomNode *found = NULL;
    ::AcquireSRWLockExclusive(&s_classAtomLock);
    for (ClassAtomNode **link = &s_classAtomHead; *link != NULL; link = &(*link)->next) {
        if ((*link)->atom == atom) {
            found = *link;
            *link = found->next;
            break;
        }
    }
    ::ReleaseSRWLockExclusive(&s_classAtomLock);
    return found;
}

ClassAtomNode *DetachClassAtoms()
{
    ::AcquireSRWLockExclusive(&s_classAtomLock);
    ClassAtomNode *head = s_classAtomHead;
    s_classAtomHead = NULL;
    ::ReleaseSRWLockExclusive(&s_classAtomLock);
    return head;
}

/*
 * The one removal of the property StaticWindowProc sets. `frameMsg` is the message of the calling frame: once the
 * WM_NCDESTROY frame has returned the system may give the HWND value to another window, whose property a later
 * removal would strip, so a removal from any other frame is counted as late.
 */
void RemoveBaseWndProp(HWND hWnd, UINT frameMsg)
{
    GwinTestCount(GWIN_TEST_COUNTER_PROP_REMOVE);
    if (frameMsg != WM_NCDESTROY) {
        GwinTestCount(GWIN_TEST_COUNTER_PROP_REMOVE_LATE);
    }
    ::RemoveProp(hWnd, szBaseWndProp);
}

/*
 * The action ~BaseWnd posts. A recorded atom is unregistered only while it is still in the list: once
 * BaseWnd::UnregisterRetiredClasses has unregistered it the value may name another class, and under the drain lock
 * an atom missing from the list is one that was unregistered. It leaves the list only when UnregisterClass succeeds.
 * An unrecorded atom is in no list and is unregistered as it always was, with no lock.
 */
void UnregisterPostedClass(ATOM atom, bool recorded)
{
    HINSTANCE hInst = ::GetModuleHandle(NULL);
    bool failed = false;
    DWORD error = 0;
    if (recorded) {
        ::AcquireSRWLockExclusive(&s_classDrainLock);
        ClassAtomNode *node = ClaimClassAtom(atom);
        if (node != NULL) {
            if (::UnregisterClass(MAKEINTATOM(atom), hInst)) {
                delete node;
            } else {
                failed = true;
                error = ::GetLastError();
                LinkClassAtom(node);
            }
        }
        ::ReleaseSRWLockExclusive(&s_classDrainLock);
    } else if (!::UnregisterClass(MAKEINTATOM(atom), hInst)) {
        failed = true;
        error = ::GetLastError();
    }
    if (failed) {
        _tprintf_s(L"BaseWnd::UnregisterClass(%i) error: %u\n", (int)atom, error);
    }
}

} // namespace

BaseWnd::BaseWnd(HWND ancestor) :
    m_hWnd(NULL),
    m_ancestor(ancestor),
    m_wndClassAtom(0),
    m_classAtomRecorded(false),
    m_isCommonDialogOwner(false),
    m_hCursor(NULL),
    m_messageCount(0),
    m_isDead(false)
{

}

BaseWnd::~BaseWnd()
{
    if (m_wndClassAtom)
    {
        // This is called from WM_NCDESTROY, where ::UnregisterClass() will fail,
        // or later, when the outermost message on the window returns.
        // Schedule the operation for later time when the HWND is dead and
        // the window class is really free already.
        ENTER_MAIN_THREAD()
        {
            UnregisterPostedClass(wndClassAtom, recorded);
        }
        ATOM wndClassAtom;
        bool recorded;
        LEAVE_MAIN_THREAD_LATER;

        ARG(wndClassAtom) = m_wndClassAtom;
        ARG(recorded) = m_classAtomRecorded;

        PERFORM_LATER();
    }
}

/*static*/
void BaseWnd::UnregisterRetiredClasses()
{
    HINSTANCE hInst = ::GetModuleHandle(NULL);
    ::AcquireSRWLockExclusive(&s_classDrainLock);
    ClassAtomNode *node = DetachClassAtoms();
    while (node != NULL) {
        ClassAtomNode *next = node->next;
        if (::UnregisterClass(MAKEINTATOM(node->atom), hInst)) {
            delete node;
        } else {
            LinkClassAtom(node);
        }
        node = next;
    }
    ::ReleaseSRWLockExclusive(&s_classDrainLock);
}

/*static*/
BaseWnd* BaseWnd::FromHandle(HWND hWnd)
{
    return (BaseWnd *)::GetProp(hWnd, szBaseWndProp);
}

HWND BaseWnd::Create(HWND hParent, int x, int y, int width, int height,
        LPCTSTR lpWindowName, DWORD dwExStyle, DWORD dwStyle, HBRUSH hbrBackground)
{
    HINSTANCE hInst = ::GetModuleHandle(NULL);
    TCHAR szClassName[256];

    ::ZeroMemory(szClassName, sizeof(szClassName));
    _stprintf_s(szClassName, sizeof(szClassName)/sizeof(szClassName[0]),
            _T("GlassWndClass-%s-%u"), GetWindowClassNameSuffix(), ++BaseWnd::sm_classNameCounter);

    WNDCLASSEX wndcls;
    wndcls.cbSize           = sizeof(WNDCLASSEX);
    wndcls.style            = CS_HREDRAW | CS_VREDRAW;
    wndcls.lpfnWndProc      = StaticWindowProc;
    wndcls.cbClsExtra       = 0;
    wndcls.cbWndExtra       = 0;
    wndcls.hInstance        = hInst;
    wndcls.hIcon            = NULL;
    wndcls.hCursor          = ::LoadCursor(NULL, IDC_ARROW);
    wndcls.hbrBackground    = hbrBackground;
    wndcls.lpszMenuName     = NULL;
    wndcls.lpszClassName    = szClassName;
    wndcls.hIconSm          = NULL;

    m_hCursor               = wndcls.hCursor;

    m_wndClassAtom = ::RegisterClassEx(&wndcls);

    if (!m_wndClassAtom) {
        _tprintf_s(L"BaseWnd::RegisterClassEx(%s) error: %u\n", szClassName, ::GetLastError());
    } else {
        GwinTestRecordClassName(szClassName);
        if (lpWindowName == NULL) {
            lpWindowName = TEXT("");
        }
        ::CreateWindowEx(dwExStyle, szClassName, lpWindowName,
                dwStyle, x, y, width, height, hParent,
                NULL, hInst, (void *)this);

        if (GetHWND() == NULL) {
            _tprintf_s(L"BaseWnd::Create(%s) error: %u\n", szClassName, ::GetLastError());
        }
    }

    return m_hWnd;

}

/*static*/
BOOL BaseWnd::GetDefaultWindowBounds(LPRECT r)
{
    HINSTANCE hInst = ::GetModuleHandle(NULL);
    TCHAR* szClassName = L"GLASSDEFAULTWINDOW";

    WNDCLASS wndcls;
    ::ZeroMemory(&wndcls, sizeof(WNDCLASS));
    wndcls.lpfnWndProc      = StaticWindowProc;
    wndcls.hInstance        = hInst;
    wndcls.lpszClassName    = szClassName;
    ::RegisterClass(&wndcls);

    HWND hwnd = ::CreateWindow(szClassName, L"", WS_OVERLAPPED,
                               CW_USEDEFAULT, CW_USEDEFAULT, CW_USEDEFAULT, CW_USEDEFAULT,
                               0, 0, 0, 0);
    BOOL res = ::GetWindowRect(hwnd, r);
    ::DestroyWindow(hwnd);
    ::UnregisterClass(szClassName, hInst);

    return res;
}

/*static*/
LRESULT CALLBACK BaseWnd::StaticWindowProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam)
{
    BaseWnd *pThis = NULL;
    if (msg == WM_CREATE) {
        pThis = (BaseWnd *)((CREATESTRUCT *)lParam)->lpCreateParams;
        ::SetProp(hWnd, szBaseWndProp, (HANDLE)pThis);
        if (pThis != NULL) {
            pThis->m_hWnd = hWnd;
        }
    } else {
        pThis = (BaseWnd *)::GetProp(hWnd, szBaseWndProp);
    }
    if (pThis != NULL) {
        pThis->BeginMessageProcessing(msg);
        LRESULT result = pThis->WindowProc(msg, wParam, lParam);
        if (msg == WM_NCDESTROY) {
            // Here, not in ~BaseWnd: a window destroyed inside one of its own messages is deleted only when that
            // message returns, which can be after gwin_terminate_loop has unregistered the recorded classes.
            pThis->m_classAtomRecorded = RecordClassAtom(pThis->m_wndClassAtom);
            // The property goes here, while the handle is still this window's, not at the delete below: a window
            // destroyed inside one of its own messages is deleted after the system has freed the handle. The
            // frames of the outer messages hold pThis already.
            RemoveBaseWndProp(hWnd, msg);
        }
        if (pThis->EndMessageProcessing()) {
            delete pThis;
        }
        return result;
    }
    return ::DefWindowProc(hWnd, msg, wParam, lParam);
}

/*non-static*/
void BaseWnd::BeginMessageProcessing(UINT msg)
{
    if (msg == WM_NCDESTROY) {
        m_isDead = true;
    }
    m_messageCount += 1;
}

bool BaseWnd::EndMessageProcessing()
{
    if (m_messageCount > 0) {
        m_messageCount -= 1;
    }
    return m_isDead && (m_messageCount == 0);
}

/*virtual*/
MessageResult BaseWnd::CommonWindowProc(UINT msg, WPARAM wParam, LPARAM lParam)
{
    static const MessageResult NOT_PROCESSED;

    switch (msg) {
        case WM_SETCURSOR:
            if (LOWORD(lParam) == HTCLIENT) {
                ::SetCursor(m_hCursor);
                return TRUE;
            }
            break;
    }

    return NOT_PROCESSED;
}

void BaseWnd::SetCursor(HCURSOR cursor)
{
    m_hCursor = cursor;

    // Might be worth checking the current cursor position.
    // However, we've always set cursor unconditionally relying on the caller
    // invoking this method only when it processes mouse_move or alike events.
    // As long as there's no bugs filed, let it be.
    ::SetCursor(m_hCursor);
}

