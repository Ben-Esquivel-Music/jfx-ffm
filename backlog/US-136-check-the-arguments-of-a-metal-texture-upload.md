# US-136 — Check the arguments of a Metal texture upload, and bring in what upstream fixed with it

## In short
- **Problem:** On macOS the Metal renderer copies pixels into a texture from a rectangle its caller names, unchecked.
  A rectangle that does not fit makes it draw memory beyond the pixels, or write outside the texture. An application
  can cause this with a `PixelBuffer` that reports a wrong changed area, and a read-only pixel buffer crashes the JVM.
  Direct3D and OpenGL refuse such a rectangle with an exception.
- **Seen failing?** No. Read from the code. Upstream fixed it as a security fix (JDK-8389176) with a follow-up
  (JDK-8391652). Neither could be merged, because the fork rewrote this code for FFM.
- **Goal:** Metal refuses what the other renderers refuse, and the rest of the two upstream commits is in the fork.
- **Done when:** Tests on the Mac upload with bad rectangles and with a read-only buffer, get the refusal and no
  crash, and fail on the unfixed code.
- **Order:** High: an upstream security fix the fork lacks. Can start now. Needs the Mac.

**Status:** 📋 Ready (filed 2026-12-02 from the merge of upstream up to `94168cc51f`; read: `git show a895299537`,
`git show 7a0749d289`, `MTLTexture.java:135-219`, `MTLTextureCalls.java:180-317`, `MTLNative.java:458-463`,
`MTLResourceFactory.java:292-297`, `MTLRTTexture.java:117-171`, `prism_mtl_api.h:190-198`, `prism_mtl_api.m:254-266`,
`MetalTexture.m:62-80` and `:170-209`, `BaseTexture.java:328-390`, and the caller chain below; nothing built or run) ·
**Found:** 2026-12-01, merging upstream: commits `a895299537` and `7a0749d289` change JNI code that the fork replaced ·
**Blocked by:** nothing · **Blocks:** none

## Story
As a user of a JavaFX application on macOS,
I want the Metal renderer to refuse a texture upload whose rectangle does not fit the source or the texture,
so that an application's wrong pixel data cannot make it draw memory that is not the image, write outside a texture,
or crash.

## Problem
Paths are relative to `modules/javafx.graphics/src/main`, Java under `java/com/sun/prism/mtl` and C under
`native-prism-mtl`.
1. **No argument check in Java.** `MTLTexture.update(Buffer, ...)` (`MTLTexture.java:198-219`) goes straight to the
   upload. `D3DTexture` (`:147`) and `ES2Texture` (`:660`) first call `BaseTexture.checkUpdateParams`, which throws
   `IllegalArgumentException` for a destination outside the texture's content, a negative origin, a size that is not
   positive, a stride that does not fit, a format that differs from the texture's, and a buffer with too little data.
2. **No argument check in C.** `mtl_texture_update` (`prism_mtl_api.h:190-198`, `prism_mtl_api.m:254-266`) receives
   no source length and forwards to `MetalTexture` (`MetalTexture.m:62-80`, `:170-209`), which copies rows from
   `pixels + srcy * scanStride + srcx * pixelSize` and blits to the destination with no bound. The byte count
   `pixelSize * w * h` is an `unsigned int` and wraps for a large region.
3. **The fork's own guard covers part of it.** `MTLTextureCalls.SourceRows` (`MTLTextureCalls.java:226-317`) hands the
   C a copy of the rows of a heap array, padded with zeros where they lie outside the array. It does not cover:
   - a direct buffer, whose raw address is passed (`:183-185`);
   - a heap buffer without an accessible array, such as a read-only one, in a format that is uploaded unconverted
     (`INT_ARGB_PRE`, `BYTE_BGRA_PRE`, `BYTE_ALPHA`, `FLOAT_XYZW`): the C gets a NULL address
     (`MTLNative.java:458-463`), on the first upload, with a correct rectangle;
   - a negative source x, or an offset past 2 GiB (`:218-221`);
   - anything about the destination.
4. **Wrong pixels for part of a 3-byte or 1-byte image.** The `BYTE_RGB` and `BYTE_GRAY` conversions
   (`MTLTexture.java:135-190`) read a packed region from index 0 and ignore the source origin and the row stride.
5. **The texture size limit is ignored.** `MTLResourceFactory.getMaximumTextureSize` (`:292-297`) returns 16384. The
   other renderers lower their limit to `prism.maxTextureSize`, 4096 by default.
