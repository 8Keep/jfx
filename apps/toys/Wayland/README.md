# GTK Wayland stage experiments

Build a shared Linux OpenJFX checkout with GTK 3.24 and its Wayland headers.
Keep the existing X11/GLX prerequisites. Use JDK 25 or later.

```sh
bash gradlew -PCOMPILE_WAYLAND=true :graphics:assemble :controls:assemble
bash apps/toys/Wayland/run.sh sw --stress --check-size
python3 apps/toys/Wayland/test-weston.py
```

For an existing application, set `GDK_BACKEND=wayland` explicitly. Keep
`-Dprism.order=sw` for a software-only test. X11 remains the default.
Use a floating desktop for the two-window resize check. Tiling compositors
may override requested sizes.

The automated test runs a private headless Weston with kiosk shell, Pixman
and weston-screenshooter. It needs Python 3 and Pillow. Five different
markers must appear on the composited output before scene snapshots run.
The test checks remapping, switching stages, 1×, 2×, HiDPI disabled at 2×
and the fallback path when the launcher passes a connected Wayland socket.

This is a stage rendering prototype. Placement, popups, input methods,
drag and drop, accessibility, transparent stages, mixed-DPI output changes
and embedding require more work. No desktop integration API is proposed.

## EGL on Wayland

Install EGL and Wayland client development headers in addition to the GTK
prerequisites. The same build now probes ES2 first and falls back to SW
when the probe fails. Run the compositor tests with no arguments for both
pipelines. For example, a software Mesa setup can use the following commands.

```sh
LIBGL_ALWAYS_SOFTWARE=true python3 apps/toys/Wayland/test-weston.py
bash apps/toys/Wayland/run.sh es2 --stress --check-size
```

Glass owns GTK's connection and the rendering subsurface. Prism renders to
the usual retained ES2 texture and draws or resolves it into the EGL buffer.
An opaque stage using PresentingPainter requires no extra CPU readback.
The driver and compositor can still make copies. The probe requires a
separate connection and a configuration supporting a zero swap interval.
With an inherited WAYLAND_SOCKET, use the normal ES2/SW fallback order.
A failure creating the real context after the probe is reported to the
caller. Restart with SW in that case.

## Optional Mesa Zink experiment

Use `bash apps/toys/Wayland/run.sh zink` or include `zink` in the Weston
test selection. With no arguments, the latter now tests all three modes.
This requires a Mesa OpenGL installation containing Zink and a Vulkan ICD.
The script sets the Mesa overrides and requests only ES2 with
`-Dprism.es2.requireZink=true`. The renderer check rejects an unexpected
driver. Check its full name for software Vulkan such as lavapipe. Mesa
translates OpenGL calls into Vulkan commands. Prism still uses ES2.
The property and launcher are experimental diagnostics on the fork.

## Windows Zink smoke test

Build a Windows SDK on Windows with `gradlew.bat -PINCLUDE_ES2=true sdk`.
Use an isolated, trusted Mesa-enabled JDK matching the SDK architecture
and a working Vulkan driver. Do not replace system libraries. Environment
variables alone cannot turn the Windows system OpenGL library into Mesa.
Keep the test windows visible on an unlocked desktop.

```powershell
.\apps\toys\Wayland\test-windows.ps1 -Sdk .\build\sdk -JavaHome C:\tools\jdk25-mesa
```

The script checks the actual renderer, screen pixels and completion.
The normal WGL path still uses GDI for pixel format and swap functions.
Only the explicit Zink path resolves those functions from the loaded WGL
provider. Native Windows execution and hardware performance are unverified.
