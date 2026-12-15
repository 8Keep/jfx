# OpenJFX fork and patch queue

Use [8Keep/jfx master](https://github.com/8Keep/jfx/tree/master) for development and integration with [8Keep/jme-jfx master](https://github.com/8Keep/jme-jfx/tree/master). The [Wayland build instructions](apps/toys/Wayland/README.md) cover the optional GTK and EGL backend. The [jME transfer guide](https://github.com/8Keep/jme-jfx/blob/master/docs/gpu-transfers.md) describes the separate Prism patch used by the shared-texture experiment.

The integrated renderer work starts at [openjdk/jfx ae43fee68](https://github.com/openjdk/jfx/commit/ae43fee68f9972e617875bdcf723da0b7b7f0f2a). The older feature and series branches are historical checkpoints. Keep ongoing changes on the fork’s `master`. For upstream review, extract individual commits against the current OpenJFX base.

**Start with GTK Robot and failed platform startup.** Both are reproducible on stock OpenJFX. They touch separate code and can be reviewed concurrently.

## Standalone patches


Each branch has exactly one commit on the upstream base. The hash links show only that patch. The same changes have different hashes when replayed in the integration series.

| Wave | Branch and diff | Review decision |
| --- | --- | --- |
| 1A | [`fix/gtk-robot-xtest`](https://github.com/8Keep/jfx/tree/fix/gtk-robot-xtest) · [3df736c0e](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...3df736c0e8ed38c496c092ba1946e3880280a360) | Lead with the GTK fix. A rejected Robot call still moves the real pointer. |
| 1B | [`fix/platform-failed-startup`](https://github.com/8Keep/jfx/tree/fix/platform-failed-startup) · [4eb1d19b4](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...4eb1d19b474314f2bb484b7c902ce33933ca1fb5) | Submit alongside 1A. A failed display connection leaves Platform.exit waiting for a callback that will never run. |
| 2A | [`fix/es2-window-change`](https://github.com/8Keep/jfx/tree/fix/es2-window-change) · [1b3fbf156](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...1b3fbf1561cd91ba35b200c20949cdfd7ad025e4) | Follow with the ES2 drawable lifecycle fix. No startup changes required. |
| 2B | [`fix/quantum-renderer-startup`](https://github.com/8Keep/jfx/tree/fix/quantum-renderer-startup) · [98ecf5b00](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...98ecf5b004193f281efa6440f82f5d98dea5190e) | Review after 1B. This is a separate failure during renderer setup. The two fixes cover consecutive steps of the failure path. |
| Hold | [`fix/wgl-pixel-format`](https://github.com/8Keep/jfx/tree/fix/wgl-pixel-format) · [2d5ba9594](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...2d5ba959405aed627c6bc5553d67d2db8b571442) | Validate scene replacement on a Windows ES2 desktop first. No dependency on Wayland or Mesa. |
| Hold | [`perf/wgl-bgra-readback`](https://github.com/8Keep/jfx/tree/perf/wgl-bgra-readback) · [8d0dd4696](https://github.com/8Keep/jfx/compare/ae43fee68f9972e617875bdcf723da0b7b7f0f2a...8d0dd46969d8e07b0ef77f2a854f3b44436e2b7a) | Measure readback and verify pixel equivalence on Windows before proposing a performance change. |

## Review notes and test cases

### 1A · Stop Robot input after an XTest failure

Throwing a JNI exception leaves native control flow running. GTK's `_mouseMove` still called `XWarpPointer`, which works without XTest. Return from all six input entry points on failure and check the extension version query. Screen capture and public Robot APIs are unchanged.

On Xvfb with XTEST disabled the original raised an exception **and** moved the pointer from (640, 450) to (0, 0). The fixed build kept it at (640, 450). The normal server still allowed movement. Use a private X server because the test moves the pointer.

### 1B · Return from Platform.exit after display initialization fails

The toolkit did not reach its startup callback, so nothing released the startup latch. Mark failed startup before waking waiters, remove the listener, prevent scheduling unreachable work and propagate the original failure. The test launches GTK and Prism SW without DISPLAY. It requires the startup exception, successful return from exit and rejection of later work. The old child timed out after 15 seconds.

The review should check concurrent startup, exit while startup is pending and normal implicit and explicit exit. This patch does not add a restart API. The existing concurrent and both exit tests passed. An exit racing the failure still deserves separate review.

### 2A · Retire the ES2 swap chain when the native handle changes

The same PresentableState can describe a new native window. Reassigning the drawable in createGraphics lost the old native resource. Detect the change before locking the retained texture, allowing PresentingPainter to dispose the old chain through its normal path. No new GL calls are required for an unchanged window.

The GLX test supplies two real windows and checks both unchanged and changed handles. The old implementation returned false for the changed handle. The new one requests recreation. The test verifies the lifecycle decision, not a measured native memory reduction. Check disposal against [the earlier current-context change](https://github.com/openjdk/jfx/pull/2159) before integration.

### 2B · Propagate a failure after a successful Prism probe

A throwing RenderJob skips its completion listener. The render thread, FX thread and startup caller must all reach a terminal state. The patch propagates failure across both waits, queues Glass termination and handles a missing pulse timer. A test-only pipeline under graphics shims probes successfully and throws during resource factory creation. The headless child timed out before the fix. It now receives the simulated cause and exits.

The test isolates this failure from 1B. The renderer change can be tested alone. Land 1B first so a caller's finally block can safely call Platform.exit. Review cleanup ordering on macOS and Windows event loops and with embedding before integrating.

## Reproduce the focused tests

The checked runs used Linux x64 and JDK 25 with the repository Gradle wrapper. Build the SDK and test shims from the same revision. Omit `-PTEST_ONLY=true` on a fresh checkout or after changing shims. A stale shim directory can silently exercise old production classes.

```sh
bash gradlew sdk
bash gradlew -PFULL_TEST=true -PUSE_ROBOT=true :systemTests:test \
  --tests test.robot.javafx.scene.GtkRobotMouseMoveTest \
  --tests test.com.sun.javafx.application.PlatformStartupFailureTest \
  --tests test.com.sun.javafx.application.RendererStartupFailureTest \
  --tests test.com.sun.javafx.application.ConcurrentStartupTest \
  --tests test.com.sun.javafx.application.PlatformStartupImplicitTest \
  --tests test.com.sun.javafx.application.PlatformStartupExplicitTest \
  --tests test.com.sun.prism.ES2SwapChainTest
```

Run the group on the fork’s `master`. When testing an extracted change, select its test only. To reproduce the missing XTest case with xvfb-run installed, use a separate display.

```sh
xvfb-run -a -s '-screen 0 1280x900x24 -extension XTEST -nolisten tcp' \
  bash gradlew -PFULL_TEST=true -PUSE_ROBOT=true :systemTests:test \
  --tests test.robot.javafx.scene.GtkRobotMouseMoveTest --rerun
```

The ES2 test skips when Prism selects software. On an X11 test desktop with Mesa software GL, use an init script to select GLX in the test JVM only.

```groovy
// glx.gradle
allprojects {
    tasks.withType(Test).configureEach {
        systemProperty 'prism.forceGPU', 'true'
        systemProperty 'prism.order', 'es2'
    }
}
```

```sh
GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=true bash gradlew \
  -PFULL_TEST=true --init-script glx.gradle :systemTests:test \
  --tests test.com.sun.prism.ES2SwapChainTest
```

The normal Gradle group passed six tests and skipped ES2. Separate Gradle runs passed the GLX test and the XTest-disabled Robot test with no skips. Applying the four standalone patches in reverse order produced exactly the tree of the combined fixes branch.

## Full integration sequence

The following commits are in the history of the fork’s `master`. Submit each independent fix separately. When a fix lands upstream, omit it from any later submissions.

| # | Commit | Scope |
| --- | --- | --- |
| 1 | [`ef8952779`](https://github.com/8Keep/jfx/commit/ef89527792a281f7ebfc61598a078ba3d7af08e8) Stop GTK Robot input when XTest is unavailable | Standalone 1A |
| 2 | [`898ab3fec`](https://github.com/8Keep/jfx/commit/898ab3fecae3d839daeea7f2d3af5c507546e206) Avoid waiting for the FX thread after toolkit startup fails | Standalone 1B |
| 3 | [`dfd7189ae`](https://github.com/8Keep/jfx/commit/dfd7189ae91a3913b8bcf73918117ee896a53a48) Propagate resource factory failures to the JavaFX startup caller | Standalone 2B |
| 4 | [`08c818a1e`](https://github.com/8Keep/jfx/commit/08c818a1eb744751bb83f89d43b4560dbcb10a0a) Retire an ES2 swap chain when its native window changes | Standalone 2A. End of the four-fix test branch. |
| 5 | [`53380e76d`](https://github.com/8Keep/jfx/commit/53380e76dbb05e2a08ae7f08d6d776d5bdfadd22) Prototype opt-in GTK Wayland windows with Prism software rendering | Wayland design discussion. Software-only checkpoint. |
| 6 | [`d520aa60d`](https://github.com/8Keep/jfx/commit/d520aa60d631873c2bdbd77209e02d5a760e25e4) Present Prism ES2 frames on a GTK Wayland EGL subsurface | Requires 5 and the lifecycle fixes. EGL checkpoint. |
| 7 | [`b6e56a937`](https://github.com/8Keep/jfx/commit/b6e56a937fcda932a8747e0f2a7f703e1fb493ff) Reuse a compatible WGL pixel format when replacing a scene | Separate Windows candidate. |
| 8 | [`312a51720`](https://github.com/8Keep/jfx/commit/312a517200e042add6cc5308a8a64e06558cfa6d) Release Windows ES2 context and bootstrap resources on shutdown | Uses the new factory disposal hook in 6. Hold for Windows validation. |
| 9 | [`6cd37ca45`](https://github.com/8Keep/jfx/commit/6cd37ca4512e622f1ec64e15af038f8a62d72e8c) Use desktop BGRA readback on the live WGL context | Separate Windows performance candidate. |
| 10 | [`03614cec1`](https://github.com/8Keep/jfx/commit/03614cec19473c202600447fe2bdde05ea6fc4fa) Check the selected ES2 driver in the optional Mesa Zink experiment | Fork-only driver diagnostic. |
| 11 | [`97fa71ff5`](https://github.com/8Keep/jfx/commit/97fa71ff51d63b432c92e60b6e98d0f135a86377) Use the active Mesa WGL provider for the Windows Zink experiment | Fork-only Windows Mesa integration. Requires 7, 8 and 10. |
| 12 | [`36a4637fd`](https://github.com/8Keep/jfx/commit/36a4637fd459abdbbd9b421087c9c840f7f7da3e) Pango wrapping | Check wrapped RTL text with TextNodeTest on Linux. Measure shaping cost on long paragraphs. |
| 13 | [`3ada39b95`](https://github.com/8Keep/jfx/commit/3ada39b9502270d9a35a1090ec79956d3a5249da) Pixel buffer state | Verify positions, limits, marks and strided copies with ConverterTest. Pixel data ownership still needs synchronization. |
| 14 | [`4f2cb9681`](https://github.com/8Keep/jfx/commit/4f2cb9681d91b5eef69a0fff7c12c53f08bb91a3) Software rectangle fills | Check negative scales, clipping, gradients and image patterns. The measured benefit is lower allocation. |
| 15 | [`4ebbbed70`](https://github.com/8Keep/jfx/commit/4ebbbed7025fa0c0a32568da94bda632c3bbb1cb) Glyph direction analysis | Exercise both RTL directions, mixed scripts and directional controls. Only printable ASCII in LTR paragraphs takes the shortcut. |
| 16 | [`cf6f3bb6d`](https://github.com/8Keep/jfx/commit/cf6f3bb6ddfce856eace342c00d2ee85daf49d54) Label clipping | Check truncation, ellipsis and mixed-direction text independently of the glyph change. |
| 17 | [`aed914a42`](https://github.com/8Keep/jfx/commit/aed914a42d05a2ea55c2d4fafe249cc4b567d6d7) Embedded scene resize | Independent fix. An equal-area resize still changes the stride. Check both directions on SW and ES2. |
| 18 | [`af1cd4b61`](https://github.com/8Keep/jfx/commit/af1cd4b612669385c17c646f2bad15ad2ec35d01) Embedded scene transfer | Follow 17. The host copies from a packed software surface under the render lock. Window uploads remain queued. |

### Graphics and controls regression checks

For commits 12–16, use the graphics unit test toolkit and the real toolkit in the system tests. Run the system tests on a desktop or a private display.

```sh
bash gradlew :graphics:test \
  --tests test.com.sun.javafx.image.ConverterTest \
  --tests test.javafx.scene.image.PixelFormatTest \
  --tests test.javafx.scene.image.PixelBufferTest \
  --tests test.javafx.text.TestGlyphLayoutBreakRuns
bash gradlew -PFULL_TEST=true :systemTests:test --tests test.javafx.scene.text.TextNodeTest
```

### Embedded scene checks

For 17 and 18, run the real-toolkit test on a desktop or virtual display.

```sh
bash gradlew -PFULL_TEST=true :systemTests:test \
  --tests test.com.sun.javafx.tk.quantum.EmbeddedScenePixelsTest
```

Exercise both software Prism and ES2. The resize regression also affects the stock JavaFX 25 host path. Compare the second change against 17 alone and check partial repaints, host-owned buffers, scale changes and the lifetime of the underlying pixel array. The [jME test instructions](https://github.com/8Keep/jme-jfx/blob/master/docs/gpu-transfers.md#embedded-javafx-hud) exercise the fork as a consumer.

### Wayland review boundary

* [`series/wayland-sw`](https://github.com/8Keep/jfx/tree/series/wayland-sw) adds opt-in GTK windowing and software presentation. X11 stays the default. Review the backend selection contract, GTK versions, synchronous callback lifetimes, input and scale handling first.
* [`series/wayland`](https://github.com/8Keep/jfx/tree/series/wayland) adds EGL independently of Zink. Review GTK display ownership, surface recreation, the swap interval and render-lock ordering. The persistent texture still incurs a final draw or resolve. Avoid claims about zero-copy presentation through the compositor.
* The [Weston harness](apps/toys/Wayland) checks five distinct frames before a JavaFX snapshot, at 1×, 2× and 2× with JavaFX HiDPI disabled. The SW checkpoint passed 15 checks. The EGL checkpoint passed 30 across SW and ES2. The full experiment passed 45 across SW, ES2 and Zink on software drivers. The inherited-socket fallback also passed.

Discuss native Wayland on openjfx-dev before proposing these features. Resolve mixed-scale moves during rendering, popup placement, transparent stages, input methods, accessibility, device loss and embedding. Confirm behavior on physical GPUs and multiple compositors before proposing a default change.

### Windows and Zink review boundary

The x64 DLL cross-compiled with MinGW. Thirteen JNI exports matched the generated headers and 34 GL/WGL functions matched Mesa's export list. A mock tested 1,000 same-window recreations, mismatch rejection and retry. The scene replacement test also ran under Linux GLX to verify its test logic. None of these establish Windows driver behavior.

Build the optional Windows pipeline with `gradlew.bat -PINCLUDE_ES2=true sdk`. Run [WinES2SceneChangeTest.java](https://github.com/8Keep/jfx/blob/fix/wgl-pixel-format/tests/manual/graphics/WinES2SceneChangeTest.java) with `-Dprism.order=es2 -Dprism.verbose=true` on an unlocked Windows desktop, first on stock WGL. Check for pixel format errors and verify every replacement. For the BGRA candidate, compare asymmetric red/blue and translucent pixel values against baseline and measure snapshot CPU time and frame-time percentiles at the same resolution. Readback performance and normal window presentation are different measurements.

Keep the [Zink launcher and Windows dispatch experiment](apps/toys/Wayland) on the fork. Mesa translates OpenGL into Vulkan. This series does not implement a native Prism Vulkan pipeline. Linux validation used software drivers. No native Windows, physical GPU or full cross-platform suite result is claimed.

## Before opening a PR

1. Follow [CONTRIBUTING.md](https://github.com/openjdk/jfx/blob/ae43fee68f9972e617875bdcf723da0b7b7f0f2a/CONTRIBUTING.md) and the [review policy](https://github.com/openjdk/jfx/blob/ae43fee68f9972e617875bdcf723da0b7b7f0f2a/README-code-reviews.md). Discuss scope on openjfx-dev. Check JBS for an existing issue for each independent change or obtain one. The local commit subjects are working descriptions.
2. Rebase just the intended branch on current upstream master. Re-run its regression test before and after the patch. Verify the fork's Actions results and include the exact test environment. The full suite and non-Linux runs are still outstanding.
3. Confirm contributor eligibility, OCA status and compliance with the [OpenJDK Interim AI Policy](https://openjdk.org/legal/ai) referenced in the [PR template](https://github.com/openjdk/jfx/blob/ae43fee68f9972e617875bdcf723da0b7b7f0f2a/.github/pull_request_template.md). These patches were prepared with AI assistance and require human review. No contributor attestations have been made.
4. Use the exact JBS title and seven-digit issue number for the upstream PR. Keep each initial PR to one commit with its own test. This queue does not allocate issue IDs or open PRs.