6. **The follow-up is missing too.** Upstream's `7a0749d289` (JDK-8391652, "Snapshot test failures after
   JDK-8389176") makes `MTLRTTexture.getPixels()` return null, implements `readPixels(Buffer, x, y, w, h)` for the
   full content, and reads back into a byte or an int buffer with size checks. In the fork `MTLRTTexture.java:117-133`
   still returns the whole pixel array and `:169-171` throws `UnsupportedOperationException`.

The path from the public API: an application shows a `WritableImage` over a `PixelBuffer` and calls
`PixelBuffer.updateBuffer` with a callback. The `Rectangle2D` the callback returns is not clipped
(`PixelBuffer.java:188-203`). On the next frame `BaseResourceFactory.getCachedTexture` (`:248-251`) passes it to
`Texture.update`. Under Direct3D and OpenGL that throws. Under Metal it reaches `mtl_texture_update`.

Upstream's `a895299537` adds the Java check, a C check against the real length of the source and the real size of the
texture, the corrected conversion, and the limit. What a Metal blit does with a destination outside the texture was
not observed.

## Requirement
1. Every `Texture.update` on a Metal texture that `BaseTexture.checkUpdateParams` refuses is refused the same way,
   before any native call.
2. No upload reads outside its source, measured by the real length of the array or buffer, or writes outside the
   texture, whoever calls it. A heap buffer without an accessible array, in a format that is uploaded unconverted, is
   not uploaded and does not crash; upstream skips it without an exception.
3. A `BYTE_RGB` or `BYTE_GRAY` upload of part of an image, with a source origin and a row stride, uploads the pixels of
   that part.
4. The maximum texture size of Metal honours `prism.maxTextureSize` as Direct3D and OpenGL do.
5. The read-back of a render texture works as upstream's does after `7a0749d289`, so that a snapshot larger than the
   maximum texture size gives the right pixels.

## Constraints
- Both upstream commits land together: the second repairs snapshot failures that the first causes.
- A change to a prototype in `prism_mtl_api.h`, or a new export, moves `PRISM_MTL_ABI_VERSION` and
  `MTLNative.ABI_VERSION` together (both are 1).
- Requirement 4 changes what a user gets: on macOS an image between 4096 and 16384 pixels wide or tall is then drawn
  in tiles, as on the other platforms. That is upstream's behaviour.
- Requirements 1 and 3 change pinned golden steps (`mtl-golden-1a6788cc4d.txt:341-344` and `:555-556`). The
  `upload.rgb.*` steps use a row stride of 29 bytes, which is not a multiple of 3: requirement 1 refuses them, so the
  corpus step itself changes. The `upload.gray.*` steps pass the check and their pixels move with requirement 3. Each
  changed step is named with its reason, and every other step stays byte-identical.
- `MTLTextureUploadCopyTest` (`:130-151`) pins that negative origins and offsets past 2 GiB are passed through
  unchanged. It is revised with the reason stated, not deleted.
- Rendering and golden checks need the owner's Mac. Code that loads no native library (`SourceRows`) can be tested on
  Windows and Linux.
- No robot test, and nothing under `tests/system` is run by a session.

## Acceptance criteria
1. **Refused, not copied:** tests on the Mac, through Prism with no window, call `Texture.update` on a Metal texture
   with a destination outside the content, a negative source origin, and a source smaller than the region, from a
   direct buffer and from a heap array. Each ends with the `IllegalArgumentException` that Direct3D and OpenGL give, no
   copy, and no `hs_err_pid*` file.
2. **Read-only buffer:** an `INT_ARGB_PRE` upload from a read-only heap buffer makes no upload, throws nothing and
   does not crash.
3. **Part of an image:** a `BYTE_RGB` and a `BYTE_GRAY` upload with a source origin above 0 and a row stride wider
   than the region draw the expected pixels.
4. **Limit:** `getMaximumTextureSize()` is 4096 by default and 16384 with `-Dprism.maxTextureSize=0`.
5. **Snapshot:** a snapshot larger than 4096 pixels on Metal has the right pixels.
6. **The tests can fail:** each negative test fails once on a scratch copy without its check.
7. **Nothing else changes:** the `javafx.graphics` module tests on the Mac give their counts of before plus the tests
   this story adds; `MTLGoldenRenderTest` passes with only the named steps changed; `java buildtools/CheckNoJni.java .`
   passes; `submit.yml` is green on the macOS jobs.
8. **For the owner:** the robot tests on the Mac under Metal, as for US-001b.

## Definition of Done
- All acceptance criteria met, logs kept, results stated here.
- Status set to ✅ Done with the date and the PR, and the row moved to the done table of `backlog/README.md`.
- Changes left in the working tree / a review branch — **no commits, merges or PRs without
  explicit approval from the repository owner.**
