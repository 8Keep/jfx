# OpenJFX on Wayland with optional Vulkan through Mesa Zink

This is an experimental patch for OpenJFX 28 at [7283977d](https://github.com/openjdk/jfx/commit/7283977dc4a36b768e92fff07bf87547bbe3b9d3). The Linux implementation runs JavaFX stages as native GTK 3 Wayland clients. It preserves X11 as the default and also supports Prism software rendering. Zink translates OpenGL draws into Vulkan commands. JavaFX continues to use the Prism ES2 shaders and resource model.

## Try it on Linux

In the unpacked x86-64 test kit, use JDK 25 or later with GTK 3.24, EGL 1.5, Wayland and the normal JavaFX desktop libraries. The included JavaFX modules are base, graphics and controls. Use a Wayland desktop and run one command at a time.

```sh
bash run.sh es2
bash run.sh sw
bash run.sh zink --stress --check-size
```

Each run opens a test window and exits automatically. The script unsets DISPLAY for the child process. The stress run uses two windows, animates objects, resizes, replaces a scene on a visible stage and repeatedly hides and shows a stage. Use `--check-size` on a floating desktop where the compositor honors programmatic resizes. A tiling or kiosk compositor can override sizes.

The Zink run needs a Mesa build containing Zink and a working Vulkan driver. Check the full Renderer line for the device name. A renderer containing llvmpipe or lavapipe uses the CPU. The kit contains no drivers, JDK or native Windows binaries.

For an existing application in the test kit directory, use these flags and supply its classpath or application module.

```sh
GDK_BACKEND=wayland java --module-path lib --add-modules javafx.controls \
  --enable-native-access=javafx.graphics -Djava.library.path=lib \
  -Dprism.order=es2,sw -Dprism.verbose=true -cp my-app.jar example.Main
```

For a strict Vulkan-through-Zink run, set GALLIUM_DRIVER=zink and MESA_LOADER_DRIVER_OVERRIDE=zink in the process environment and use both -Dprism.order=es2 and -Dprism.es2.requireZink=true. The first selects only ES2. The second rejects an OpenGL renderer that does not identify itself as Zink. Check the device name to distinguish hardware from software Vulkan.

## Build from source

Check out the [reviewed branch](https://github.com/8Keep/jfx/tree/feature/wayland-vulkan) or apply the accompanying patch series with `git am` on a clean checkout of the commit above. Use the standard [OpenJFX build prerequisites](https://wiki.openjdk.org/display/OpenJFX/Building+OpenJFX) and JDK 25. On Debian the additional development packages are libwayland-dev and libegl-dev. The build still needs X11, GLX and GTK development headers because the same libraries support both display systems. Use shared libraries and GTK 3.24 with its Wayland backend enabled.

```sh
bash gradlew -PCOMPILE_WAYLAND=true :graphics:assemble :controls:assemble
bash apps/toys/Wayland/run.sh es2 --stress --check-size
```

For a full SDK use the sdk target with the same property. The build keeps separate native objects for the two configurations. If upgrading from the first prototype, run `:graphics:cleanNative` once on the default build to remove older objects. Without the build flag or an explicit `GDK_BACKEND=wayland` the normal Linux selection remains X11. Use the single backend name. An ordered GDK backend list selects the existing X11 path.

## Verify actual presentation

The integration test needs Weston with the headless backend, kiosk shell and weston-screenshooter, plus Python 3 and Pillow. It creates a private runtime directory for each compositor and enables the Weston capture protocol only there. No desktop session is needed.

```sh
python3 apps/toys/Wayland/test-weston.py
# From the kit directory
python3 test-weston.py
# Limit the test to specific pipelines
python3 test-weston.py es2 sw
# Exercise failure and fallback handling in fresh JVMs
python3 test-weston.py startup
```

The test captures the compositor output **before** each JavaFX snapshot. Each of five frames uses a distinct color so stale pixels cannot pass after remapping or switching stages. It checks the entire marker, its boundaries, the distant corners and the scale reported by JavaFX. It repeats the 2× tests with `-Dprism.allowhidpi=false` on a 721 × 481 logical surface. JavaFX should report 1× while still supplying a buffer that fits the compositor.

The startup checks inject a resource factory failure after a successful probe, require `Platform.exit()` to return and exercise software fallback with an inherited Wayland socket. Software-only Mesa testing can use `LIBGL_ALWAYS_SOFTWARE=true` with a working lavapipe Vulkan ICD. Seatless Weston sometimes causes GTK to log a missing-keyboard-seat diagnostic. Run the two-window test on a desktop with a seat as well.

## Windows experiment

Windows continues to use Glass Win32 and WGL. OpenJFX omits ES2 from Windows builds by default. Build this branch on Windows with the OpenJFX Windows SDK prerequisites and enable it explicitly.

```powershell
.\gradlew.bat -PINCLUDE_ES2=true sdk
.\apps\toys\Wayland\test-windows.ps1 -Sdk .\build\sdk -JavaHome C:\tools\jdk25-mesa
```

Use a private Java runtime already configured with a trusted, matching-architecture Mesa OpenGL implementation that includes Zink, plus a working Vulkan driver. Do not replace system DLLs. Environment variables alone cannot turn the Windows system OpenGL driver into Mesa. The script sets driver overrides only for the child process. Keep the desktop unlocked and the test windows unobscured so JavaFX Robot can sample actual screen pixels. The script checks renderer identity, completion and errors in both output streams.

With the strict Zink property, Prism looks up the Mesa pixel format and swap functions in the already loaded opengl32.dll. It rejects a missing entry point or mismatched renderer. Normal WGL continues to use GDI. The Windows DLL has been cross-compiled and linked on Linux. A native Windows SDK build, rendering and input test are outstanding.

## Rendering and buffer ownership

| Layer | Responsibility |
| --- | --- |
| Glass | Owns the GTK event loop, input, window decorations and native surfaces. A drawing area supplies the client geometry. A GDK subsurface with an empty input region carries EGL buffers. |
| Quantum | Synchronizes scene state and dispatches render jobs. It marks a hidden window invisible under the render lock before Glass destroys the surface. |
| Prism ES2 | Renders into the persistent scene texture used for dirty regions. The existing final texture draw or multisample resolve fills the EGL back buffer. EGL swaps it to the Wayland subsurface. |
| Mesa Zink | Translates OpenGL to Vulkan. The driver's memory placement, synchronization and compositor determine whether further copies occur. |
| Prism SW | Uses CPU pixels. Glass retains one Cairo image per window, copying the latest software frame for GTK's asynchronous draw signal. |

For an opaque stage using Quantum's PresentingPainter, EGL presentation adds no JavaFX framebuffer readback or CPU upload. There is still a full-frame GPU draw or resolve and the compositor may perform more work. UploadingPainter, transparent stages and explicit snapshots can involve readback. The test deliberately uses snapshots for validation. An independent native Prism Vulkan backend would also need shader compilation, pipeline state, texture management, synchronization, device recovery and swapchains. This prototype reuses the ES2 implementation for those operations.

[PrismSettings](https://github.com/openjdk/jfx/blob/7283977dc4a36b768e92fff07bf87547bbe3b9d3/modules/javafx.graphics/src/main/java/com/sun/prism/impl/PrismSettings.java) selects D3D, D3D12 and software on Windows, Metal, ES2 and software on macOS, and ES2 then software on Linux. On Linux the new factory probes EGL before GTK starts using a temporary Wayland connection. The live context uses GTK's connection and never terminates GTK's EGL display. The EGL swap interval is zero so an occluded window cannot stall the shared render thread waiting for a frame callback. Quantum handles pulse timing.

## Limits and next validation

If a launcher supplies `WAYLAND_SOCKET`, the probe leaves that single connection for GTK. Use `-Dprism.order=es2,sw` to permit software fallback in this case. If the probe passes but the real GTK context fails, startup reports the error to the caller. Retry with `-Dprism.order=sw` in a fresh process.

The focus is stage rendering. Native Wayland window placement, popups, drag and drop, input methods, accessibility, Robot/portal behavior, fractional or mixed-monitor scaling, stage opacity, transparent windows, embedded SWT and Swing interop need more coverage. Global input injection through XTest is unavailable to native Wayland clients. Hardware GPU performance, VRAM use, device loss and cross-vendor driver behavior remain unmeasured. Test with physical GPUs and multiple desktop compositors before deploying. Compare frame-time percentiles and GPU timestamps on the same scene, resolution and refresh rate with snapshots and protocol tracing disabled.

## Prototype test results

Tests ran on Linux x86-64 with JDK 25.0.5.1, GTK 3, Weston 14, Mesa 25.0.7 and software graphics. The Java clients had DISPLAY unset in all Wayland runs. A second Weston instance hosted in a private Xvfb session supplied desktop decorations and an input seat. The client still spoke Wayland directly.

| Check | Result |
| --- | --- |
| Weston captures for EGL, SW and Zink at 1×, 2× and 2× with HiDPI disabled | All 45 frames passed across nine runs. Each checked five distinct frames, including stage remapping and handoff. |
| Two animated windows with effects and repeated remapping | Each pipeline completed 320 pulses, preserved the resized dimensions and rendered a replacement scene and the restored scene. |
| Failed renderer startup | A simulated factory failure and a separately injected live EGL failure both reached the caller. Shutdown returned in both cases. |
| Inherited Wayland socket | GTK used the supplied connection and SW presented the scene. No display name was available for reconnecting. |
| Pointer routing and scene detachment on the nested desktop | EGL and SW delivered press, drag, release and both scroll directions. Independent captures confirmed the old marker disappeared on detach and the replacement appeared. |
| Strict Zink mode with an ordinary llvmpipe OpenGL renderer | ES2 rejected the renderer. With software fallback enabled separately, SW completed the test. |
| Zink with lavapipe | Prism reported zink Vulkan 1.4 with LLVMpipe. |
| X11 with the feature compiled in and compiled out | Both GLX smoke runs passed with Mesa software GL forced for testing. The default build had no new direct EGL or Wayland linkage in libprism_es2. |
| Windows x64 | MinGW-w64 built the DLL. Its 13 JNI exports matched generated headers and 34 GL/WGL symbols matched Mesa's export list. A mock pixel format test passed 1,000 same-window recreations, mismatch rejection and failure recovery. No Windows runtime test was performed. |

These checks establish functional behavior on software drivers. They provide no GPU performance measurements.
