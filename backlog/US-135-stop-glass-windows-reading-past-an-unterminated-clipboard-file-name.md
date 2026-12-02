# US-135 — Stop Glass on Windows reading past a clipboard file name that has no terminator

## In short
- **Problem:** On Windows, another program can put a list of file names on the clipboard or in a drag. Glass reads
  each name up to its end mark without checking that the mark is inside the name's fixed field of 260 characters. A
  name without one makes Glass read on into other memory: the application sees what was read, or the JVM crashes.
- **Seen failing?** No. Read from the code. Upstream fixed it as a security fix (JDK-8383322), which could not be
  merged because the fork rewrote this function for FFM.
- **Goal:** A file name without an end mark inside its field is skipped, as upstream does since its fix.
- **Done when:** A test offers such a list and gets no format for the bad entry, and fails on the unfixed code.
- **Order:** High: an upstream security fix the fork lacks. Start now; small, Windows only. Before US-030's recordings.

**Status:** 📋 Ready (filed 2026-12-02 from the merge of upstream up to `94168cc51f`; read: `git show 9fac78d44d`,
`GlassClipboard.cpp:448-479` and `:1578-1729`, `WinClipboardCalls.java:126-127` and `:432-448`,
`glass_win_api.h:222-228` and `:2326-2335`, and the caller chain below; nothing built or run) · **Found:** 2026-12-01,
merging upstream: commit `9fac78d44d` changes the JNI function that the fork replaced · **Blocked by:** nothing ·
**Blocks:** none. It should precede US-030, which records what this C++ answers and requires the Rust code to answer
the same

## Story
As a user of a JavaFX application on Windows,
I want Glass to skip a clipboard or drag file list entry whose name is not terminated,
so that another program cannot make the application read memory outside the list, show it as a format name, or crash.

## Problem
Paths are relative to `modules/javafx.graphics/src/main`.
- `gwin_clipboard_pop_mimes` (`native-glass/win/GlassClipboard.cpp:1578`) is the FFM successor of the JNI function
  `WinSystemClipboard.popMimesFromSystem`. It expands a `FileGroupDescriptorW` or `FileGroupDescriptor` into one
  format name per file.
- It reads each file name with `_bstr_t(pdata->fgd[k].cFileName)` (`:1686-1688`), which scans to a NUL with no bound.
  The check before it, `isInternalAddress` (`:476-479`, called at `:1665`), bounds the fixed-size entry and not the
  scan. `BinaryChunk::Load` (`:448-474`) maps the sender's memory block as it is and adds no terminator.
- An entry whose 260-character name holds no NUL makes the scan run into the next entry, or past the end of the block
  for the last entry. The characters read go into the format name (`:1693`) and back to Java, where
  `QuantumClipboard.getContentTypes` makes a public `DataFormat` of it.
- The input comes from any other program of the same desktop: it puts such a descriptor on the clipboard, or drags an
  OLE data object that carries one over a JavaFX window.
- The path from the public API: `Clipboard.getContentTypes`, `hasContent` and `hasString`, and the same on a
  `Dragboard`, when another program owns the data (`SystemClipboard.getMimeTypes`, then
  `WinSystemClipboard.mimesFromSystem`, then `gwin_clipboard_pop_mimes` on the toolkit thread).
  `TextInputControl.paste` calls `hasString`, so a paste into any text field reaches it.
- The Java side (`java/com/sun/glass/ui/win/WinClipboardCalls.java:432-448`) only parses the finished block, so a
  check in Java cannot stand in for the fix. The Rust crate of Glass has no clipboard code.
- Upstream's fix, commit `9fac78d44d`, has four hunks in the JNI function:
  - it measures the name with `wcsnlen_s` or `strnlen_s`, bounded by `MAX_PATH`, and skips an entry with no NUL
    inside the field;
  - it removes the three formats the list stands for (`message/external-body`, `ms-stuff/file-descriptor-unicode`
    and `ms-stuff/file-descriptor`) only once an entry has been accepted, not as soon as the size check passes;
  - it stops after the first list (wide, then ANSI) that gave an accepted entry, not after the first list that
    passed the size check.
- Not checked: whether the read past the last entry leaves the sender's memory block in practice. That depends on
  how far the allocation was rounded up.

## Requirement
1. `gwin_clipboard_pop_mimes` never reads a descriptor file name beyond its `MAX_PATH` field. An entry whose name has
   no NUL inside the field gives no format name.
2. The function answers what upstream's answers after `9fac78d44d` in every case: the three formats named above stay
   in the list when no entry is accepted, and the ANSI list is tried when the wide list gave no entry.

## Constraints
- The prototype of `gwin_clipboard_pop_mimes` and `GLASS_WIN_ABI_VERSION` (7) stay as they are. The function's comment
  in `native-glass/win/glass_win_api.h` (`:2326-2335`) is corrected to the new behaviour.
- A test does not replace what is on the real system clipboard of the machine it runs on. A hook that a test needs is
  a `gwin_test_*` function of the `glass_test` build only, which does not move the ABI version.
- Windows only. No robot test, and nothing under `tests/system` is run by a session.

## Acceptance criteria
1. **The bad entry is skipped:** a test in the `javafx.graphics` module tests on Windows offers a descriptor, wide and
   ANSI, and checks the format names that come back:
   - one entry whose name has no NUL: no `message/external-body;access-type=clipboard;...` format for it, and the
     three formats the list stands for are still listed;
   - a bad entry beside a good one: only the good entry's format;
   - a wide list with bad entries only beside a good ANSI list: the ANSI entries.
2. **The test can fail:** on the unfixed function the test fails. An unterminated entry that is followed by another
   entry shows the read past its field in the name that comes back, so the read is caught and not only the changed
   list.
3. **Same as upstream:** the function is compared with `git show 9fac78d44d`, hunk by hunk, and every difference is
   explained.
4. **Nothing else changes:** the `javafx.graphics` module tests on Windows give their counts of before plus the tests
   this story adds; `java buildtools/CheckNoJni.java .` passes; `submit.yml` is green.
5. **For the owner:** `tests/system` `test.javafx.scene.input.ClipboardTest` on Windows.

## Definition of Done
- All acceptance criteria met, logs kept, results stated here.
- Status set to ✅ Done with the date and the PR, and the row moved to the done table of `backlog/README.md`.
- Changes left in the working tree / a review branch — **no commits, merges or PRs without
  explicit approval from the repository owner.**
