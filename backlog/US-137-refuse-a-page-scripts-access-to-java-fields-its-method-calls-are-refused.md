# US-137 — Refuse a page script's access to Java fields that its method calls are already refused

## In short
- **Problem:** An application can hand a Java object to a web page, whose script may then call its methods and read
  or write its public fields. Method calls are checked: `ClassLoader`, `Module`, `Runtime`, `System`, the reflection
  and security packages, and packages not open to JavaFX are refused. Field reads and writes skip these checks, so a
  script, which can be remote content, can read and overwrite fields that the method check exists to protect.
- **Seen failing?** No. Read from the code. Upstream fixed it as a security fix (JDK-8383209), which could not be
  merged because the fork replaced the JNI code it changes.
- **Goal:** A field read or write is refused wherever upstream refuses it.
- **Done when:** A test that reads and writes such a field gets nothing and changes nothing, and fails before the fix.
- **Order:** High: an upstream security fix the fork lacks. Can start now; Java only, no new WebKit library. It
  changes the method US-134 looks into.

**Status:** 📋 Ready (filed 2026-12-02 from the merge of upstream up to `94168cc51f`; read: `git show a042bd6216`,
`LiveConnectNative.java:66-72`, `:214-273`, `:382-406` and `:531-600`, `Utilities.java:50-158`, `MethodHelper.java`,
`bridge/java/jsc/JavaFieldJSC.cpp:69-210`, `bridge/java/JavaBridgeUtility.cpp:270-283`,
`webkit_java_api_bridge.h:535-556`, `FFM-ABI-CONTRACT.md` §13.3, `LiveConnectParityTest.java:174-230`; nothing built
or run) · **Found:** 2026-12-01, merging upstream: commit `a042bd6216` changes JNI code that the fork replaced ·
**Blocked by:** nothing · **Blocks:** none. It overlaps US-134 in `LiveConnectNative.fieldSet`

## Story
As a JavaFX app developer who exposes a Java object to a page,
I want a script's read or write of a Java field to pass the same checks as its method calls,
so that page content cannot read or overwrite fields of classes and packages that it is not allowed to call.

## Problem
Paths are relative to `modules/javafx.web/src/main`, Java under `java/com/sun/webkit` and C++ under
`native/Source/WebCore/bridge/java`.
- `LiveConnectNative.fieldGet` (`dom/LiveConnectNative.java:531-564`) and `fieldSet` (`:567-600`) go straight to
  `Field.get*` and `Field.set*`. The class comment (`:66-72`) and `webkit_java_api_bridge.h:545-547` say that this was
  deliberate, because the JNI code did the same, and that the check "belongs to whoever revisits the security model".
  Upstream has now revisited it.
- `Utilities` holds the refusal lists (`CLASSES_REJECT_LIST` `:75-80`, `PACKAGES_REJECT_LIST` `:83-89`) and applies
  them to methods only (`fwkInvokeWithContext` `:109-125`, through `isInvocationPermitted`). `MethodHelper.invoke`
  makes the module check, for methods only.
- For a field, only the JDK's own reflection check is left, with `javafx.web` as the caller. It admits a public field
  of a public class in a package that is exported to named modules only, such as `com.sun.prism`. Upstream's
  module check refuses that.
- The path from the public API: `WebEngine.executeScript` and `JSObject.setMember` expose an object. A script's
  `obj.field` goes through `runtime_object.cpp:111-112`, `JavaField::valueFromInstance`
  (`jsc/JavaFieldJSC.cpp:102-146`) and the `field_get` slot to `fieldGet`. A write goes through
  `runtime_object.cpp:204-206`, `JavaField::setValueToInstance` (`:203`) and the `field_set` slot to `fieldSet`.
- The fields come from `getClass().getFields()`: every public field, static ones included, of the object's class and
  its supertypes. The same holds for every object the script reaches through the result of a method or the value of a
  field.
- Upstream's fix, commit `a042bd6216`:
  - `Utilities.checkFieldAccess` refuses every field of `java.lang.Class`, of the four listed classes and of the five
    listed packages;
  - `ReflectionHelper.get` and `set` (the renamed `MethodHelper`) refuse a class whose package is neither exported to
    all modules nor open to `javafx.web`;
  - the refusal is thrown into the script.
- A failed field access in the fork is contained and logged: a read gives `null` or zero, a write does nothing. This
  is a recorded difference from the JNI build (`modules/javafx.web/FFM-ABI-CONTRACT.md` §13.3), pinned by
  `LiveConnectParityTest.fieldAndArrayFailuresAreLoggedAndContained`.

## Requirement
1. The `field_get` and `field_set` upcalls refuse the fields upstream refuses after `a042bd6216`:
   - any field of `java.lang.Class`;
   - any field whose declaring class is in the class refusal list of `Utilities`, or whose package is in its package
     refusal list;
   - any field whose declaring class is in a package that is neither exported to all modules nor open to
     `javafx.web`.
2. A refused access neither reads the field nor changes it. It behaves as every other failed field access of the
   fork: contained and logged, as §13.3 of the contract records.
3. The two comments that call the missing check deliberate, in `LiveConnectNative.java` and in
   `webkit_java_api_bridge.h`, state the new rule.

## Constraints
- Java only: the `field_get` and `field_set` slots, `WKJ_ABI_VERSION` (1) and the C++ code stay as they are, and the
  released `jfxwebkit` library keeps working. The comment of requirement 3 is the only edit in a C++ header.
- Upstream throws the refusal into the script, and the fork keeps field failures contained (requirement 2). That
  difference stays recorded in §13.3; changing it is not part of this story.
- `dom/LiveConnectNative.java` has 1,013 lines, over the limit of 900. This story does not leave it longer.
- Method calls keep going through `Utilities.fwkInvokeWithContext` unchanged. Array access is not changed: upstream
  did not change it.
- US-134 investigates `fieldSet`. Whichever of the two lands second runs the other's tests again.
- No robot test and nothing under `tests/system`.

## Acceptance criteria
1. **Refused:** the binding tests (`WebKitLiveConnectTest`, run with `-Djfx.web.skipFfmTests=false`) call `field_get`
   with a public field of each refused kind: a class of the class list, a package of the package list, and a package
   exported to named modules only. It returns 0 and leaves the value invalid. They call `field_set` with a public field
   that is not final of a package exported to named modules only: it returns 0 and the field keeps its value. The
   public fields of the other two kinds are all final in the JDK, so a write to them fails without the check too.
2. **The tests can fail:** each new case fails once on a scratch copy without the check.
3. **End to end:** a `default-test` case (with `-Djfx.web.skipTests=false` and the released library) lets a script
   read and write a refused field of a bound object: the script reads `null` or zero, the field is unchanged, and
   `liveconnect.field_get` and `liveconnect.field_set` are logged.
4. **Nothing else changes:** the existing field cases of `WebKitLiveConnectTest`, `LiveConnectParityTest` and
   `JavaScriptBridgeTest` pass unchanged; the web module's `default-test` gives its per-class counts of before plus the
   tests this story adds; `java buildtools/CheckNoJni.java .` passes; `submit.yml` is green.

## Definition of Done
- All acceptance criteria met, logs kept, results stated here.
- Status set to ✅ Done with the date and the PR, and the row moved to the done table of `backlog/README.md`.
- Changes left in the working tree / a review branch — **no commits, merges or PRs without
  explicit approval from the repository owner.**
